#!/usr/bin/env bash
set -euo pipefail

# Pin the original certificate independently of the imported Actions secret.
fingerprint=$(cat .github/macos-signing.sha1)
app=build/Notiq.app
id=com.hisbaan.notiq
codesign --verify --strict -R="identifier \"$id\" and certificate leaf = H\"$fingerprint\"" "$app"
codesign --verify -R="certificate leaf = H\"$fingerprint\"" "$app/Contents/Frameworks/libcrypto.3.dylib"
requirement=$(codesign -d -r- "$app" 2>&1 | sed -n 's/^designated => //p')
[[ "$requirement" == *"$id"* && "$requirement" != *cdhash* ]] || { echo "Unexpected requirement: $requirement" >&2; exit 1; }
grep -Fiq "$fingerprint" <<< "$requirement"
cdhash=$(codesign -d --verbose=4 "$app" 2>&1 | sed -n 's/^CDHash=//p')
printf '%s\n' "$cdhash" | grep -Eq '^[[:xdigit:]]{40}$' || { echo "Missing or invalid CDHash" >&2; exit 1; }

version=${TAG#v}
if [[ "$TAG" == canary-* ]]; then
    version="0.0.$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
fi
actual=$("$app/Contents/MacOS/notiq" --version)
[[ "$actual" == "Notiq $version ($(git rev-parse --short=7 HEAD))" ]] || { echo "Unexpected version: $actual" >&2; exit 1; }
[[ $(plutil -extract CFBundleVersion raw "$app/Contents/Info.plist") == "$GITHUB_RUN_NUMBER" ]] || { echo "Incorrect bundle version" >&2; exit 1; }
# A fresh runner has no paired daemon. Doctor must still identify the signed
# app and report unknown access without prompting or consulting the CLI's grant.
status=0
doctor=$(HOME="$RUNNER_TEMP" "$app/Contents/MacOS/notiq" doctor) || status=$?
printf '%s\n' "$doctor"
[[ "$status" == 1 ]] || { echo "Expected doctor to report no daemon" >&2; exit 1; }
grep -Fxq "Version        ${actual#Notiq }" <<< "$doctor"
grep -Fxq "Signing        Notiq macOS Signing" <<< "$doctor"
grep -Fxq "CDHash         $cdhash" <<< "$doctor"
grep -Fxq "Daemon         unreachable" <<< "$doctor"
grep -Fxq "Accessibility  unknown" <<< "$doctor"

{
    echo "### $actual"
    echo '~~~'
    echo "Certificate SHA-1: $fingerprint"
    echo "Identifier: $id"
    echo "Designated requirement: $requirement"
    echo "CDHash: $cdhash"
    echo '~~~'
} | tee -a "$GITHUB_STEP_SUMMARY"
