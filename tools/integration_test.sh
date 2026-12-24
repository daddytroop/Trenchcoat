#!/bin/bash
# ============================================================================
# End-to-end test of the container, on the build machine.
#
# This runs the EXACT command line that LinuxRuntime.buildGuestCommand()
# produces against a real Ubuntu 26.04 rootfs, with a real proot.
#
# It exists because the failures this app keeps hitting are invisible to the
# unit tests:
#
#   * options that the Termux build of proot rejects but that upstream
#     proot accepts (a bare "--" for instance);
#   * guest programs that depend on something proot changes - Ubuntu
#     26.04's Rust coreutils works out which utility to run from AT_EXECFN,
#     and proot sets AT_EXECFN to the path of its own loader.
#
# Usage: tools/integration_test.sh [arch] [rootfs-directory]
# ============================================================================
set -uo pipefail

ARCH="${1:-amd64}"
OUT="${LINX_OUT:-/opt/ubuntubuild/out}"
BUILD="${2:-${LINX_BUILD:-/opt/ubuntubuild/build-lite-$ARCH}}"
PROOT="${PROOT_HOST_PREFIX:-/opt/proot-host}/bin/proot"
LOADER="${PROOT_HOST_PREFIX:-/opt/proot-host}/bin/loader"
LOADER32="${PROOT_HOST_PREFIX:-/opt/proot-host}/bin/loader32"

FAILURES=0
pass() { echo "  ok    $*"; }
fail() { echo "  FAIL  $*"; FAILURES=$((FAILURES + 1)); }

TEMP_ROOT=""
DISPLAY_PID=""
XLOGO_PID=""
cleanup() {
  [ -n "$XLOGO_PID" ] && kill "$XLOGO_PID" 2>/dev/null || true
  [ -n "$DISPLAY_PID" ] && kill "$DISPLAY_PID" 2>/dev/null || true
  pkill -f 'Xvnc :98' 2>/dev/null || true
  pkill -f 'Xtigervnc :98' 2>/dev/null || true
  [ -n "$TEMP_ROOT" ] && rm -rf "$TEMP_ROOT" || true
}
trap cleanup EXIT

# --------------------------------------------------------------- the rootfs
ROOT="$BUILD"
if [ ! -d "$ROOT" ]; then
  TARBALL="$OUT/ubuntu-26.04-lite-$ARCH.tar.gz"
  [ -f "$TARBALL" ] || { echo "no rootfs: build it with tools/build_rootfs.sh $ARCH lite"; exit 1; }
  TEMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/trenchcoat-it-${ARCH}.XXXXXX")"
  ROOT="$TEMP_ROOT"
  echo "=== extracting $TARBALL ==="
  tar -xzf "$TARBALL" -C "$ROOT"
fi

# ----------------------------------------------------------------- the proot
if [ ! -x "$PROOT" ] || [ ! -x "$LOADER" ]; then
  echo "=== building proot for the host ==="
  bash "$(dirname "${BASH_SOURCE[0]}")/build_proot_host.sh" || exit 1
fi

# --------------------------------------------------- the app's helper scripts
# The rootfs is built with a few of them; the app installs the rest from the
# APK before it starts the desktop.
echo "=== installing the app's helper scripts ==="
bash "$(dirname "${BASH_SOURCE[0]}")/install_guest_scripts.sh" "$ROOT" || exit 1

export PROOT_LOADER="$LOADER"
export PROOT_LOADER_32="$( [ -x "$LOADER32" ] && echo "$LOADER32" || echo "$LOADER" )"
export PROOT_TMP_DIR="${TMPDIR:-/tmp}"

# The guest command line, mirroring LinuxRuntime.baseArgsFor().
GUEST_ARGS=(
  -r "$ROOT"
  -0
  --link2symlink
  --sysvipc
  -b /dev
  -b /proc
  -b /sys
  -b /data
  -b /sdcard
  -b /storage/emulated/0
  -w /root
)

# Run a command in the guest, exactly like the app does.
#
# proot writes warnings about bindings that do not exist on this machine
# (/data, /sdcard and /storage/emulated/0 only exist on a phone). Those
# are not failures, so they are filtered out; errors are kept.
guest() {
  "$PROOT" "${GUEST_ARGS[@]}" /bin/bash -lc "$1" 2>&1 | grep -v '^proot warning:'
}

echo "=== 1. the container starts ==="
out=$(guest 'echo LINUX_SMOKE_OK; uname -sr; head -1 /etc/os-release')
echo "$out" | sed 's/^/    /'
if echo "$out" | grep -q LINUX_SMOKE_OK; then pass "the container starts"; else fail "the container does not start"; fi
if echo "$out" | grep -q 'Ubuntu 26.04'; then pass "it is Ubuntu 26.04"; else fail "wrong release"; fi
if echo "$out" | grep -qi 'unknown program\|Permission denied'; then
  fail "proot reported an error: $(echo "$out" | grep -i 'unknown program\|Permission denied' | head -1)"
fi

echo "=== 2. the coreutils work ==="
out=$(guest 'ls /etc/hostname >/dev/null && cat /etc/hostname >/dev/null && echo TOOLS_OK')
if echo "$out" | grep -q TOOLS_OK; then pass "ls, cat and friends work"; else fail "coreutils broken: $out"; fi

echo "=== 3. no program reports an unknown name ==="
out=$(guest 'for c in ls cat env id uname head sed grep tar find ps df; do $c --version >/dev/null 2>&1 || echo "BROKEN:$c"; done')
if [ -z "$out" ]; then pass "every core tool runs"; else fail "broken tools: $out"; fi

echo "=== 4. the toolchain the app needs is present ==="
out=$(guest 'for c in bash sh apt-get flatpak bwrap python3 git curl xdotool Xvnc; do command -v $c >/dev/null || echo "MISSING:$c"; done')
if [ -z "$out" ]; then pass "the toolchain is complete"; else fail "missing tools: $out"; fi

echo "=== 5. Flathub is configured ==="
out=$(guest 'bash /usr/local/lib/linx/firstboot.sh 2>&1 | tail -2')
if echo "$out" | grep -q FIRSTBOOT_OK; then pass "the firstboot script succeeds"; else fail "firstboot failed: $out"; fi
out=$(guest 'flatpak remotes 2>/dev/null')
if echo "$out" | grep -q flathub; then pass "the Flathub remote is registered"; else fail "no Flathub remote: $out"; fi

echo "=== 6. the container can resolve names ==="
out=$(guest 'cat /etc/resolv.conf')
if echo "$out" | grep -q nameserver; then pass "the resolver is configured"; else fail "no resolver: $out"; fi

echo "=== 7. the X display comes up and speaks RFB ==="
# proot kills every process it started when it exits, so the server has to
# live in a proot process that stays alive - which is what the app does.
"$PROOT" "${GUEST_ARGS[@]}" /bin/bash -c \
  'export LINX_DISPLAY=98 LINX_RFB_PORT=5921 LINX_GEOMETRY=1024x600 LINX_DEPTH=24;
   /usr/local/lib/linx/display-start.sh; exec sleep infinity' \
  </dev/null >/dev/null 2>&1 &
DISPLAY_PID=$!
rfb_ok=0
for _ in $(seq 1 25); do
  if python3 - <<'PY' 2>/dev/null
import socket, struct, sys
def recv_exact(sock, n):
    buf = b""
    while len(buf) < n:
        c = sock.recv(n - len(buf))
        if not c:
            sys.exit(1)
        buf += c
    return buf
s = socket.create_connection(("127.0.0.1", 5921), timeout=5)
greeting = recv_exact(s, 12)
if not greeting.startswith(b"RFB"):
    sys.exit(1)
s.sendall(b"RFB 003.008\n")
count = recv_exact(s, 1)[0]
types = recv_exact(s, count)
if 1 not in types:
    sys.exit(1)
s.sendall(b"\x01")
if struct.unpack(">I", recv_exact(s, 4))[0] != 0:
    sys.exit(1)
s.sendall(b"\x01")
w, h = struct.unpack(">HH", recv_exact(s, 4))
print("  RFB %dx%d" % (w, h))
sys.exit(0 if w > 0 and h > 0 else 1)
PY
  then
    rfb_ok=1
    break
  fi
  sleep 1
done
if [ "$rfb_ok" = "1" ]; then pass "the X server exports a framebuffer over RFB"; else fail "the X display did not come up"; fi

# The display-start script also starts the desktop, which takes longer on a
# busy machine: each check below waits for what it looks for.

# A window manager has to be running: without one the X server does not map
# the windows of the applications, so the display stays black.
for _ in $(seq 1 30); do
  out=$(guest 'DISPLAY=:98 xprop -root _NET_SUPPORTING_WM_CHECK 2>/dev/null')
  echo "$out" | grep -q 'window id' && break
  sleep 2
done
if echo "$out" | grep -q 'window id'; then
  pass "a window manager has taken over the display"
else
  fail "no window manager took over the display: $out"
fi

# XFCE's own programs: the window manager, the panel, the desktop with its
# icons, and the daemon that hands out the theme and the scale. (Openbox is
# only the fallback, so its presence would be a failure of xfwm4.)
for _ in $(seq 1 15); do
  out=$(guest 'for c in xfwm4 xfce4-panel xfdesktop xfsettingsd; do pgrep -x $c >/dev/null || echo -n "$c "; done')
  [ -z "$out" ] && break
  sleep 2
done
if [ -z "$out" ]; then pass "the desktop components are running"; else fail "the desktop did not start (missing: $out)"; fi

# The RFB handshake proves very little on its own: the server answers with a
# black framebuffer when the desktop is broken. Look at the pixels.
#
# The colours are bucketed, so a smooth gradient counts as a handful of
# buckets. A working desktop has the wallpaper gradient plus the panel
# (which is what a flat black frame is missing).
for _ in $(seq 1 10); do
  out=$(python3 "$(dirname "${BASH_SOURCE[0]}")/check_desktop.py" 5921 6 2>&1) && drawn=1 && break
  sleep 2
done
if [ "${drawn:-0}" = "1" ]; then
  echo "$out" | sed 's/^/    /'
  pass "the desktop is actually drawn"
else
  echo "$out" | sed 's/^/    /'
  fail "the desktop is not drawn"
fi

# An application that draws an image into a window must show up. xlogo is
# a plain X11 program that uploads its image into the X server's shared
# memory; that is the path every GTK application uses. Its background is
# white and the desktop has next to none, so a white area of a few percent
# proves that the application drew.
#
# It runs in a container process of its own: proot waits for everything it
# started, so a background job inside a guest command would keep the call
# from ever returning.
"$PROOT" "${GUEST_ARGS[@]}" /bin/bash -c \
  'DISPLAY=:98 xlogo -geometry 200x200+120+120 >/dev/null 2>&1 & sleep 30' \
  </dev/null >/dev/null 2>&1 &
XLOGO_PID=$!
sleep 6
if out=$(python3 "$(dirname "${BASH_SOURCE[0]}")/check_desktop.py" 5921 6 255,255,255 3 2>&1); then
  echo "$out" | sed 's/^/    /'
  pass "an application can draw into a window"
else
  echo "$out" | sed 's/^/    /'
  fail "an application cannot draw into a window"
fi

kill "$XLOGO_PID" "$DISPLAY_PID" 2>/dev/null || true
XLOGO_PID=""
DISPLAY_PID=""
sleep 1
pkill -f 'Xvnc :98' 2>/dev/null
pkill -f 'Xtigervnc :98' 2>/dev/null

echo "=== 8. the virtual gamepad helper is correct ==="
# The helper talks to /dev/uinput, which a build machine does not have, so
# the ioctl layer is replaced with a recorder and the setup is checked.
if out=$(python3 "$(dirname "${BASH_SOURCE[0]}")/test_gamepad_helper.py" 2>&1); then
  pass "the gamepad helper sets the device up correctly"
else
  fail "the gamepad helper is broken"
  echo "$out" | sed 's/^/    /'
fi

# What the desktop had to say, for when it did not come up.
if [ "$FAILURES" -gt 0 ]; then
  echo
  echo "=== the desktop's logs ==="
  for log in "$ROOT"/tmp/linx-*.log; do
    [ -s "$log" ] || continue
    echo "--- $(basename "$log")"
    tail -n 15 "$log" | sed 's/^/    /'
  done
fi

echo
if [ "$FAILURES" -eq 0 ]; then
  echo "INTEGRATION_TEST_PASSED"
  exit 0
fi
echo "INTEGRATION_TEST_FAILED ($FAILURES)"
exit 1
