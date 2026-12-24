#!/bin/sh
# Build a local login agent. Run from the repository root on macOS.
set -eu
test "$(uname)" = Darwin
sh desktop/macos/prepare.sh
export LIBRARY_PATH="$(brew --prefix openssl@3)/lib:${LIBRARY_PATH:-}"
(cd build/macos && blood build -o notiq)
contents="$PWD/build/Notiq.app/Contents"
mkdir -p "$contents/MacOS"
cp build/macos/notiq "$contents/MacOS/"
cat > "$contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>com.hisbaan.notiq</string>
<key>CFBundleExecutable</key><string>notiq</string>
<key>CFBundleName</key><string>Notiq</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleVersion</key><string>1</string>
<key>LSUIElement</key><true/>
</dict></plist>
PLIST
codesign --force --sign - "$PWD/build/Notiq.app"
cp desktop/com.hisbaan.notiq.plist build/com.hisbaan.notiq.plist
plutil -replace ProgramArguments.0 -string "$contents/MacOS/notiq" build/com.hisbaan.notiq.plist
