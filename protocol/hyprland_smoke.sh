#!/bin/sh
# Only the test GTK process and native adapter join this private accessibility bus.
set -eu
export XDG_DATA_DIRS="${NOTIQ_ATSPI:?Use nix develop .#desktop}/share:${XDG_DATA_DIRS:-}"
export GTK_A11Y=atspi GDK_BACKEND=wayland GIO_USE_VFS=local
unset NO_AT_BRIDGE AT_SPI_BUS_ADDRESS
exec dbus-run-session -- sh -ec '
    "$NOTIQ_ATSPI/libexec/at-spi2-registryd" &
    sleep .4
    NOTIQ_PRIVATE_TEST=1 python3 protocol/hyprland_smoke.py
'
