#!/usr/bin/env python3
"""Open application windows maximized while the desktop is on the phone.

A desktop application opens at the size it would have on a monitor, which
is wider than a phone held upright, so it hangs off the screen. While the
UI scale is 2 (the phone; see display-scale.sh) every new application
window is maximized, the way phone apps fill the screen. On a monitor
(scale 1) windows open at their own size.

    linx-windows.py          watch for new windows (runs with the desktop)
    linx-windows.py --all    maximize the windows already open, for when
                             the desktop moves back to the phone

It talks to X through ctypes, so it needs nothing beyond Python and libX11,
and it waits for X events rather than polling.
"""
import collections
import ctypes
import json
import os
import re
import select
import shlex
import signal
import socket
import subprocess
import threading
import time
import struct
import sys
import zlib

SCALE_FILE = "/tmp/linx-ui-scale"

x11 = ctypes.cdll.LoadLibrary("libX11.so.6")
Window = Atom = ctypes.c_ulong

x11.XOpenDisplay.restype = ctypes.c_void_p
x11.XOpenDisplay.argtypes = [ctypes.c_char_p]
x11.XDefaultRootWindow.restype = Window
x11.XDefaultRootWindow.argtypes = [ctypes.c_void_p]
x11.XInternAtom.restype = Atom
x11.XInternAtom.argtypes = [ctypes.c_void_p, ctypes.c_char_p, ctypes.c_int]
x11.XSelectInput.argtypes = [ctypes.c_void_p, Window, ctypes.c_long]
x11.XNextEvent.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
x11.XGetWindowProperty.argtypes = [
    ctypes.c_void_p, Window, Atom, ctypes.c_long, ctypes.c_long, ctypes.c_int, Atom,
    ctypes.POINTER(Atom), ctypes.POINTER(ctypes.c_int), ctypes.POINTER(ctypes.c_ulong),
    ctypes.POINTER(ctypes.c_ulong), ctypes.POINTER(ctypes.c_void_p),
]
x11.XGetTransientForHint.argtypes = [ctypes.c_void_p, Window, ctypes.POINTER(Window)]
x11.XSendEvent.argtypes = [ctypes.c_void_p, Window, ctypes.c_int, ctypes.c_long, ctypes.c_void_p]
x11.XFree.argtypes = [ctypes.c_void_p]
x11.XGetWMNormalHints.argtypes = [ctypes.c_void_p, Window, ctypes.c_void_p, ctypes.POINTER(ctypes.c_long)]
x11.XSetWMNormalHints.argtypes = [ctypes.c_void_p, Window, ctypes.c_void_p]
x11.XDisplayWidth.argtypes = [ctypes.c_void_p, ctypes.c_int]
x11.XDisplayHeight.argtypes = [ctypes.c_void_p, ctypes.c_int]
x11.XResizeWindow.argtypes = [ctypes.c_void_p, Window, ctypes.c_uint, ctypes.c_uint]
x11.XFlush.argtypes = [ctypes.c_void_p]

PROPERTY_NOTIFY = 28
CLIENT_MESSAGE = 33
PROPERTY_CHANGE_MASK = 1 << 22
SUBSTRUCTURE_NOTIFY_MASK = 1 << 19
SUBSTRUCTURE_REDIRECT_MASK = 1 << 20
XA_ATOM = 4
XA_WINDOW = 33


class PropertyEvent(ctypes.Structure):
    _fields_ = [
        ("type", ctypes.c_int), ("serial", ctypes.c_ulong), ("send_event", ctypes.c_int),
        ("display", ctypes.c_void_p), ("window", Window), ("atom", Atom),
        ("time", ctypes.c_ulong), ("state", ctypes.c_int),
    ]


class ClientMessageEvent(ctypes.Structure):
    _fields_ = [
        ("type", ctypes.c_int), ("serial", ctypes.c_ulong), ("send_event", ctypes.c_int),
        ("display", ctypes.c_void_p), ("window", Window), ("message_type", Atom),
        ("format", ctypes.c_int), ("data", ctypes.c_long * 5),
    ]


class SizeHints(ctypes.Structure):
    _fields_ = [
        ("flags", ctypes.c_long), ("x", ctypes.c_int), ("y", ctypes.c_int),
        ("width", ctypes.c_int), ("height", ctypes.c_int),
        ("min_width", ctypes.c_int), ("min_height", ctypes.c_int),
        ("max_width", ctypes.c_int), ("max_height", ctypes.c_int),
        ("width_inc", ctypes.c_int), ("height_inc", ctypes.c_int),
        ("min_aspect_x", ctypes.c_int), ("min_aspect_y", ctypes.c_int),
        ("max_aspect_x", ctypes.c_int), ("max_aspect_y", ctypes.c_int),
        ("base_width", ctypes.c_int), ("base_height", ctypes.c_int),
        ("win_gravity", ctypes.c_int),
    ]


P_MIN_SIZE = 1 << 4


class CursorEvent(ctypes.Structure):
    # XFixesCursorNotifyEvent
    _fields_ = [
        ("type", ctypes.c_int), ("serial", ctypes.c_ulong), ("send_event", ctypes.c_int),
        ("display", ctypes.c_void_p), ("window", Window), ("subtype", ctypes.c_int),
        ("cursor_serial", ctypes.c_ulong), ("timestamp", ctypes.c_ulong), ("cursor_name", Atom),
    ]


class Event(ctypes.Union):
    # XEvent is 24 longs; the members used here are views of it.
    _fields_ = [
        ("type", ctypes.c_int), ("property", PropertyEvent), ("cursor", CursorEvent),
        ("pad", ctypes.c_long * 24),
    ]


display = x11.XOpenDisplay(None)
if not display:
    sys.exit("linx-windows: cannot open the display")
root = x11.XDefaultRootWindow(display)

# A window can be gone by the time it is asked about; Xlib's own handler
# ends the program on that, and the launcher with it.
ERROR_HANDLER = ctypes.CFUNCTYPE(ctypes.c_int, ctypes.c_void_p, ctypes.c_void_p)
ignore_errors = ERROR_HANDLER(lambda _display, _event: 0)
x11.XSetErrorHandler.argtypes = [ERROR_HANDLER]
x11.XSetErrorHandler.restype = ctypes.c_void_p
x11.XSetErrorHandler(ignore_errors)


def atom(name):
    return x11.XInternAtom(display, name.encode(), 0)


CLIENT_LIST = atom("_NET_CLIENT_LIST")
WINDOW_TYPE = atom("_NET_WM_WINDOW_TYPE")
TYPE_NORMAL = atom("_NET_WM_WINDOW_TYPE_NORMAL")
TYPE_DIALOG = atom("_NET_WM_WINDOW_TYPE_DIALOG")
WM_STATE = atom("_NET_WM_STATE")
MAXIMIZED_VERT = atom("_NET_WM_STATE_MAXIMIZED_VERT")
MAXIMIZED_HORZ = atom("_NET_WM_STATE_MAXIMIZED_HORZ")


def property_values(window, prop, kind, longest=1024):
    actual = Atom()
    fmt = ctypes.c_int()
    count = ctypes.c_ulong()
    after = ctypes.c_ulong()
    data = ctypes.c_void_p()
    status = x11.XGetWindowProperty(
        display, window, prop, 0, longest, 0, kind,
        ctypes.byref(actual), ctypes.byref(fmt), ctypes.byref(count),
        ctypes.byref(after), ctypes.byref(data),
    )
    if status != 0 or not data.value:
        return []
    # Format-32 properties come back as an array of longs.
    values = list(ctypes.cast(data, ctypes.POINTER(ctypes.c_ulong))[: count.value])
    x11.XFree(data)
    return values


def clients():
    return property_values(root, CLIENT_LIST, XA_WINDOW)


def is_app_window(window):
    """An application's own window: an ordinary one, or a dialog that
    belongs to no other window (XFCE's Settings is one). Not a dialog of
    another window, a menu or a panel."""
    transient = Window()
    if x11.XGetTransientForHint(display, window, ctypes.byref(transient)) and transient.value:
        return False
    types = property_values(window, WINDOW_TYPE, XA_ATOM)
    return not types or types[0] in (TYPE_NORMAL, TYPE_DIALOG)


def fit_minimum(window):
    """Let a window be made as small as the screen.

    Some applications ask for a minimum size wider than a phone held
    upright - Thunar 902 pixels on a 900-pixel screen - and the window
    manager then cannot maximize them, so the title bar and its close
    button end up off the edge. The minimum is lowered to the screen's
    size; the application draws in the space it gets.
    """
    hints = SizeHints()
    supplied = ctypes.c_long()
    if not x11.XGetWMNormalHints(display, window, ctypes.byref(hints), ctypes.byref(supplied)):
        return
    if not hints.flags & P_MIN_SIZE:
        return
    # Leave room for the window's border and the panel.
    width = x11.XDisplayWidth(display, 0) - 8
    height = x11.XDisplayHeight(display, 0) - 120
    if hints.min_width <= width and hints.min_height <= height:
        return
    hints.min_width = min(hints.min_width, width)
    hints.min_height = min(hints.min_height, height)
    x11.XSetWMNormalHints(display, window, ctypes.byref(hints))
    # A window already marked maximized at its too-large size stays so;
    # sizing it to the screen first lets the maximize take.
    x11.XResizeWindow(display, window, width, height)


def ask_manager(window, message, *data):
    """The EWMH way: ask the window manager to do something to a window."""
    event = ClientMessageEvent()
    event.type = CLIENT_MESSAGE
    event.window = window
    event.message_type = message
    event.format = 32
    for i, value in enumerate(data):
        event.data[i] = value
    x11.XSendEvent(
        display, root, 0, SUBSTRUCTURE_REDIRECT_MASK | SUBSTRUCTURE_NOTIFY_MASK,
        ctypes.byref(event),
    )
    x11.XFlush(display)


def maximize(window):
    fit_minimum(window)
    # _NET_WM_STATE_ADD, both ways, from an application. The window manager
    # keeps the panel visible.
    ask_manager(window, WM_STATE, 1, MAXIMIZED_VERT, MAXIMIZED_HORZ, 1)


def on_phone():
    try:
        with open(SCALE_FILE) as f:
            return f.read().strip() == "2"
    except OSError:
        return True


if "--all" in sys.argv:
    for w in clients():
        if is_app_window(w):
            maximize(w)
    sys.exit(0)

x11.XConnectionNumber.argtypes = [ctypes.c_void_p]
x11.XGetAtomName.argtypes = [ctypes.c_void_p, Atom]
x11.XGetAtomName.restype = ctypes.c_void_p

# The pointer's cursor, for the app: it turns into a text cursor over a
# field you can type into, and the app then brings up the phone's keyboard
# after a tap. X says when it changes through the XFixes extension.
CURSOR_FILE = "/tmp/linx-cursor"
NEW_WINDOW_FILE = "/tmp/linx-new-window"
# The app in front, by its window class ("TelegramDesktop", "retroarch"),
# for the gamepad's layouts per game.
ACTIVE_APP_FILE = "/tmp/linx-active-app"
ACTIVE_WINDOW = atom("_NET_ACTIVE_WINDOW")
WM_CLASS = atom("WM_CLASS")

# The open windows, for the app's menu: it lists them, brings one to the
# front and closes them. Written when they change, and when the app asks
# (a title changes without a word otherwise).
WINDOWS_FILE = "/tmp/linx-windows.json"
ICONS_DIR = "/tmp/linx-icons"
NET_WM_NAME = atom("_NET_WM_NAME")
WM_NAME = atom("WM_NAME")
NET_WM_ICON = atom("_NET_WM_ICON")
CLOSE_WINDOW = atom("_NET_CLOSE_WINDOW")
SHOWING_DESKTOP = atom("_NET_SHOWING_DESKTOP")
SKIP_TASKBAR = atom("_NET_WM_STATE_SKIP_TASKBAR")
XA_CARDINAL = 6


def property_bytes(window, prop):
    """An 8-bit property (a name), or b""."""
    actual = Atom()
    fmt = ctypes.c_int()
    count = ctypes.c_ulong()
    after = ctypes.c_ulong()
    data = ctypes.c_void_p()
    status = x11.XGetWindowProperty(
        display, window, prop, 0, 256, 0, 0,  # AnyPropertyType
        ctypes.byref(actual), ctypes.byref(fmt), ctypes.byref(count),
        ctypes.byref(after), ctypes.byref(data),
    )
    if status != 0 or not data.value:
        return b""
    raw = ctypes.string_at(data, count.value) if fmt.value == 8 else b""
    x11.XFree(data)
    return raw


def window_class(window):
    """The class half of WM_CLASS ("instance\\0Class\\0"), or ""."""
    parts = property_bytes(window, WM_CLASS).split(b"\0")
    name = parts[1] if len(parts) > 1 and parts[1] else parts[0]
    return name.decode("utf-8", "replace")


def active_changed():
    windows = property_values(root, ACTIVE_WINDOW, XA_WINDOW)
    name = window_class(windows[0]) if windows and windows[0] else ""
    try:
        with open(ACTIVE_APP_FILE + ".tmp", "w") as f:
            f.write(name)
        os.replace(ACTIVE_APP_FILE + ".tmp", ACTIVE_APP_FILE)
    except OSError:
        pass


def png(width, height, pixels):
    """A PNG of 32-bit ARGB pixels."""
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for p in pixels[y * width:(y + 1) * width]:
            rows += bytes(((p >> 16) & 255, (p >> 8) & 255, p & 255, (p >> 24) & 255))

    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data
                + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))


def best_icon(values):
    """Of a window's icons (width, height, pixels, again and again): the
    smallest that is sharp on a phone, or else the largest there is."""
    icons = []
    at = 0
    while at + 2 < len(values):
        width, height = values[at], values[at + 1]
        size = width * height
        if not 0 < width <= 512 or not 0 < height <= 512 or at + 2 + size > len(values):
            break
        icons.append((width, height, at + 2))
        at += 2 + size
    if not icons:
        return None
    sharp = [i for i in icons if i[0] >= 96]
    width, height, at = min(sharp) if sharp else max(icons)
    return width, height, values[at:at + width * height]


icon_files = {}  # window -> its icon's file name, "" when it has none


def icon_file(window):
    if icon_files.get(window):
        return icon_files[window]
    name = ""
    try:
        icon = best_icon(property_values(window, NET_WM_ICON, XA_CARDINAL, 1 << 19))
        if icon:
            data = png(*icon)
            name = "%08x.png" % (zlib.crc32(data) & 0xFFFFFFFF)
            path = os.path.join(ICONS_DIR, name)
            if not os.path.exists(path):
                os.makedirs(ICONS_DIR, exist_ok=True)
                with open(path + ".tmp", "wb") as f:
                    f.write(data)
                os.replace(path + ".tmp", path)
    except (OSError, ValueError):
        name = ""
    icon_files[window] = name
    return name


def write_windows():
    active = (property_values(root, ACTIVE_WINDOW, XA_WINDOW) or [0])[0]
    listed = []
    present = clients()
    for w in present:
        if not is_app_window(w) or SKIP_TASKBAR in property_values(w, WM_STATE, XA_ATOM):
            continue
        app = window_class(w)
        title = (property_bytes(w, NET_WM_NAME) or property_bytes(w, WM_NAME)).decode("utf-8", "replace")
        if not app and not title:
            continue
        listed.append({"id": w, "app": app, "title": title, "icon": icon_file(w), "active": w == active})
    for w in [w for w in icon_files if w not in present]:
        del icon_files[w]
    try:
        with open(WINDOWS_FILE + ".tmp", "w") as f:
            json.dump(listed, f)
        os.replace(WINDOWS_FILE + ".tmp", WINDOWS_FILE)
    except OSError:
        pass


# What the app asks of the windows arrives on the launcher's thread; X is
# spoken to from the main one only, which this pipe wakes.
asked = collections.deque()
wake_read, wake_write = os.pipe()


def do_asked():
    os.read(wake_read, 4096)
    while asked:
        action, window = asked.popleft()
        # 2: from the user, by way of a pager, so it is not refused as an
        # application pushing itself forward.
        if action == "desktop":
            ask_manager(root, SHOWING_DESKTOP, 1)
        elif window in clients():
            if action == "focus":
                ask_manager(window, ACTIVE_WINDOW, 2, 0, 0)
            elif action == "close":
                ask_manager(window, CLOSE_WINDOW, 0, 2)
    write_windows()


CURSOR_EVENT = -1
try:
    xfixes = ctypes.cdll.LoadLibrary("libXfixes.so.3")
    xfixes.XFixesQueryExtension.argtypes = [
        ctypes.c_void_p, ctypes.POINTER(ctypes.c_int), ctypes.POINTER(ctypes.c_int)]
    xfixes.XFixesSelectCursorInput.argtypes = [ctypes.c_void_p, Window, ctypes.c_ulong]
    event_base = ctypes.c_int()
    error_base = ctypes.c_int()
    if xfixes.XFixesQueryExtension(display, ctypes.byref(event_base), ctypes.byref(error_base)):
        CURSOR_EVENT = event_base.value + 1  # XFixesCursorNotify
        xfixes.XFixesSelectCursorInput(display, root, 1)  # XFixesDisplayCursorNotifyMask
except OSError:
    pass


def cursor_changed(name_atom):
    name = ""
    if name_atom:
        raw = x11.XGetAtomName(display, name_atom)
        if raw:
            name = ctypes.string_at(raw).decode("ascii", "replace")
            x11.XFree(raw)
    try:
        with open(CURSOR_FILE + ".tmp", "w") as f:
            f.write(name)
        os.replace(CURSOR_FILE + ".tmp", CURSOR_FILE)
    except OSError:
        pass
x11.XPending.argtypes = [ctypes.c_void_p]

# Some applications (Firefox) size their window again just after it
# appears, which undoes the maximize; so new windows are maximized once
# more a little later.
AGAIN_AFTER = (0.8, 2.5)

# ------------------------------------------------------------ the launcher
# The app starts Linux programs through this process rather than in a proot
# of their own: it is in the desktop's session already, so a program costs
# one process, not two (Android counts them: see linx-panel.sh), and comes
# up in the session's environment. The app's socket is the one linx-phone
# talks to; this end says it is the launcher and then reads a request a
# line: {"argv": [...], "env": {...}, "name": "Krita"}, or for the open
# windows {"window": "focus", "id": 123} ("close"; "list" and "desktop",
# which shows the desktop, take no id).
#
# Each program's output is kept in /tmp/linx-run/NAME.log. One that stops
# with an error before any window has appeared used to look like a tap that
# did nothing: the reason (the log's last telling line) goes to the desktop
# as a notification and to the app (/tmp/linx-run-failed: name, reason,
# log), which shows it with a way to share the log.
SOCKET_FILE = "/etc/linx/notify-socket"
RUN_LOGS = "/tmp/linx-run"
RUN_FAILED = "/tmp/linx-run-failed"
# What a log line that explains a failed start tends to say...
TELLING = re.compile(
    r"error|fail|cannot|can't|could not|not found|no such|denied|unable|illegal|"
    r"segmentation|abort|core dumped|bad system call|killed|symbol lookup|not supported",
    re.I,
)
# ...and lines that say such things on every start, working or not.
NOISE = re.compile(r"portal|at-spi|accessibility bus|dbind|Failed to connect to bus|DRI3|bwrap: No perm", re.I)


def run_app(request):
    argv = request.get("argv") or []
    if not argv:
        return
    name = request.get("name") or os.path.basename(argv[0])
    env = dict(os.environ)
    env.update({str(k): str(v) for k, v in (request.get("env") or {}).items()})
    os.makedirs(RUN_LOGS, exist_ok=True)
    log = os.path.join(RUN_LOGS, re.sub(r"[^A-Za-z0-9._-]", "_", name) + ".log")
    started = time.time()
    try:
        with open(log, "wb") as out:
            out.write(("$ " + " ".join(shlex.quote(a) for a in argv) + "\n").encode())
            out.flush()
            code = subprocess.call(
                argv, env=env, cwd=os.path.expanduser("~"), stdout=out, stderr=subprocess.STDOUT,
                stdin=subprocess.DEVNULL, start_new_session=True,
            )
    except OSError as err:
        with open(log, "ab") as out:
            out.write(("cannot start: %s\n" % err).encode())
        code = 127
    try:
        opened = os.path.getmtime(NEW_WINDOW_FILE) >= started
    except OSError:
        opened = False
    # One that ends with an error in its first two minutes is reported
    # even when a window had come up: a splash screen is a window too.
    if code == 0 or not request.get("name") or (opened and time.time() - started > 120):
        return
    if code < 0:
        try:
            why = "stopped by %s" % signal.Signals(-code).name
        except ValueError:
            why = "stopped by signal %d" % -code
    else:
        why = "stopped with code %d" % code
    try:
        with open(log, errors="replace") as f:
            lines = [l.strip() for l in f.read().splitlines()[1:] if l.strip()]
    except OSError:
        lines = []
    telling = [l for l in lines if TELLING.search(l) and not NOISE.search(l)]
    detail = (telling or [l for l in lines if not NOISE.search(l)] or [""])[-1][:300]
    reason = (detail + " (" + why + ")") if detail else why
    # SIGKILL, from nothing in Linux: Android's limit on child processes.
    if code in (-9, 137) or any("terminated with signal 9" in l for l in lines[-5:]):
        reason = ("Android closed it: too many Linux programs were running. Close other Linux apps and try "
                  "again, or turn on \"Disable child process restrictions\" in Developer options. (" + why + ")")
    try:
        with open(RUN_FAILED + ".new", "w") as f:
            f.write("%s\n%s\n%s\n" % (name, reason, log))
        os.replace(RUN_FAILED + ".new", RUN_FAILED)
    except OSError:
        pass
    subprocess.call(
        ["notify-send", "-u", "critical", "-i", "dialog-error", "%s did not start" % name, reason],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )


HOST_UID_FILE = "/etc/linx/host-uid"


def peer_uid_matches(sock):
    """Verify the abstract-socket server belongs to Trenchcoat's real host UID."""
    try:
        with open(HOST_UID_FILE) as f:
            expected = int(f.read().strip())
    except (OSError, ValueError):
        return True
    try:
        import struct
        creds = sock.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, struct.calcsize("3i"))
        _, uid, _ = struct.unpack("3i", creds)
        return uid == expected
    except (OSError, AttributeError, ValueError):
        return False


def launcher():
    while True:
        sock = None
        try:
            with open(SOCKET_FILE) as f:
                name = f.read().strip()
            sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            sock.connect("\0" + name)
            if not peer_uid_matches(sock):
                sock.close()
                time.sleep(3)
                continue
            sock.sendall(b'{"launcher": true}\n')
            for line in sock.makefile("r"):
                try:
                    request = json.loads(line)
                except ValueError:
                    continue
                # Taken: the app starts it itself when this does not come.
                sock.sendall(b"ok\n")
                if "window" in request:
                    asked.append((request["window"], request.get("id")))
                    os.write(wake_write, b"x")
                    continue
                threading.Thread(target=run_app, args=(request,), daemon=True).start()
        except OSError:
            pass
        finally:
            if sock is not None:
                try:
                    sock.close()
                except OSError:
                    pass
        time.sleep(3)


threading.Thread(target=launcher, daemon=True).start()

known = set(clients())
x11.XSelectInput(display, root, PROPERTY_CHANGE_MASK)
write_windows()
event = Event()
fd = x11.XConnectionNumber(display)
pending = []  # (when, window)
while True:
    now = time.monotonic()
    due = [w for when, w in pending if when <= now]
    pending = [(when, w) for when, w in pending if when > now]
    for w in due:
        if w in known and on_phone():
            maximize(w)
    if not x11.XPending(display):
        timeout = min((when for when, _ in pending), default=now + 3600) - now
        ready = select.select([fd, wake_read], [], [], max(timeout, 0))[0]
        if wake_read in ready:
            do_asked()
        continue
    x11.XNextEvent(display, ctypes.byref(event))
    if event.type == CURSOR_EVENT:
        cursor_changed(event.cursor.cursor_name)
        continue
    if event.type == PROPERTY_NOTIFY and event.property.atom == ACTIVE_WINDOW:
        active_changed()
        write_windows()
        continue
    if event.type != PROPERTY_NOTIFY or event.property.atom != CLIENT_LIST:
        continue
    current = clients()
    new = [w for w in current if w not in known]
    known = set(current)
    if new:
        # The app shows "Opening ..." from a tap in its launcher until a
        # window appears; this file's time says one has.
        try:
            with open(NEW_WINDOW_FILE, "w") as f:
                f.write(str(len(current)))
        except OSError:
            pass
    write_windows()
    if on_phone():
        for w in new:
            if is_app_window(w):
                maximize(w)
                pending += [(time.monotonic() + delay, w) for delay in AGAIN_AFTER]
