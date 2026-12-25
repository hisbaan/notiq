# Single-user relay

Run one relay behind a TLS proxy reachable by both the phone and desktop. Both clients initiate outbound connections. Neither needs an inbound port.

Use the [published container](../README.md) or build it with `make docker`. For a native build, run `make build/relay` from the repository root and start `relay/mailbox`.

| Environment variable | Purpose |
| --- | --- |
| `NOTIQ_READER` | Required private token of 32 random bytes encoded as 64 lowercase hex digits. Enter the same token during desktop pairing. |
| `NOTIQ_PORT` | Defaults to 8711. Set to 0 for an OS-assigned port printed to stdout during tests. |
| `NOTIQ_BIND_ALL` | The native process binds to loopback by default. The image sets this to 1 to listen on all container IPv4 interfaces. |

Pass credentials at runtime. Keep the plaintext listener on a private network accessible to the proxy. Forward `POST /v1/code` with a Content-Length header, uncached `GET /v1/confirmation` requests and WebSocket upgrades on `/v1/receive`. Preserve the Authorization header on all three routes.

The mailbox and publisher registration live in memory. A restart discards queued messages and rejects new posts until the desktop reconnects and registers its publisher token. Multiple replicas would have separate mailboxes. See the [protocol](../protocol/README.md) for delivery limits and acknowledgements.
