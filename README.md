# Notiq

[Android notification actions](docs/android.md) and an optional [desktop companion](desktop/README.md) for filling verification codes via a [shared relay](relay/README.md).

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

Run **Notiq packages** from Actions on any branch or tag. The `android`, `linux`, `macos` and `all` targets only create downloadable Actions artifacts. These APKs use a temporary runner debug key. They may require uninstalling a differently signed copy, which deletes its data.

Publish a GitHub release such as `v0.1.0` to build and attach the signed APK, both desktop archives and `SHA256SUMS`. A tag push alone does not publish. Rerunning replaces the corresponding assets. The tag without its leading v supplies the Android version name. The packages workflow run number supplies the version code.

To publish a canary, run **Notiq packages** on `main` with target `canary`. Once all builds succeed, the workflow attaches a release-signed Android APK, Linux x86-64 and macOS Apple Silicon archives, and matching SHA256 checksums to the [rolling canary prerelease](https://github.com/hisbaan/notiq/releases/tag/canary). The same run updates the regular `hisbaan/tap/notiq` formula to the uploaded macOS archive using version `0.0.<run>.<attempt>`. Each set of files includes the run number, attempt and short commit SHA in its filenames. The workflow removes older canary packages and checksums from the prerelease. The relay image has a separate **Publish Docker image** workflow. Pushing to `main` does not run the packaging workflow.

Published stable releases also update `hisbaan/tap/notiq` after the assets upload succeeds. Publishing a GitHub prerelease manually skips Homebrew. Updating the formula requires a `HOMEBREW_TAP_TOKEN` Actions secret in Notiq with Contents read and write access to `hisbaan/homebrew-tap` only. The workflow removes both legacy casks when it publishes the stable formula.

The release workflow reads these repository secrets for Android signing. Keep a backup of the signing key for updates.

- `NOTIQ_KEYSTORE_BASE64` contains the base64-encoded Android PKCS#12 release keystore.
- `NOTIQ_STORE_PASSWORD`, `NOTIQ_KEY_ALIAS` and `NOTIQ_KEY_PASSWORD` select and unlock the key.

For local signing, export those three credentials and set `NOTIQ_KEYSTORE` to the keystore path. Set `NOTIQ_VERSION_CODE` to the intended build number.

**Publish Docker image** publishes the relay to `ghcr.io/hisbaan/notiq` independently. Each run tags the short SHA as `sha-abcdef0`. Manual runs on main also publish `canary`. Published releases and manual tag runs publish `latest`, the original tag and applicable semantic versions (for example `v1.2.3`, `1.2.3`, `1.2`, `1`). Other branches publish only the SHA tag.

### macOS signing

Releases and canaries sign the bundled library and app with a dedicated self-signed identity. Local builds and artifact-only runs default to ad-hoc signing. To use an existing identity locally, run `make package/desktop MACOS_SIGN_IDENTITY="<certificate fingerprint>"`.
The macOS job verifies the app and library against the certificate pinned in [macos-signing.sha1](.github/macos-signing.sha1), checks `notiq --version` and records the designated requirement and CDHash in the run summary. Update the pin when intentionally changing the certificate.

Keep the original macOS PKCS#12 file and password backed up separately from the Android keystore. To restore the Actions secrets from the backup directory, run

```sh
base64 < notiq.p12 | tr -d '\n' | gh secret set NOTIQ_MACOS_P12_BASE64 --repo hisbaan/notiq
tr -d '\n' < password | gh secret set NOTIQ_MACOS_P12_PASSWORD --repo hisbaan/notiq
```

Only for a new identity, run `bash .github/create-macos-identity.sh /path/to/new-private-directory` with OpenSSL 3. Replacing the certificate can invalidate existing Accessibility grants.

To test permission persistence, install a signed canary, grant Accessibility and confirm an actual fill works. Record `codesign -d -r- "$(brew --prefix notiq)/libexec/Notiq.app"`. Upgrade to another signed canary with a changed executable, run `brew services restart notiq` and compare the designated requirements. Check that the daemon fills again without another prompt.
