#!/usr/bin/env bash
set -euo pipefail

archive="dist/notiq-$TAG-aarch64-darwin.tar.gz"
version=${TAG#v}
checksum=$(sha256sum "$archive" | cut -d' ' -f1)
if [[ -f tap/Formula/notiq.rb ]]; then
  message="chore(notiq): update notiq to $version"
else
  message="feat(notiq): add notiq formula at $version"
fi

mkdir -p tap/Formula
cat > "tap/Formula/notiq.rb" <<FORMULA
class Notiq < Formula
  desc "Desktop companion for Android verification codes"
  homepage "https://github.com/$GITHUB_REPOSITORY"
  url "https://github.com/$GITHUB_REPOSITORY/releases/download/$TAG/${archive##*/}"
  version "$version"
  sha256 "$checksum"

  depends_on arch: :arm64
  depends_on :macos
  depends_on "qrencode"

  def install
    libexec.install "Notiq.app"
    bin.write_exec_script libexec/"Notiq.app/Contents/MacOS/notiq"
  end

  def caveats
    <<~EOS
      Run notiq pair, then brew services start notiq without sudo.
      Enable Notiq in System Settings > Privacy & Security > Accessibility.
      To reveal the app in Finder, run open -R "#{opt_libexec}/Notiq.app"
    EOS
  end

  service do
    run [opt_libexec/"Notiq.app/Contents/MacOS/notiq", "daemon"]
    environment_variables PATH: std_service_path_env
    keep_alive successful_exit: false
  end
end
FORMULA

cd tap
git add "Formula/notiq.rb"
git rm --ignore-unmatch Casks/notiq.rb Casks/notiq@canary.rb
if ! git diff --cached --quiet; then
  git -c user.name='github-actions[bot]' \
    -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
    commit -m "$message"
  git push
fi
