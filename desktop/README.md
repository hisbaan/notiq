# Notiq desktop

The desktop daemon receives encrypted verification codes through the [relay](../relay/README.md). It requests a notification without showing the digits. To insert a code, focus an empty verification field and approve the fill. Insertion uses the application's accessibility interface and leaves the clipboard untouched.

## Install

Use the archive for your platform or run `make package/desktop` from the repository root with the [build prerequisites](../README.md). For development, `make build/desktop` writes `desktop/notiq`. Substitute that path for `notiq` in the commands below.

### Hyprland on Linux x86-64

With Nix, run `nix run github:hisbaan/notiq/main -- doctor` or install with `nix profile install github:hisbaan/notiq/main`. Replace `main` with a release tag containing the package to pin a release. The flake builds from source and supplies the helper commands except `hyprctl`, which comes from your Hyprland session. The package includes a user unit under `lib/systemd/user/notiq.service` with the executable path already set.

For an archive installation, install the binary at `~/.local/bin/notiq` and add that directory to your PATH. Run it inside the graphical session with an unlocked Secret Service collection, a notification server and the AT-SPI accessibility bus.

The desktop uses OpenSSL 3, GTK 3, gtk-layer-shell, AT-SPI and the commands `hyprctl`, `loginctl`, `pgrep`, `notify-send`, `secret-tool` and `qrencode`. Source builds need the corresponding development libraries. On NixOS, `nix develop .#desktop` supplies the build libraries and helper tools. Enable `services.gnome.at-spi2-core.enable` and restart the graphical session if the accessibility bus is unavailable.

For automatic startup after pairing, use the packaged Nix unit or install [notiq.service](linux/notiq.service) under `~/.config/systemd/user/`. Import `WAYLAND_DISPLAY`, `HYPRLAND_INSTANCE_SIGNATURE` and `XDG_SESSION_ID` into the systemd user environment from Hyprland. Ensure the service can find the helper commands, then run `systemctl --user enable --now notiq.service`.

Use this binding to approve a fill from the keyboard. The same field checks apply to both the shortcut and the button.

```
bind = SUPER SHIFT, O, exec, notiq fill
```

The foreground PID must match the accessible field's process. Browser subprocesses can fail this check. The agent checks Hyprlock and logind lock hints during offers. Configure logind lock hints if using another locker.

### macOS on Apple Silicon

The Homebrew formula installs the full `Notiq.app` bundle under Homebrew, the `notiq` command and `qrencode`.
Run `notiq --version` to see the packaged macOS version and commit. The command reports the installed app, so restart the service after an upgrade.

```sh
brew install hisbaan/tap/notiq
```

If migrating from a cask, unload the old agent with `launchctl bootout "gui/$(id -u)/com.hisbaan.notiq"` if loaded and remove `~/Library/LaunchAgents/com.hisbaan.notiq.plist` if present. Run `brew uninstall --cask notiq` or `brew uninstall --cask notiq@canary` before installing the formula.

After [pairing](#connect-a-phone), run `brew services start notiq` without sudo to start the daemon now and at login. Use `brew services stop notiq` to disable it.

At startup the daemon asks macOS for Accessibility access so it can fill the focused field. Enable **Notiq** in **System Settings → Privacy & Security → Accessibility**. If it isn't listed, run `open -R "$(brew --prefix notiq)/libexec/Notiq.app"` and drag the selected app from Finder into the list. Switching from an ad-hoc build to a self-signed release may require granting access again.

Run `notiq doctor` to see the installed app’s version, signer, code directory hash (CDHash) and notification settings. It asks the running daemon to check its own Accessibility access without prompting. The command exits successfully only when the daemon reports `granted`. If access is `unknown`, check the daemon line. After upgrading an older daemon, run `brew services restart notiq` and check again.

For an archive installation, install `qrencode` with Homebrew. Source builds also require Xcode Command Line Tools and Homebrew `openssl@3`. The archive bundles libcrypto.

If installing manually, place `Notiq.app` in `/Applications`. Use `/Applications/Notiq.app/Contents/MacOS/notiq` for the commands below.

Run `notiq demo` from the installed app to request notification permission and send a test alert without a phone. The daemon also requests permission at startup. A successful request means macOS accepted it for delivery. To check permission without prompting, run `notiq doctor`. If alerts are disabled, open **System Settings → Notifications → Notiq** and enable notifications with banners or alerts. Check Focus if alerts are enabled but silent. Filling still works without notifications.

For development, run `make package/desktop` and use `build/Notiq.app/Contents/MacOS/notiq demo` to test notifications. The standalone binary lacks the app bundle identity required by Notification Center.

For automatic startup with a manual archive installation only, install [com.hisbaan.notiq.plist](https://raw.githubusercontent.com/hisbaan/notiq/main/desktop/macos/com.hisbaan.notiq.plist) in `~/Library/LaunchAgents/` and load it in the graphical login session.

## Connect a phone

The desktop supports relays on private LANs and VPNs by default. Use a relay hostname covered by a trusted TLS certificate.

1. Run `notiq doctor` to check platform services. On macOS, Accessibility may fail this check until you start the daemon and grant access. Use `notiq demo` to try a synthetic code in a simulated terminal field without pairing.
2. Set up the relay. Run `notiq pair` in a private terminal and enter a hostname and optional port, such as `relay.example:8443`. Omit the scheme and path. The QR contains credentials and expires in two minutes. Keep the whole QR visible and private.
3. In Notiq on Android, open **Settings → Desktop sync → Scan desktop QR**. Check the hostname before choosing **Share codes with this desktop**. Confirm that the terminal reports success. If pairing fails on either end, remove the pairing on both devices before retrying.
4. Start `notiq daemon` in the foreground or use the platform's startup service. Run `notiq status` from another terminal. `notiq pause` discards the pending offer and suppresses offers until `notiq resume` or a daemon restart.

Repeat pairing for each additional desktop. Android lists paired desktops by number and relay host. Each receives its own encrypted copy.

Codes expire two minutes after the original message timestamp. Keep both clocks synchronized. If another code arrives while an offer is pending, the daemon clears the offer and suppresses competing codes to avoid choosing the wrong one. Run `notiq status` to see how many seconds remain on an offer or how long to wait before requesting another code. Acknowledging a delivery does not indicate that the field was filled.

If the daemon accepts the status request but does not reply within about two seconds, the command exits with an error. Retry after a few seconds to allow a reconnect to finish.

If `notiq fill` reports that the relay is disconnected, run `notiq status`. While offline, the daemon shows the last failure and retries automatically. HTTP 409 means another connection still holds the mailbox. After sleep, allow up to 45 seconds for the relay to release the old connection. If the conflict persists, check for another daemon using the same pairing.

## Disconnect

Disable the user service or unload the launch agent. Run `notiq unpair` and remove the pairing on Android. Removing the desktop on Android stops new sends to it. Already queued codes expire normally. Remove the installed files and startup configuration when uninstalling.

## Implementation and testing

The [Blood workspace](workspace.blood) shares CLI, pairing, transport and offer logic through [core](core/). [Linux](linux/platform.blood) and [macOS](macos/platform.blood) implement the [Platform service](core/platform.blood) and store credentials in Secret Service and Keychain respectively. Commands reach the daemon over a private Unix socket under `~/.local/state/notiq`. The [protocol](../protocol/README.md) describes the encrypted messages and replay records.

Run `blood pkg fetch`, `blood check` and `blood test` in this directory. The loopback test builds the relay in a temporary directory and exercises HTTP and WebSocket on an OS-assigned port. To force a fresh run, use `BLOOD_NO_VERDICT_CACHE=1 blood test -k "loopback delivery"`.

For a Linux smoke test, run `(cd protocol/fixture && blood run)` from the repository root in the desktop Nix shell under Hyprland with `dbus-run-session` available. The fixture creates a private accessibility bus, opens a GTK verification field, simulates approval and checks the inserted synthetic value. Keep the **Notiq synthetic OTP test** window focused until it closes. The test checks that Hyprland reports the fixture as the active process before attempting a fill.
