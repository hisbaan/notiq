#!/bin/sh
# Only the test GTK process and native adapter join this private accessibility bus.
set -eu
export XDG_DATA_DIRS="${NOTIQ_ATSPI:?Use nix develop .#desktop}/share:${XDG_DATA_DIRS:-}"
export GTK_A11Y=atspi GDK_BACKEND=wayland GIO_USE_VFS=local
unset NO_AT_BRIDGE AT_SPI_BUS_ADDRESS
(cd protocol/fixture && blood build -o field)
exec dbus-run-session -- sh -ec '
    "$NOTIQ_ATSPI/libexec/at-spi2-registryd" &
    sleep .4
    ./protocol/fixture/field &
    field=$!
    (cd desktop && BLOOD_NO_VERDICT_CACHE=1 NOTIQ_PRIVATE_TEST="$field" blood test linux -k "private GTK field")
    wait "$field"
'
