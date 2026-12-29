#!/usr/bin/env bash
set -euo pipefail

# Pin the original certificate independently of the imported Actions secret.
fingerprint=C758BD0593F075C017817912A8623A9779E4F085
app=build/Notiq.app
id=com.hisbaan.notiq
codesign --verify --strict -R="identifier \"$id\" and certificate leaf = H\"$fingerprint\"" "$app"
codesign --verify -R="certificate leaf = H\"$fingerprint\"" "$app/Contents/Frameworks/libcrypto.3.dylib"
requirement=$(codesign -d -r- "$app" 2>&1 | sed -n 's/^designated => //p')
[[ "$requirement" == *"$id"* && "$requirement" != *cdhash* ]]
grep -Fiq "$fingerprint" <<< "$requirement"
cdhash=$(codesign -dvv "$app" 2>&1 | sed -n 's/^CDHash=//p')
[[ "$cdhash" =~ ^[[:xdigit:]]{40}$ ]]

version=${TAG#v}
if [[ "$TAG" == canary-* ]]; then
    version="0.0.$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
fi
actual=$("$app/Contents/MacOS/notiq" --version)
[[ "$actual" == "Notiq $version ($(git rev-parse --short=7 HEAD))" ]]
[[ $(plutil -extract CFBundleVersion raw "$app/Contents/Info.plist") == "$GITHUB_RUN_NUMBER" ]]
{
    echo "### $actual"
    echo '~~~'
    echo "Certificate SHA-1: $fingerprint"
    echo "Identifier: $id"
    echo "Designated requirement: $requirement"
    echo "CDHash: $cdhash"
    echo '~~~'
} | tee -a "$GITHUB_STEP_SUMMARY"
