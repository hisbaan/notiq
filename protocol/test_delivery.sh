#!/bin/sh
# Exercise the desktop's TLS and HTTP upgrade with a temporary private trust root.
set -eu
(cd relay && blood build -o mailbox)
tmp=$(mktemp -d)
cleanup() {
    if test -n "${proxy:-}"; then kill "$proxy" 2>/dev/null || true; fi
    if test -n "${relay:-}"; then kill "$relay" 2>/dev/null || true; fi
    rm -f "$tmp"/ca.* "$tmp"/server.* "$tmp/Caddyfile" "$tmp/ext"
    rmdir "$tmp"
}
trap cleanup EXIT
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 1 -subj /CN=NotiqTest \
    -keyout "$tmp/ca.key" -out "$tmp/ca.pem" -addext basicConstraints=critical,CA:true
openssl req -new -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=localhost \
    -keyout "$tmp/server.key" -out "$tmp/server.csr"
printf 'subjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' > "$tmp/ext"
openssl x509 -req -in "$tmp/server.csr" -CA "$tmp/ca.pem" -CAkey "$tmp/ca.key" \
    -CAcreateserial -days 1 -out "$tmp/server.pem" -extfile "$tmp/ext"
cat > "$tmp/Caddyfile" <<END
{
    admin off
    auto_https off
    persist_config off
}
https://127.0.0.1:18712 {
    bind 127.0.0.1
    tls $tmp/server.pem $tmp/server.key
    reverse_proxy 127.0.0.1:8711
}
END
NOTIQ_READER=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa ./relay/mailbox &
relay=$!
caddy run --config "$tmp/Caddyfile" &
proxy=$!
sleep .5
kill -0 "$relay" "$proxy"
cd desktop
NOTIQ_TEST_CA="$tmp/ca.pem" BLOOD_NO_VERDICT_CACHE=1 blood test -k "loopback delivery"
