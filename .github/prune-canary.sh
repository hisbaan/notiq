#!/usr/bin/env bash
set -euo pipefail

assets=$(gh release view canary --repo "$GITHUB_REPOSITORY" --json assets --jq '.assets[].name')
# A delayed run must keep the newest complete build across all three platforms.
current=$(
  while IFS= read -r checksum; do
    [[ $checksum =~ ^SHA256SUMS-canary-([0-9]+\.[0-9]+)-[0-9a-f]{7}$ ]] || continue
    version=${BASH_REMATCH[1]}
    base=notiq-${checksum#SHA256SUMS-}
    grep -Fxq "$base.apk" <<< "$assets" || continue
    grep -Fxq "$base-aarch64-darwin.tar.gz" <<< "$assets" || continue
    grep -Fxq "$base-x86_64-linux.tar.gz" <<< "$assets" || continue
    echo "$version"
  done <<< "$assets" | sort -V | tail -1
)
[[ -n $current ]] || exit 1

while IFS= read -r name; do
  # The first macOS-only builds omitted the canary prefix.
  if [[ $name =~ ^notiq-(canary-)?([0-9]+\.[0-9]+)-[0-9a-f]{7}(\.apk|-aarch64-darwin\.tar\.gz|-x86_64-linux\.tar\.gz)$ ]]; then
    version=${BASH_REMATCH[2]}
  elif [[ $name =~ ^SHA256SUMS-canary-([0-9]+\.[0-9]+)-[0-9a-f]{7}$ ]]; then
    version=${BASH_REMATCH[1]}
  else
    continue
  fi
  if [[ $version != "$current" ]] && printf '%s\n' "$version" "$current" | sort -VC; then
    gh release delete-asset canary "$name" --repo "$GITHUB_REPOSITORY" --yes
  fi
done <<< "$assets"
