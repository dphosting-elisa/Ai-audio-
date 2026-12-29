# SonicWorks Research: owner-only signing repository

**Private and owner-only. Never make this repository public or add untrusted collaborators.** No app code or existing Studio signing keys belong here. No key is committed to Git.

## One-time key setup
1. From a password manager generate a strong random password (at least 20 characters). Keep it there, enter it in this **private** repo's Settings → Secrets and variables → Actions → New repository secret, named SONICWORKS_KEYSTORE_PASSWORD. Never send it through chat. Repository secrets are used so GitHub Free private repositories need not buy environment features.
2. After reviewing owner-only create-key.yml, run the workflow from main once, entering the explicit confirmation phrase. It makes a separate encrypted PKCS12 and an **unpublished private draft** containing the encrypted key backup and public certificate fingerprint, not an app release. A second run refuses to create a new key when the draft exists.
3. Preserve the encrypted key backup separately under your control, password in password manager. Never delete the key draft or rotate the certificate just to fix an installation. Never publish the draft or make this repository public. Only the public SHA-256 certificate fingerprint should be recorded in source/development history.

## Signing
Use pinned, verified non-debuggable Research 9 package only. Signing must compare unsigned SHA, package, version and permanent certificate and verify signatures as well as preservation of every ZIP entry. The signing job should use a minimal read-only token, no third-party code under key/password access, and a private runner temp directory. No user recordings, credentials or signed APK enter the public source repository. The signed APK must be installed and launched in an isolated emulator before private owner delivery. No replacement or uninstall of Studio.
