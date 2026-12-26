#!/usr/bin/env bash
set -euo pipefail

# Keep the build the tap actually references, even if runs finish out of order.
current=$(awk -F'"' '/^  version / {print $2}' tap/Formula/notiq.rb)
[[ $current =~ ^0\.0\.([0-9]+\.[0-9]+)$ ]] || exit 1
current=${BASH_REMATCH[1]}

assets=$(gh release view canary --repo "$GITHUB_REPOSITORY" --json assets --jq '.assets[].name')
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
