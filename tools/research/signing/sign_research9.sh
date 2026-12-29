#!/usr/bin/env bash
# Owner-controlled private signing only. No keys or signed APKs in the public source repository.
set -euo pipefail
umask 077
[[ $# == 6 ]] || { echo 'Usage: sign_research9.sh BUILD_TOOLS UNSIGNED_APK UNSIGNED_SHA256 KEYSTORE EXPECTED_CERT_SHA256 NEW_OUTPUT_APK' >&2; exit 2; }
sdk="$1"; unsigned="$2"; expected="${3,,}"; ks="$4"; cert="${5,,}"; output="$6"
[[ "$expected" =~ ^[a-f0-9]{64}$ && "$cert" =~ ^[a-f0-9]{64}$ ]] || { echo 'Expected SHA256 and pinned signer fingerprint must be 64 hex characters' >&2; exit 2; }
for t in aapt apksigner zipalign; do test -x "$sdk/$t" || { echo "Missing trusted Android build tool: $t" >&2; exit 2; }; done
[[ -r "$unsigned" && -r "$ks" && ! -e "$output" && ! -L "$output" && -d "$(dirname "$output")" ]] || { echo 'Input unavailable or output already exists' >&2; exit 2; }
[[ -n "${SONICWORKS_KEYSTORE_PASSWORD:-}" ]] || { echo 'Missing protected signing password environment variable' >&2; exit 2; }
# Do not allow output to land in a Git working tree (including a private repo).
if git -C "$(dirname "$output")" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo 'Choose private output outside Git working trees.' >&2; exit 2
fi
if git -C "$(dirname "$ks")" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo 'Keystore must be outside Git working trees.' >&2; exit 2
fi
actual="$(sha256sum "$unsigned" | cut -d' ' -f1)"
[[ "$actual" == "$expected" ]] || { echo 'Unsigned APK SHA-256 mismatch' >&2; exit 2; }
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
# Only the owner-approved Research 9 package. Never re-sign existing Studio.
verify_identity() {
  local apk="$1" dump="$2"
  "$sdk/aapt" dump badging "$apk" > "$dump"
  grep -F "package: name='com.sonicworks.studio.research' versionCode='82' versionName='1.3.0-research9'" "$dump" >/dev/null
  grep -Fx "application-label:'SonicWorks Research'" "$dump" >/dev/null
  if grep -q '^application-debuggable' "$dump"; then echo 'Debuggable APK refused.' >&2; return 2; fi
  python3 - "$apk" <<'PY'
import zipfile,sys
with zipfile.ZipFile(sys.argv[1]) as z:
 names=z.namelist()
 assert len(names)==len(set(names)), "Duplicate ZIP entries"
 for f in ('lib/arm64-v8a/libstudio_mp3.so','lib/arm64-v8a/libstudio_float_decoder.so'):
  assert f in names, f"Missing required ARM64 library: {f}"
PY
}
verify_identity "$unsigned" "$tmp/before.txt"
if "$sdk/apksigner" verify "$unsigned" >/dev/null 2>&1; then
  echo 'Input already signed; refuse re-signing.' >&2; exit 2
fi
"$sdk/zipalign" -c -p 4 "$unsigned" >/dev/null
# Inspect certificate directly first, so a wrong key cannot even sign the candidate.
actual_cert="$(keytool -exportcert -storetype PKCS12 -keystore "$ks" -alias sonicworks-research -storepass:env SONICWORKS_KEYSTORE_PASSWORD | sha256sum | cut -d' ' -f1)"
[[ "$actual_cert" == "$cert" ]] || { echo 'Keystore certificate not the pinned Research signer.' >&2; exit 2; }
"$sdk/apksigner" sign --ks "$ks" --ks-type PKCS12 --ks-key-alias sonicworks-research \
  --ks-pass env:SONICWORKS_KEYSTORE_PASSWORD --key-pass env:SONICWORKS_KEYSTORE_PASSWORD \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out "$tmp/signed.apk" "$unsigned"
"$sdk/apksigner" verify --verbose --print-certs "$tmp/signed.apk" > "$tmp/signature.txt"
grep -Fx 'Verified using v2 scheme (APK Signature Scheme v2): true' "$tmp/signature.txt" >/dev/null
grep -Fx 'Verified using v3 scheme (APK Signature Scheme v3): true' "$tmp/signature.txt" >/dev/null
[[ "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' "$tmp/signature.txt")" == 1 ]]
grep -Fx "Signer #1 certificate SHA-256 digest: $cert" "$tmp/signature.txt" >/dev/null
"$sdk/zipalign" -c -p 4 "$tmp/signed.apk" >/dev/null
verify_identity "$tmp/signed.apk" "$tmp/after.txt"
# No content changes: v2/v3 signatures are outside ZIP entries.
python3 - "$unsigned" "$tmp/signed.apk" <<'PY'
import zipfile, hashlib, sys
def entry_hashes(p):
 with zipfile.ZipFile(p) as z:
  return {i.filename:hashlib.sha256(z.read(i)).hexdigest() for i in z.infolist()}
assert entry_hashes(sys.argv[1]) == entry_hashes(sys.argv[2]), "Signing changed APK entries"
PY
# Fail closed on a concurrently created output; copy only after every check.
(set -o noclobber; cat "$tmp/signed.apk" > "$output")
chmod 600 "$output"
echo "unsignedSha256=$actual"
echo "certificateSha256=$cert"
echo "signedSha256=$(sha256sum "$output" | cut -d' ' -f1)"
echo "signedSizeBytes=$(wc -c < "$output" | tr -d ' ')"
echo 'SIGNATURE_PACKAGE_APK_CONTENT_GATES=PASS'
