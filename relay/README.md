# Single-user relay

Build with Blood 0.0.22 using `blood build -o mailbox` in this directory. Run `./mailbox` with `NOTIQ_READER` set to a private 32-byte token encoded as 64 lowercase hex digits. Supply the same token to the desktop during pairing.

The existing infrastructure handles TLS and routing. The relay listens on `127.0.0.1:8711`, so the proxy must be able to reach that loopback interface. Set `NOTIQ_PORT` to override the default port. A value of 0 requests an OS-assigned port and prints it to stdout for the integration test. Forward `POST /v1/code` and WebSocket upgrades on `/v1/receive` with the Authorization header intact.

Run a single instance. The mailbox holds up to eight ciphertexts for at most two minutes. A restart drops pending messages and publisher authorization until the desktop reconnects.
