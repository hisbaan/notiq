"""Short-lived native offer surface. Only a confirmed fill returns digits via stdin."""
import os
import re
import select
import sys

OTP = re.compile(r"\b(otp|one[- ]time (code|password)|verification code|security code|2fa code|authentication code)\b", re.I)


def emit(line):
    print(line, flush=True)


def response(generation):
    if select.select([sys.stdin], [], [], 0)[0]:
        line = sys.stdin.readline().strip()
        if not re.fullmatch(f"insert {generation} [0-9]{{4,10}}", line):
            sys.exit()
        return line.split()[2]


def linux():
    import gi
    import json
    import socket
    import subprocess
    gi.require_version("Atspi", "2.0")
    gi.require_version("Gdk", "3.0")
    gi.require_version("Gtk", "3.0")
    gi.require_version("GtkLayerShell", "0.1")
    from gi.repository import Atspi, Gdk, GLib, Gtk, GtkLayerShell as Layer

    Atspi.init()
    win = Gtk.Window()
    Layer.init_for_window(win)
    Layer.set_namespace(win, "notiq")
    Layer.set_layer(win, Layer.Layer.OVERLAY)
    Layer.set_keyboard_mode(win, Layer.KeyboardMode.NONE)
    for edge in (Layer.Edge.LEFT, Layer.Edge.TOP):
        Layer.set_anchor(win, edge, True)
    button = Gtk.Button(label="Fill code")
    win.add(button)
    field = None
    generation = 0
    display = Gdk.Display.get_default()

    def active_window():
        return json.loads(subprocess.check_output(["hyprctl", "-j", "activewindow"], timeout=1))

    def locked():
        # A Hyprland session generally uses hyprlock. Also honor logind for other lockers.
        if subprocess.run(["pgrep", "-u", str(os.getuid()), "-x", "hyprlock"],
                          stdout=subprocess.DEVNULL).returncode == 0:
            return True
        session = os.environ.get("XDG_SESSION_ID", "auto")
        state = subprocess.run(["loginctl", "show-session", session, "-p", "LockedHint", "--value"],
                               capture_output=True, timeout=1)
        return state.returncode != 0 or state.stdout.strip() != b"no"

    def valid(obj):
        if obj is None:
            return False
        states = obj.get_state_set()
        return (all(states.contains(s) for s in (Atspi.StateType.FOCUSED, Atspi.StateType.EDITABLE,
                                                  Atspi.StateType.SHOWING))
                and obj.get_role() in (Atspi.Role.ENTRY, Atspi.Role.TEXT)
                and obj.is_editable_text() and obj.get_character_count() == 0
                and OTP.search((obj.get_name() or "") + " " + (obj.get_description() or ""))
                and obj.get_process_id() == active_window().get("pid"))

    def blur():
        nonlocal field
        field = None
        win.hide()
        emit("blur")

    def position():
        # Wayland clients only know their window-local coordinates.
        rect = field.get_extents(Atspi.CoordType.WINDOW)
        window = active_window()
        if window.get("pid") != field.get_process_id() or "at" not in window:
            blur()
            return
        left, top = window["at"]
        x0, y0 = left + rect.x, top + rect.y
        if rect.width <= 0 or rect.height <= 0:
            win.hide()
            return
        monitor = display.get_monitor_at_point(x0, y0)
        bounds = monitor.get_geometry()
        x, y = x0 - bounds.x, y0 - bounds.y
        if not (0 <= x < bounds.width and 0 <= y < bounds.height):
            win.hide()
            return
        Layer.set_monitor(win, monitor)
        Layer.set_margin(win, Layer.Edge.LEFT, min(x, bounds.width - 120))
        Layer.set_margin(win, Layer.Edge.TOP, y + rect.height + 4 if y + rect.height + 50 < bounds.height else max(0, y - 46))
        win.show_all()

    def focus(obj):
        nonlocal field, generation
        blur()
        if valid(obj):
            field = obj
            generation += 1
            emit(f"focus {generation}")
            position()

    def changed(event, *args):
        if event.detail1:
            focus(event.source)
        elif event.source == field:
            blur()

    def tick():
        if locked():
            Gtk.main_quit()
            return False
        digits = response(generation)
        try:
            if digits:
                if valid(field):
                    field.insert_text(0, digits, len(digits))
                Gtk.main_quit()
            elif field is not None:
                if valid(field):
                    position()
                else:
                    blur()
        except (GLib.Error, OSError, subprocess.SubprocessError, ValueError):
            blur()
            if digits:
                Gtk.main_quit()
        return True

    events = socket.socket(socket.AF_UNIX)
    events.connect(os.path.join(os.environ["XDG_RUNTIME_DIR"], "hypr",
                                os.environ["HYPRLAND_INSTANCE_SIGNATURE"], ".socket2.sock"))

    def compositor(*args):
        data = events.recv(8192)
        if not data:
            Gtk.main_quit()
            return False
        if any(key in data for key in (b"activewindowv2>>", b"workspace>>", b"focusedmon>>")):
            blur()
        return True

    GLib.io_add_watch(events.fileno(), GLib.IO_IN | GLib.IO_HUP, compositor)
    listener = Atspi.EventListener.new(changed)
    listener.register("object:state-changed:focused")
    button.connect("clicked", lambda *_: emit(f"fill {generation}"))
    GLib.timeout_add(250, tick)
    # Bound the initial search. Later focus changes arrive via AT-SPI.
    def initial():
        pid = active_window().get("pid")
        root = Atspi.get_desktop(0)
        queue = [root.get_child_at_index(i) for i in range(root.get_child_count())]
        queue = [obj for obj in queue if obj and obj.get_process_id() == pid]
        for _ in range(256):
            if not queue or field is not None:
                break
            obj = queue.pop(0)
            if obj and obj.get_state_set().contains(Atspi.StateType.FOCUSED):
                focus(obj)
            elif obj:
                queue.extend(obj.get_child_at_index(i) for i in range(min(32, obj.get_child_count())))
        return False
    if locked():
        return
    GLib.idle_add(initial)
    Gtk.main()


def mac():
    import AppKit as A
    import ApplicationServices as AX
    import Quartz as Q
    from PyObjCTools import AppHelper

    app = A.NSApplication.sharedApplication()
    app.setActivationPolicy_(A.NSApplicationActivationPolicyAccessory)
    if not AX.AXIsProcessTrusted():
        return
    system = AX.AXUIElementCreateSystemWide()

    def attr(obj, name):
        err, value = AX.AXUIElementCopyAttributeValue(obj, name, None)
        return value if not err else None

    def current():
        obj = attr(system, "AXFocusedUIElement")
        if (obj and attr(obj, "AXRole") == "AXTextField" and attr(obj, "AXSubrole") != "AXSecureTextField"
                and any(OTP.search(attr(obj, key) or "") for key in ("AXTitle", "AXDescription", "AXPlaceholderValue"))
                and attr(obj, "AXValue") == ""):
            return obj

    class Click(A.NSObject):
        def fill_(self, sender):
            emit(f"fill {generation}")

    generation = 0
    field = None
    panel = A.NSPanel.alloc().initWithContentRect_styleMask_backing_defer_(
        ((0, 0), (104, 34)), A.NSWindowStyleMaskNonactivatingPanel, A.NSBackingStoreBuffered, False)
    panel.setLevel_(A.NSFloatingWindowLevel)
    panel.setHidesOnDeactivate_(False)
    target = Click.alloc().init()
    button = A.NSButton.buttonWithTitle_target_action_("Fill code", target, "fill:")
    panel.setContentView_(button)

    def poll():
        nonlocal field, generation
        if (Q.CGSessionCopyCurrentDictionary() or {}).get("CGSSessionScreenIsLocked"):
            app.terminate_(None)
            return
        digits = response(generation)
        obj = current()
        if digits:
            if obj and obj == field:
                AX.AXUIElementSetAttributeValue(obj, "AXValue", digits)
            app.terminate_(None)
            return
        if field != obj:
            panel.orderOut_(None)
            field = obj
            generation += 1
            emit(f"focus {generation}" if obj else "blur")
        if field:
            ok, pos = AX.AXValueGetValue(attr(field, "AXPosition"), AX.kAXValueCGPointType, None)
            if ok:
                panel.setFrameOrigin_((pos.x, A.NSScreen.screens()[0].frame().size.height - pos.y + 4))
                panel.orderFrontRegardless()
        AppHelper.callLater(.2, poll)

    AppHelper.callAfter(poll)
    AppHelper.runEventLoop()


if __name__ == "__main__":
    mac() if sys.platform == "darwin" else linux()
