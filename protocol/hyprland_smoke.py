"""Interactive smoke test. Run under a private dbus-run-session with AT-SPI."""
import os
import subprocess
import sys
import threading
from pathlib import Path

import gi
gi.require_version("Gtk", "3.0")
from gi.repository import Gtk, GLib

if __name__ != "__main__" or not os.environ.get("NOTIQ_PRIVATE_TEST"):
    raise SystemExit("Run through hyprland_smoke.sh on an isolated bus")

window = Gtk.Window(title="Notiq synthetic OTP test")
entry = Gtk.Entry()
entry.get_accessible().set_name("Verification code")
window.add(entry)
window.show_all()
entry.grab_focus()
child = subprocess.Popen([sys.executable, Path(__file__).resolve().parents[1] / "desktop/native.py"],
                         stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)


def approve():
    for line in child.stdout:
        if line.startswith("focus "):
            child.stdin.write("insert " + line.split()[1] + " 012345\n")
            child.stdin.flush()
            return


threading.Thread(target=approve, daemon=True).start()
entry.connect("changed", lambda *_: Gtk.main_quit())
GLib.timeout_add_seconds(5, Gtk.main_quit)
Gtk.main()
child.terminate()
child.wait()
assert entry.get_text() == "012345", "No synthetic fill received"
print("GTK field filled")
