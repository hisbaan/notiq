#!/usr/bin/env bash
set -euo pipefail

archive="dist/notiq-$TAG-aarch64-darwin.tar.gz"
cask=notiq
conflict=notiq@canary
version=${TAG#v}
release=$TAG

if [[ $GITHUB_EVENT_NAME == workflow_dispatch ]]; then
  cask=notiq@canary
  conflict=notiq
  version="$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
  release=canary
  if [[ -f tap/Casks/$cask.rb ]]; then
    previous=$(awk -F'"' '/^  version / {print $2}' "tap/Casks/$cask.rb")
    if [[ $(printf '%s\n' "$previous" "$version" | sort -V | tail -1) != "$version" ]]; then
      echo "Skipping superseded canary $version"
      exit 0
    fi
  fi
  mv "$archive" "dist/notiq-$version-$TAG-aarch64-darwin.tar.gz"
  archive="dist/notiq-$version-$TAG-aarch64-darwin.tar.gz"
  if ! gh release view canary --repo "$GITHUB_REPOSITORY" >/dev/null; then
    gh release create canary --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" \
      --prerelease --latest=false --title "macOS canary" \
      --notes "Manual macOS builds. The filename includes the build number and source commit."
  fi
  gh release upload canary "$archive" --repo "$GITHUB_REPOSITORY"
fi

checksum=$(sha256sum "$archive" | cut -d' ' -f1)
if [[ -f tap/Casks/$cask.rb ]]; then
  message="chore(notiq): update $cask to $version"
else
  message="feat(notiq): add $cask cask at $version"
fi

mkdir -p tap/Casks
cat > "tap/Casks/$cask.rb" <<CASK
cask "$cask" do
  version "$version"
  sha256 "$checksum"

  url "https://github.com/$GITHUB_REPOSITORY/releases/download/$release/${archive##*/}"
  name "Notiq"
  desc "Desktop companion for Android verification codes"
  homepage "https://github.com/$GITHUB_REPOSITORY"

  conflicts_with cask: "$conflict"
  depends_on arch: :arm64
  depends_on formula: "qrencode"

  app "Notiq.app"
  binary "#{appdir}/Notiq.app/Contents/MacOS/notiq"
end
CASK

cd tap
git add "Casks/$cask.rb"
if ! git diff --cached --quiet; then
  git -c user.name='github-actions[bot]' \
    -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
    commit -m "$message"
  git push
fi
