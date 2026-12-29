#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${P12_BASE64:?Missing NOTIQ_MACOS_P12_BASE64}" "${P12_PASSWORD:?Missing NOTIQ_MACOS_P12_PASSWORD}"

# The hosted macOS runner is discarded after this job.
keychain="$RUNNER_TEMP/notiq.keychain-db"
password=$(openssl rand -hex 32)
security create-keychain -p "$password" "$keychain"
security unlock-keychain -p "$password" "$keychain"
printf '%s' "$P12_BASE64" | base64 -D > "$RUNNER_TEMP/notiq.p12"
security import "$RUNNER_TEMP/notiq.p12" -k "$keychain" -P "$P12_PASSWORD" -T /usr/bin/codesign
rm "$RUNNER_TEMP/notiq.p12"
security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$password" "$keychain"

# Only trust the pinned public certificate for signing on this ephemeral runner.
identity=$(cat .github/macos-signing.sha1)
cert="$RUNNER_TEMP/notiq.pem"
security find-certificate -c "Notiq macOS Signing" -p "$keychain" > "$cert"
actual=$(openssl x509 -in "$cert" -noout -fingerprint -sha1 | cut -d= -f2 | tr -d :)
[[ "$actual" == "$identity" ]] || { echo "Unexpected signing certificate" >&2; exit 1; }
security list-keychains -d user -s "$keychain" "$HOME/Library/Keychains/login.keychain-db"
sudo security add-trusted-cert -d -r trustRoot -p codeSign -k /Library/Keychains/System.keychain "$cert"
security find-identity -v -p codesigning "$keychain" | grep -F "$identity"
echo "MACOS_SIGN_IDENTITY=$identity" >> "$GITHUB_ENV"
echo "MACOS_KEYCHAIN=$keychain" >> "$GITHUB_ENV"
