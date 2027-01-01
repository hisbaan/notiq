# Shared relay

Run one relay behind a TLS proxy. Phones and desktops initiate outbound connections. Anyone who can reach the relay can create a mailbox. No accounts or server-wide secret are required.

Each desktop generates a random 256-bit mailbox ID. Anyone with the ID can receive, acknowledge or submit encrypted messages for that mailbox. Keep the ID, QR and Authorization header out of logs. The separate encryption key stays on the devices.

Use the [published container](../README.md) or build it with `make docker`. For a native build, run `make build/relay` from the repository root and start `relay/mailbox`.

| Environment variable | Purpose |
| --- | --- |
| `NOTIQ_PORT` | Defaults to 8711. Set to 0 for an OS-assigned port printed to stdout during tests. |
| `NOTIQ_BIND_ALL` | The native process binds to loopback by default. The image sets this to 1 to listen on all container IPv4 interfaces. |

Keep the plaintext listener on a private network accessible to the proxy. Forward `POST /v1/code` with a Content-Length header, uncached `GET /v1/confirmation` requests and WebSocket upgrades on `/v1/receive`. Preserve the Authorization header on all three routes.

A WebSocket or a post creates a mailbox, including when the desktop is offline. The relay keeps up to 1,024 mailboxes in memory and reclaims empty ones once their reader disconnects and any messages, rate limit and pairing proof expire. Restarting drops all queued data. Run a single instance since replicas do not share state.

The relay wakes on socket activity and timer deadlines. It accepts up to eight new connections per 10 ms window, with 256 simultaneous connections and up to 224 readers. Existing readers can receive queued messages while new connections wait. Incomplete HTTP requests time out after two seconds. A reader that misses the ten-second acknowledgement deadline disconnects, leaving unexpired messages available for redelivery.

At capacity, new requests can wait, time out or receive HTTP 503. Apply per-client connection and request limits at the proxy for public deployments. A flood can still disrupt delivery across mailboxes. See the [protocol](../protocol/README.md) for delivery limits and acknowledgements.

When upgrading from the single-user relay, unpair on Android before updating to remove the old saved key. Upgrade the relay, desktop and Android app together. Run `notiq unpair` on each previously paired desktop, then run `notiq pair` and scan its new QR. If Android was already updated, it ignores the old record and you can scan directly.
