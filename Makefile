.DEFAULT_GOAL := build
.PHONY: build build/android build/desktop build/relay package/android package/desktop docker test clean

TAG ?= $(shell git rev-parse --short HEAD)
DIST := $(CURDIR)/dist
OS := $(shell uname -s)-$(shell uname -m)

build: build/android build/desktop build/relay

build/android:
	./gradlew :app:assembleDebug

package/android:
	@test -n "$$NOTIQ_KEYSTORE" || { echo "Set NOTIQ_KEYSTORE and signing credentials (see README.md)"; exit 1; }
	NOTIQ_VERSION="$(patsubst v%,%,$(TAG))" ./gradlew :app:assembleRelease
	mkdir -p "$(DIST)"
	cp app/build/outputs/apk/release/app-release.apk "$(DIST)/notiq-$(TAG).apk"

build/relay:
	cd relay && blood pkg fetch && blood check && blood build --release --frozen -o mailbox

ifeq ($(OS),Darwin-arm64)
OPENSSL := $(shell brew --prefix openssl@3)
export LIBRARY_PATH := $(OPENSSL)/lib:$(LIBRARY_PATH)
CONTENTS := build/Notiq.app/Contents
CRYPTO := libcrypto.3.dylib
MACOS_SIGN_IDENTITY ?= -
MACOS_VERSION ?= $(TAG)
MACOS_BUILD ?= 1
SIGN := codesign --force --sign "$(MACOS_SIGN_IDENTITY)" $(if $(MACOS_KEYCHAIN),--keychain "$(MACOS_KEYCHAIN)")

build/desktop:
	cd desktop && blood pkg fetch && blood check && blood build macos.main --release --frozen -o notiq

package/desktop: build/desktop
	mkdir -p $(CONTENTS)/MacOS $(CONTENTS)/Frameworks "$(DIST)"
	cp desktop/macos/Info.plist $(CONTENTS)/
	plutil -replace CFBundleVersion -string "$(MACOS_BUILD)" $(CONTENTS)/Info.plist
	plutil -insert NotiqVersion -string "$(MACOS_VERSION) ($(shell git rev-parse --short=7 HEAD))" $(CONTENTS)/Info.plist
	cp desktop/notiq $(CONTENTS)/MacOS/
	cp $(OPENSSL)/lib/$(CRYPTO) $(CONTENTS)/Frameworks/
	install_name_tool -change "$$(otool -L desktop/notiq | awk '/libcrypto.*dylib/ {print $$1}')" \
		@executable_path/../Frameworks/$(CRYPTO) $(CONTENTS)/MacOS/notiq
	$(SIGN) $(CONTENTS)/Frameworks/$(CRYPTO)
	$(SIGN) build/Notiq.app
	codesign --verify --deep --strict build/Notiq.app
	codesign --display -r- build/Notiq.app
	tar czf "$(DIST)/notiq-$(TAG)-aarch64-darwin.tar.gz" LICENSE -C "$(CURDIR)/build" Notiq.app -C "$(CURDIR)/desktop/macos" com.hisbaan.notiq.plist
else ifeq ($(OS),Linux-x86_64)
build/desktop:
	cd desktop && blood pkg fetch && blood check && blood build linux.main --release --frozen -o notiq

package/desktop: build/desktop
	mkdir -p "$(DIST)"
	tar czf "$(DIST)/notiq-$(TAG)-x86_64-linux.tar.gz" LICENSE -C "$(CURDIR)/desktop" notiq -C "$(CURDIR)/desktop/linux" notiq.service
else
build/desktop package/desktop:
	@echo "Unsupported desktop platform $(OS)" && exit 1
endif

docker:
	docker build --platform linux/amd64 -t notiq:local relay

test:
	./gradlew :core:test :app:testDebugUnitTest
	cd desktop && blood pkg fetch && blood check && blood test
	cd relay && blood pkg fetch && blood check && blood test

clean:
	./gradlew clean
	rm -rf dist build/Notiq.app desktop/notiq relay/mailbox
