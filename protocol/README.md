# Shared relay protocol

## Pairing

The terminal QR contains five space-delimited fields.

```text
notiq2 HOST MAILBOX BOOTSTRAP EXPIRES_MS
```

`HOST` is the relay hostname with an optional port. `MAILBOX` is a fresh, random 32-byte desktop-generated credential encoded as lowercase hex. `BOOTSTRAP` is an independent 32-byte key encoded as unpadded base64url. The QR expires two minutes after generation. Both devices check the expiry in Unix milliseconds.

Scan the intended terminal privately and verify the relay hostname. Anyone recording the QR can impersonate a phone during pairing or recover the event key from a recorded pairing exchange. The protocol lacks forward secrecy. Treat it as experimental.

Android encrypts the pairing request with the bootstrap key and posts it through the mailbox. HTTP 204 acknowledges queueing only. After storing the event key in the platform secret store, the desktop sends `confirm PROOF` instead of a normal acknowledgement. PROOF is lowercase hex HMAC-SHA256 keyed by the decoded event key over the ASCII prefix `notiq2 confirm ` followed by the exact base64url pairing body. The relay acknowledges with `confirmed`.

Android polls `GET /v1/confirmation` using the mailbox bearer token. HTTP 204 means pending. HTTP 200 carries the 64-character proof. The relay retains it for two minutes. Android verifies the proof and QR deadline before saving the pairing. If confirmation is interrupted after desktop storage, unpair the desktop before scanning a replacement QR.

## Delivery

1. The desktop connects to `wss://HOST/v1/receive` with `Authorization: Bearer MAILBOX`. The relay sends `ready` immediately after upgrading. A second reader for the same mailbox receives HTTP 409.
2. Android sends `POST https://HOST/v1/code` with the mailbox bearer token and a Content-Length header. The relay accepts up to 512 base64url characters per body. It rejects chunked requests.
3. The [mailbox](../relay/main.blood) holds up to eight entries for two minutes each. Identical queued bodies count as one entry. HTTP 204 means accepted, including duplicates. HTTP 429 indicates a full queue or a new post within the rate limit interval of 500 milliseconds.
4. The desktop receives one body per WebSocket text frame and replies `ack` after processing or discarding it. Disconnecting before acknowledgement permits redelivery. An acknowledgement says nothing about whether the user filled a field.

The relay sends WebSocket pings every 15 seconds. The daemon reconnects after 45 seconds without an incoming event.

Android pairs with each desktop separately and encrypts and posts a copy of each code with that desktop’s own event key and mailbox ID. Each mailbox has independent acknowledgements, retries and confirmation state.

Unpair on Android to stop new sends to that desktop. Desktop unpair deletes its local secret. Neither operation recalls in-flight or queued messages. Pairing again generates a new mailbox and keys.

## Encrypted bodies

Encode the concatenation of a 12-byte nonce, AES-256-GCM ciphertext and a 16-byte tag as unpadded base64url. There is no associated data. Android generates a fresh nonce for each event and retries the same encoded body. The relay sees credentials, sizes, IP addresses and timing. It can drop or delay events.

| Plaintext | Encryption key | Meaning |
| --- | --- | --- |
| `pair KEY` | `BOOTSTRAP` | Android generates a 32-byte event key and encodes it as unpadded base64url. |
| `receive UNIX_MS DIGITS` | `KEY` | Original message timestamp in Unix milliseconds and 4–10 ASCII digits, preserving leading zeros. |

The desktop rejects future timestamps and codes at least two minutes old. It stores SHA-256 digests of encoded event bodies with expiry times for replay suppression. Subsequent deliveries prune expired records. The replay file contains neither plaintext nor event bodies.

The [shared test vector](vector.txt) uses key bytes 0 through 31, nonce bytes 0 through 11 and plaintext `receive 1700000000000 012345`. These fixed values are for tests only.

## Tracing a missed delivery

1. In Android **Diagnostics**, find the desktop number and the `delivery=` ID near the notification time. Each paired desktop gets its own ID. Retries reuse it. HTTP 204 means the relay accepted the submission.
2. Search the relay's stderr for that ID, for example with `docker logs notiq-relay 2>&1 | grep -F 'delivery=c824e10e40c1'`. The example uses the test vector. `reader=false` means no desktop was connected at submission time. Look for a later send, disconnect, expiry or acknowledgement.
3. Run `notiq status` on the desktop for the most recent delivery since daemon startup. The daemon also writes connection changes, delivery outcomes and acknowledgement attempts to stderr. A desktop can acknowledge a discarded message. A successful notification request does not guarantee the OS displayed a banner.

The ID is the first 12 lowercase hex characters of SHA-256 over the exact base64url encrypted frame. It is diagnostic metadata and has no role in authentication. The delivery records omit codes, frames, mailbox IDs, keys and addresses. Logs can still reveal timing and link events across devices. Share only the relevant delivery lines. Android's full Diagnostics export also contains notification text and codes.
