#!/usr/bin/env bash
# Run once with OpenSSL 3. Keep the output directory outside the checkout.
set -euo pipefail
umask 077
mkdir "${1:?Provide a new backup directory}"
cd "$1"
openssl rand -hex 32 > password
openssl req -new -x509 -newkey rsa:3072 -days 7300 -sha256 \
    -subj '/CN=Notiq macOS Signing' -addext 'basicConstraints=critical,CA:FALSE' \
    -addext 'keyUsage=critical,digitalSignature' -addext 'extendedKeyUsage=critical,codeSigning' \
    -passout file:password -keyout key.pem -out cert.pem
# Use PKCS#12 algorithms supported by macOS security import.
openssl pkcs12 -export -inkey key.pem -in cert.pem -out notiq.p12 \
    -passin file:password -passout stdin < password \
    -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1
rm key.pem
openssl x509 -in cert.pem -noout -fingerprint -sha1
