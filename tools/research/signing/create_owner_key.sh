#!/usr/bin/env bash
# One-time creation only, on an owner-controlled PRIVATE signer.
set -euo pipefail
umask 077
[[ $# == 1 && ! -e "$1" && ! -L "$1" && -d "$(dirname "$1")" ]] || { echo 'Usage: create_owner_key.sh NEW_PRIVATE_KEYSTORE.p12 (must not already exist)' >&2; exit 2; }
[[ -n "${SONICWORKS_KEYSTORE_PASSWORD:-}" && ${#SONICWORKS_KEYSTORE_PASSWORD} -ge 20 ]] || { echo 'Provide a strong generated >=20-character password through a protected environment; never paste it into chat.' >&2; exit 2; }
if git -C "$(dirname "$1")" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo 'Key path must be outside Git working trees.' >&2; exit 2
fi
keytool -genkeypair -alias sonicworks-research -keyalg RSA -keysize 3072 -sigalg SHA256withRSA \
  -storetype PKCS12 -keystore "$1" -validity 10000 -dname 'CN=SonicWorks Research,O=SonicWorks,C=AU' \
  -storepass:env SONICWORKS_KEYSTORE_PASSWORD -keypass:env SONICWORKS_KEYSTORE_PASSWORD
chmod 600 "$1"
echo "certificateSha256=$(keytool -exportcert -keystore "$1" -storetype PKCS12 -alias sonicworks-research -storepass:env SONICWORKS_KEYSTORE_PASSWORD | sha256sum | cut -d' ' -f1)"
echo 'Back up the encrypted keystore and password separately under owner control. Never upload either to the public source repository.'
