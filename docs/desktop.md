# Desktop and relay proposal

See the [active implementation plan](../DESKTOP_PLAN.md). Start with a per-user Blood daemon and a CLI. The daemon owns delivery, notifications and fill offers. Closing a future settings window changes nothing. Assume macOS and Wayland Linux, and sync only accepted one-time codes. Forwarding every incoming text would need a separate privacy decision.

## Repository

Keep the root Gradle build working. Add siblings as each feature lands.

```text
app/                       existing Android app, plus a sync action and pairing settings
core/                      existing Kotlin extraction, filtering and field rules
protocol/                  versioned wire format, synthetic fixtures and negative cases
desktop/
  package.blood            pin a tested compiler in the desktop project
  daemon/                  connection, in-memory offers, expiry, notification and fill policy
  cli/                     notiq pair | status | pause | resume | unpair | doctor
  platform/macos/          app bundle, login item, notifications, Keychain, Accessibility
  platform/linux/          user service, desktop notifications, Secret Service, AT-SPI
  browser/                 extension and native messaging host if browser spike succeeds
  settings/                optional configuration window later
relay/                     separately deployable mailbox service and deployment example
docs/desktop.md            this proposal
```

Keep the Android application ID and listener class stable. Leave the Gradle wrapper, SDK config and existing commands in place. Add separate Nix shells and CI jobs so a relay build requires neither Android nor a graphics stack. If a clean top level becomes important, move the complete Gradle build under android/ in a separate change and update the flake, docs and CI together.

Share contracts and test cases across languages. Android already extracts the code. Blood needs no SMS parser or Kotlin runtime. Convert representative CodeFieldDetector tests into shared field fixtures where platform metadata overlaps.

## What the user sees

1. Run `notiq pair` on the laptop, scan the terminal QR from Android, confirm the device, then close the terminal.
2. An accepted code triggers a generic “Verification code available” notification, even if no field is focused. Keep digits out of notification history. Focus a supported OTP field before or after arrival to see a small **Fill code** button.
3. On explicit activation, revalidate the original target, unlocked session, code lifetime and field contents. Insert directly once. Dismiss on focus change, consumption or expiry. Clear on lock, suspend, pause and unpair. If two codes overlap, require selection in trusted desktop UI. Never guess which service sent a code.
4. On unsupported fields, keep the notification and offer a short-lived reveal in a local window for manual entry. Never read, write, save or restore the clipboard. Never type into whichever window happens to be active.

The CLI and optional Hex-style settings window use the same restricted local interface for pairing, device removal, connection health, startup and permissions. No command for dumping codes. Run one instance per graphical session with user-only IPC and peer checks. Keep the fill channel separate from settings. No local HTTP listener.

## Prove fill before building settings

- **Browser path on both platforms.** Only if native coverage falls short, prototype Chromium first, then Firefox. A content script can anchor a button to an empty, visible `autocomplete="one-time-code"` field without global coordinates. Use [native messaging](https://developer.chrome.com/docs/extensions/develop/concepts/native-messaging) with an allowlisted extension ID. Grant site access per origin. Send availability only until approval. Treat pages as untrusted. Use browser-controlled confirmation showing the destination origin for new sites, reject synthetic actions, and bind each approval to one active tab, document, origin and element. Abort on navigation or changed focus. Skip cross-origin frames and password fields initially. Verify controlled forms receive input events. The destination page can read a filled code.
- **macOS native.** Bundle the agent for stable permissions. With Accessibility consent, inspect focused elements and bounds, try a non-activating panel, and [set a writable accessibility value](https://developer.apple.com/documentation/applicationservices/1460434-axuielementsetattributevalue). Test focus retention, multi-monitor scaling and denied permissions.
- **Wayland native.** Test [AT-SPI EditableText](https://gnome.pages.gitlab.gnome.org/at-spi2-core/libatspi/method.EditableText.insert_text.html) on GTK and Qt under Hyprland. Measure field discovery, geometry, positioning and insertion separately. Do not assume portable global window placement under [Wayland](https://wayland.freedesktop.org/docs/book/Protocol.html). Where only insertion works, try a user-bound shortcut with a fresh target check. Report unsupported combinations in doctor. Use Hyprland IPC and layer-shell. Avoid root and simulated paste.
- Give the extension priority on supported sites to avoid duplicate prompts. Test alongside Bitwarden. Start with single fields. Add split boxes only after proving safe grouping.

Use Blood for daemon state, CLI and policy. Keep native bindings small. Verify packaging, callbacks, reconnects and platform libraries in an early spike. [Blood releases](https://github.com/anomalyco/blood/releases) describe pre-alpha tooling, macOS 15+ Apple Silicon and Linux CPU constraints. Verify actual target machines before committing to distribution. Use established platform or library TLS and authenticated encryption implementations through bindings. Defer [Blood UI](https://github.com/anomalyco/blood) dependencies until the settings decision.

## Delivery across unrelated networks

Prefer a small self-hostable Blood service on a public HTTPS endpoint. Only the service needs inbound connectivity. The desktop holds an outbound authenticated WebSocket over TLS. Android makes a short outbound HTTPS POST per paired desktop on each accepted event. No always-on phone socket, discovery, inbound phone port or Google push dependency.

Alternatives worth considering

- An existing MQTT broker with per-device ACLs, bounded sessions and message expiry saves transport work. It still needs pairing, revocation, client integration and careful persistence settings.
- A private mesh VPN is attractive for a personal deployment if every device already participates. It adds an installation and background connectivity requirement. LAN-only delivery misses the cellular-to-laptop case.
- A managed WebSocket service can replace hosting later. Keep the same encrypted envelopes and require bounded retention. Check provider logging and connection costs first.

### Trust and lifetime

- Begin with one phone and one laptop. Use a reviewed authenticated pairing protocol and maintained libraries. The desktop QR carries the relay address, desktop public identity and a single-use, short-lived pairing secret. Confirm the peer on both devices and bind both identities independently of relay claims. Never put secrets in URLs or logs. Store long-lived secrets using Android Keystore, Keychain or Secret Service. Fail closed if storage is unavailable.
- Give each pair a random mailbox with separate publish and subscribe credentials. Authenticate access, cap payload size, queue depth and request rate. Rotate or delete credentials on removal. Stop sending locally immediately on revocation. A compromised relay can observe timing, addresses and sizes, delay or drop messages. It must never obtain plaintext or be able to forge accepted codes.
- Encrypt and authenticate separately for each recipient. Protect version, pair ID, event ID, original message time, expiry and code string, preserving leading zeros. Keep routing data minimal and bind it to the authenticated contents. Never serialize the Android Code object, which includes the entire Message. No sender, message body, app name, URL or field data leaves its device.
- Start with a 120-second lifetime from message time. Reject stale or implausibly future-dated events on both ends. In CodePipeline, after CodeFilter accepts, skip test events and enqueue independently of local copy, notification and fill settings. Add INTERNET only with sync, disabled by default. Use bounded asynchronous retries in memory. Android process death or network restrictions can lose an event. Test with the screen off and battery saver enabled.
- Keep a bounded RAM queue of ciphertext per mailbox. Deliver on connect, acknowledge after validation, expire or delete on receipt. An ACK means received, not filled. Retry with the same event ID. Keep replay markers through expiry across daemon restarts using only opaque IDs and deadlines. A relay restart may lose pending codes. No payload logs, backups, analytics or persistent code history.

## Implementation order and exit criteria

1. **Local vertical slice.** Feed synthetic events into Blood on both systems. Show a notification and fill a real test form. Record native and extension coverage, including focus races, locked sessions, clipboard preservation and unsupported fields. Decide whether an extension is acceptable for web coverage.
2. **Protocol and relay.** Freeze v1 fixtures after choosing interoperable reviewed libraries. Test pairing substitution, wrong recipients, tampering, replay, TTL, disconnects, queue overflow and revocation with synthetic data.
3. **Phone integration.** Pair and deliver from cellular to a laptop on unrelated Wi-Fi. Test Android rebinds, duplicates, laptop sleep and relay outage. Verify local actions still work offline and inspect logs for accidental disclosure.
4. **Package and evaluate.** Verify login startup, upgrades, permissions and uninstallation. Add the settings window if terminal pairing or troubleshooting proves awkward. Keep notifications and fill independent of that choice.
