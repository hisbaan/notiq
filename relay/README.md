# Single-user relay

Build `blood build -o mailbox` in this directory with Blood 0.0.22. The Blood process serves both endpoints on 127.0.0.1 port 8711. Expose only HTTPS on your server with a public hostname and a valid certificate.

Generate one independent random reader token per deployment with `openssl rand -hex 32`. Store it as NOTIQ_READER in a protected environment file readable only by the service administrator. Provide it to the desktop during pairing. Keep it out of logs, URLs and shell history.

Run `./mailbox` with NOTIQ_READER set. Run Caddy separately with NOTIQ_HOST set to the public DNS name and this directory's Caddyfile. Keep access logs free of credentials and bodies. Use a single relay instance. For systemd, the example unit expects the checkout at /opt/notiq and the reader token in /etc/notiq-relay.env.

The mailbox holds up to eight ciphertexts for at most two minutes. A restart drops pending messages and publisher authorization until the desktop reconnects. Confirm the desktop reports online before relying on it. Rotate the reader token and restart the service if a desktop is lost. Re-pair both devices afterwards.
