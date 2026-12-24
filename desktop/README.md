# Notiq desktop

Use Blood 0.0.22 on the host. Run these from the checkout root. The desktop workspace and the separate relay package both use the pinned Blood HTTP package. On Linux, build and run the desktop from its Nix shell so the native linker and loader can find the platform libraries.

```sh
nix develop .#desktop
(cd desktop && blood check && blood test && blood build linux.main -o notiq)
(cd relay && blood check && blood test && blood build -o mailbox)
desktop/notiq doctor
desktop/notiq demo
sh protocol/test_delivery.sh
```

The demo requests a notification and accepts `fill` for two minutes in a simulated terminal field. Only the fixed demo uses terminal output for digits. Real offers never touch the clipboard.

## Workspace

The shared `desktop` package lives in [core/](core/). It defines [the Platform service](core/platform.blood) and owns the CLI, pairing, relay connection and offer policy. [Linux](linux/platform.blood) and [macOS](macos/platform.blood) each provide their own layer, native bindings and entry point. Both targets use the same workspace lockfile.

From this directory, `blood check` checks both targets. With OpenSSL 3 available to the linker, `blood test -k desktop.` selects just the shared tests. Build the platform entry point on the matching OS with `blood build linux.main -o notiq` or `blood build macos.main -o notiq`. The macOS bundling script builds directly into the app bundle.

## Hyprland

Use the active Hyprland session with hyprctl, loginctl, a notification server and an unlocked Secret Service collection. On NixOS enable [services.gnome.at-spi2-core.enable](https://mynixos.com/nixpkgs/option/services.gnome.at-spi2-core.enable) and restart the graphical session if org.a11y.Bus is unavailable. The Nix shell supplies OpenSSL 3, GTK 3, gtk-layer-shell, AT-SPI, libnotify, libsecret, procps, qrencode and Caddy. Outside Nix, install those libraries with their development files and the notify-send, secret-tool, pgrep and qrencode tools. Caddy is needed on the desktop only for the isolated TLS test.

1. Set up [the relay](../relay/README.md). Run `desktop/notiq pair` in a private terminal. Enter the relay hostname and reader token. Keep the terminal large enough to show the whole QR and never share it.
2. In Android settings choose **Desktop sync → Scan desktop QR**. Check the hostname and confirm. Wait for the terminal to report success. If either side fails, remove the pairing on both and retry.
3. Run `desktop/notiq daemon` in the same environment. Use `status`, `pause` and `resume` from another shell. Pause is session-only. To disconnect permanently run `unpair` and remove the pairing on the phone too.
4. For automatic startup, adjust WorkingDirectory in notiq.service and install it under ~/.config/systemd/user. Import WAYLAND_DISPLAY, HYPRLAND_INSTANCE_SIGNATURE and XDG_SESSION_ID into the systemd user environment from Hyprland. Enable the service after pairing. Disable it before uninstalling.

The chip requires a focused empty accessible field whose name or description indicates a code. For inaccessible geometry, bind `notiq fill` using the same runtime environment. For example, with the repository at ~/projects/notiq use this Hyprland binding.

```
bind = SUPER SHIFT, O, exec, cd ~/projects/notiq && nix develop .#desktop --command ./desktop/notiq fill
```

The Linux helper checks the foreground PID, emptiness and focus again before insertion. Browser subprocesses and inaccessible fields may fail those checks. Hyprlock and logind lock hints are checked while an offer is active. Enable logind lock hints if using another locker.

## macOS

Install Blood, Xcode Command Line Tools and Homebrew packages qrencode and openssl@3. Run `sh desktop/bundle-macos.sh` and use the bundled binary under build/Notiq.app/Contents/MacOS for pairing. Install the generated plist in ~/Library/LaunchAgents after pairing. It references the checkout. Enable Accessibility and notifications for the agent. Local ad-hoc signing can require renewed consent after upgrades. This path still needs testing on Apple Silicon.

## Removing

Disable the user service or unload the launch agent. Unpair locally and on Android. Delete the installed unit or plist and the local build products. The ~/.local/state/notiq directory contains private IPC and replay metadata only.

For a native Linux smoke test run `nix develop .#desktop --command sh protocol/hyprland_smoke.sh` in Hyprland with dbus-run-session available. It creates a temporary accessibility bus, opens a GTK verification field, simulates approval and checks the inserted synthetic value. It does not change system settings.
