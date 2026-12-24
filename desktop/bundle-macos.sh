#!/bin/sh
# Build a local login agent. Run from the repository root on macOS.
set -eu
test "$(uname)" = Darwin
test -x .venv/bin/python3
(cd desktop && blood build -o notiq)
contents="$PWD/build/Notiq.app/Contents"
mkdir -p "$contents/MacOS"
cp desktop/notiq desktop/bridge.py desktop/native.py "$contents/MacOS/"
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
.venv/bin/python3 - <<'PY'
import plistlib
from pathlib import Path
template = Path("desktop/com.hisbaan.notiq.plist").read_bytes()
config = plistlib.loads(template)
config["ProgramArguments"][0] = str(Path("build/Notiq.app/Contents/MacOS/notiq").resolve())
env = config["EnvironmentVariables"]
env["PATH"] = env["PATH"].replace("REPO", str(Path.cwd()))
Path("build/com.hisbaan.notiq.plist").write_bytes(plistlib.dumps(config))
PY
