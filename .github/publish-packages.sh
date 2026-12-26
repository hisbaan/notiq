#!/usr/bin/env bash
set -euo pipefail

cd dist
packages=("notiq-$TAG.apk" "notiq-$TAG-aarch64-darwin.tar.gz" "notiq-$TAG-x86_64-linux.tar.gz")
sha256sum -- "${packages[@]}" > SHA256SUMS

if [[ $GITHUB_EVENT_NAME == workflow_dispatch ]]; then
  release=canary
  checksums="SHA256SUMS-$TAG"
  mv SHA256SUMS "$checksums"
  title="Notiq canary"
  notes="Manual builds for Android, macOS (Apple Silicon) and Linux (x86-64). Match the build number and commit in each filename with its checksum file."
  if gh release view canary --repo "$GITHUB_REPOSITORY" >/dev/null; then
    gh release edit canary --repo "$GITHUB_REPOSITORY" --prerelease --title "$title" --notes "$notes"
  else
    gh release create canary --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" \
      --prerelease --latest=false --title "$title" --notes "$notes"
  fi
else
  release=$TAG
  checksums=SHA256SUMS
fi

gh release upload "$release" "${packages[@]}" "$checksums" --clobber --repo "$GITHUB_REPOSITORY"
