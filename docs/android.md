# Android notification access and code handling

## Setup and troubleshooting

Grant Notiq notification access so it can read incoming messages. The permission to post notifications controls Notiq's own alerts and test messages. Enable the accessibility service if you want Notiq to fill fields in other apps.

Android can flag a notification as sensitive and replace its contents with a placeholder. These are separate signals. A trusted listener can see the original text of a flagged notification. If the system hides the sensitivity flag from the app, Diagnostics reports it as unknown.

If a code is missing, open Diagnostics and check the following.

1. Look for the notification or an update to the same conversation. A messaging app may update a posted conversation instead of posting a separate notification. Choose **With codes** to see what Notiq detected or **Redacted** to find messages Android hid.
2. If the content is hidden, check sensitive notification access. [Grants](../app/src/main/java/com/hisbaan/notiq/setup/Grants.kt) sets the app-op before enabling the listener because Android evaluates trust when the listener binds. Use the setup screen for Shizuku or adb commands. A companion association in Diagnostics can also affect trust. This is independent of pairing a desktop.
3. Choose **Events** to check for source exclusions, listener changes and desktop delivery attempts. Check the timestamp of the newest message. Reconnecting the listener can rescan notifications already in the shade. [CodeFilter](../core/src/main/kotlin/com/hisbaan/notiq/core/CodeFilter.kt) rejects stale and repeated codes.
4. Use a test notification to exercise local actions. It bypasses source selection and cannot establish whether Android redacts real messages. To check redaction, use an incoming notification the system flags as sensitive.

Diagnostics can contain private message text and codes, including notifications excluded by source settings. **Copy log** and **Clear** apply to the full log, even when a filter is selected. Debuggable builds also append these details to the app's private `files/diagnostics.txt`. Treat logs and screenshots as sensitive.

## How a code reaches an action

[NotiqListener](../app/src/main/java/com/hisbaan/notiq/listener/NotiqListener.kt) receives posts and updates. Keep the listener and accessibility service component names stable across upgrades because Android stores grants against them.

[NotificationReader](../app/src/main/java/com/hisbaan/notiq/notification/NotificationReader.kt) skips group summaries, ongoing notifications, media and Notiq's own output except its test channel. For conversations it checks the newest message and skips outgoing replies. For other notifications it combines the title with expanded text, inbox lines or the short text. The [Kotlin core](../core/src/main/kotlin/com/hisbaan/notiq/core/) handles extraction, filtering and field detection without Android services.

[CodePipeline](../app/src/main/java/com/hisbaan/notiq/codes/CodePipeline.kt) waits for saved settings before dispatching actions. Local actions work independently of desktop connectivity.

- Clipboard cleanup checks a random tag through Shizuku before clearing a copy. If the check is unavailable, Notiq leaves the clipboard alone. Android field filling can also use paste as a fallback.
- The accessibility service watches focus while a fill offer is active. The fill mode and field detector determine whether to offer a chip or fill automatically.
- [Desktop sync](../desktop/README.md) excludes test notifications. Android encrypts the numeric code and message timestamp for the paired desktop. Message text, app name and sender stay on the phone. Android Keystore protects the local pairing record.

## Recover desktop sync

On Android 17 or later, if the relay is on your LAN, open **Settings → Desktop sync → Allow local network access** and grant **Nearby devices**. This also enables delivery for existing pairings. Public relays work without this permission.

Android excludes the encrypted pairing preferences from cloud backup and device transfer. Settings checks the record against the device's Keystore key. If the record cannot be decrypted, sending stops and Settings offers **Unpair**. Remove the pairing on both devices and scan a fresh QR to reconnect.
