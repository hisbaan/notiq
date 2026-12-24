# Notiq desktop implementation plan

This is the active plan. [Design notes](docs/desktop.md) cover pairing, delivery and alternatives. Target one user's Android phone, Hyprland session and Mac. Build the desktop and relay in Blood. Keep Android in Kotlin and its Gradle modules in place. No GUI settings work until the CLI proves insufficient.

## 1. Local desktop slice

- [x] Pin Blood in desktop/ and expose a notiq CLI with help, doctor and a synthetic demo. Check the actual compositor, accessibility bus and notification service without inspecting window titles or field contents. Use a local test field before attempting cross-process writes.
- [x] Keep offers in daemon memory. Start with a 120-second maximum age from message receipt, preserve leading zeros, require explicit activation, reject changed targets and consume once. Never access the clipboard or expose digits in notifications, logs or process arguments.
- [ ] On Hyprland, subscribe to [socket2 events](https://wiki.hypr.land/0.56.0/ipc/) for active window, workspace and monitor changes. Use AT-SPI focus events for changes within the window. Require an empty editable OTP field in the active application. Test browser accessibility and GTK/Qt separately.
- [ ] Map field extents to output-local logical coordinates, accounting for monitor offsets and scale. Show a small layer-shell surface with keyboard interactivity disabled and input limited to the button. Recheck field identity and emptiness on click, insert through EditableText, dismiss on focus loss. Test mixed DPI, scrolling, fullscreen and cancellation. If geometry is unreliable, support a Hyprland bind to notiq fill with the same checks. Consider a browser extension only for proven gaps.
- [ ] On macOS use a bundled login agent, native notifications, Accessibility and a non-activating panel. Exercise permission denial and focus races on hardware.
- [ ] Run notiq daemon as a graphical user service. Add status, pause, resume and fill via private local IPC. Clear on lock, suspend, unpair or expiry. Suppress ambiguous offers.

## 2. Delivery

- [ ] Define protocol/ fixtures for authenticated pairing, routing, fresh and expired envelopes, duplicates, receipt ACKs and revocation. Choose maintained interoperable crypto bindings. Pin the same Blood compiler for relay/.
- [ ] Implement a Blood relay behind TLS. Desktop connects outbound via WSS. Android posts encrypted codes via HTTPS. Bound per-pair RAM queues, expire after at most 120 seconds and delete on ACK. Test offline reconnect, invalid credentials, replay, throttling and restart. No port forwarding on either client.
- [ ] Add notiq pair and unpair. Show a single-use QR in the terminal, verify device identities on both sides and store keys in platform secret stores.
- [ ] Add Android opt-in sync after CodeFilter accepts a fresh non-test event. Keep local actions independent. Never send the entire Code or Message. Test cellular to Wi-Fi, screen off, network failure and notification rebinds.

## 3. Packaging

- [ ] Add the desktop Nix environment, systemd user and macOS startup integration. Use the existing deployment infrastructure for the relay. Test clean installs and upgrades. Revisit a settings window only after daily use.

## Implementation and validation record

The checklist above combines implementation and hardware acceptance. Open items have code in this branch and still need the checks below. See [setup](desktop/README.md) and the [wire format](protocol/README.md).

- Blood implements the entire desktop and relay, including native platform bindings, pairing, transport and OpenSSL calls. Hyprland and AT-SPI focus checks currently poll while an offer is pending. Kotlin owns Android capture, consent, Keystore and POST delivery.
- Verified on Linux with Blood 0.0.22, Android JVM tests and debug build, both Nix shells, authenticated loopback delivery over HTTP and WebSocket, the shared crypto fixture and a real GTK field under Hyprland on an isolated AT-SPI bus. GTK approval was simulated. The regular user bus still needs AT-SPI activation.
- Outstanding hardware checks include actual phone QR scanning and cross-network delivery, battery saver, lock/sleep transitions, clicking the chip, browser and Qt accessibility, mixed DPI, macOS packaging and permissions, upgrades and uninstall. No production service was deployed.
- The first version supports one phone, one desktop and English numeric OTP fields. Concurrent offers suppress insertion. There is no reveal UI, code history, extension or settings window.
