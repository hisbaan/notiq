#!/bin/sh
set -eu
mkdir -p build/macos
cp desktop/agent.blood desktop/crypto.blood desktop/daemon.blood desktop/main.blood desktop/offer.blood desktop/sync.blood desktop/package.blood desktop/package.lock desktop/macos/platform.blood build/macos/
