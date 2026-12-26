# Notiq

[Android notification actions](docs/android.md) and an optional [desktop companion](desktop/README.md) for filling verification codes via a [private relay](relay/README.md).

## Build locally

Use GNU Make from the repository root. Install the tools for the target you want. Nix is optional.

| Command | Output |
| --- | --- |
| `make build/android` | Debug APK under `app/build/outputs/apk/debug/` |
| `make build/desktop` | Native CLI at `desktop/notiq` |
| `make build/relay` | Local relay at `relay/mailbox` |
| `make package/desktop` | Linux x86-64 or Apple Silicon archive in `dist/` |
| `make package/android TAG=v0.1.0` | Signed APK in `dist/` |
| `make docker` | Linux amd64 relay image tagged `notiq:local` |

`make build` builds the three local programs. `make test` runs Android JVM tests and both Blood suites. `make clean` removes local build outputs. Archives default to the short commit ID. Set `TAG` to override it.

Android needs JDK 17 and the SDK platform and build tools specified in [the app build](app/build.gradle.kts). On x86-64 Linux, `nix develop` supplies them. Desktop and relay builds use Blood matching the [desktop](desktop/workspace.blood) and [relay](relay/package.blood) toolchain pins, Git and Clang 16+ (with lld on Linux). See the [platform dependencies](desktop/README.md) for desktop builds. Docker builds its own toolchain environment.

## Actions and releases

Run **Notiq packages** from Actions on any branch or tag to download Android, Linux, macOS or all three. Manual APKs use a temporary runner debug key. They may require uninstalling a differently signed copy, which deletes its data.

Publish a GitHub release such as `v0.1.0` to build and attach the signed APK, both desktop archives and `SHA256SUMS`. A tag push alone does not publish. Rerunning replaces the corresponding assets. The tag without its leading v supplies the Android version name. The packages workflow run number supplies the version code.

Manual runs on `main` with target `macos` or `all` also publish the Apple Silicon archive to the rolling `canary` prerelease and update `hisbaan/tap/notiq@canary`. The cask version uses the workflow run number and attempt. The filename identifies the source commit. Other manual runs only produce Actions artifacts. Pushing to `main` does not run the packaging workflow.

Published releases update `hisbaan/tap/notiq` after the assets upload succeeds. Prereleases leave the stable cask alone. Both channels require a `HOMEBREW_TAP_TOKEN` Actions secret in Notiq with Contents read and write access to `hisbaan/homebrew-tap` only. The workflow creates each cask on first publication and replaces its definition on subsequent updates.

The release workflow reads these repository secrets for Android signing. Keep a backup of the signing key for updates.

- `NOTIQ_KEYSTORE_BASE64` contains the base64-encoded release keystore.
- `NOTIQ_STORE_PASSWORD`, `NOTIQ_KEY_ALIAS` and `NOTIQ_KEY_PASSWORD` select and unlock the key.

For local signing, export those three credentials and set `NOTIQ_KEYSTORE` to the keystore path. Set `NOTIQ_VERSION_CODE` to the intended build number.

**Publish Docker image** publishes the relay to `ghcr.io/hisbaan/notiq` independently. Each run tags the short SHA as `sha-abcdef0`. Manual runs on main also publish `canary`. Published releases and manual tag runs publish `latest`, the original tag and applicable semantic versions (for example `v1.2.3`, `1.2.3`, `1.2`, `1`). Other branches publish only the SHA tag.
