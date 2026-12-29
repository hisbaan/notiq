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

# Include self-signed identities, which are omitted by find-identity -v.
identity=$(security find-identity -p codesigning "$keychain" | awk '/^[[:space:]]*[0-9]+\)/ {print $2}' | sort -u)
[[ "$identity" =~ ^[0-9A-Fa-f]{40}$ ]] || { echo "Expected one macOS signing identity" >&2; exit 1; }
echo "MACOS_SIGN_IDENTITY=$identity" >> "$GITHUB_ENV"
echo "MACOS_KEYCHAIN=$keychain" >> "$GITHUB_ENV"
