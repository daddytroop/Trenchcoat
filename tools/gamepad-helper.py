#!/usr/bin/env python3
"""
Virtual gamepad helper for Trenchcoat.

The Android app renders an on-screen controller and streams its state into
this process. We translate that stream into Linux input events on a virtual
uinput joystick, so games running inside the container (RetroArch, PPSSPP,
Dolphin, Steam titles, ...) see a normal gamepad.

Wire format (one line per update):

    <lx> <ly> <rx> <ry> <lt> <rt> <BUTTON,BUTTON,...>

Axes are floats in [-1, 1]; triggers are floats in [0, 1].

If /dev/uinput is not available (most unrooted Android devices do not expose
it), the helper stays idle and reports the reason instead of failing, so the
Android side can fall back to on-screen controls.
"""

import errno
import os
import struct
import sys
import time

UINPUT_PATH = "/dev/uinput"
FIFO_PATH = "/tmp/linx-gamepad.fifo"

# --- uinput ioctl numbers (generic, stable across kernels) ---
UI_DEV_CREATE = 0x5501
UI_DEV_DESTROY = 0x5502
UI_SET_EVBIT = 0x40045564
UI_SET_KEYBIT = 0x40045565
UI_SET_ABSBIT = 0x40045566
UI_DEV_SETUP = 0x405c5503
UI_ABS_SETUP = 0x401c5503

EV_SYN, EV_KEY, EV_ABS = 0x00, 0x01, 0x03

BTN_A, BTN_B, BTN_X, BTN_Y = 0x130, 0x131, 0x133, 0x132
BTN_TL, BTN_TR = 0x134, 0x135
BTN_SELECT, BTN_START = 0x136, 0x137
BTN_DPAD_UP, BTN_DPAD_DOWN = 0x220, 0x221
BTN_DPAD_LEFT, BTN_DPAD_RIGHT = 0x222, 0x223

ABS_X, ABS_Y, ABS_RX, ABS_RY = 0x00, 0x01, 0x03, 0x04
ABS_Z, ABS_RZ = 0x02, 0x05

BUTTON_MAP = {
    "A": BTN_A, "B": BTN_B, "X": BTN_X, "Y": BTN_Y,
    "L1": BTN_TL, "R1": BTN_TR,
    "SELECT": BTN_SELECT, "START": BTN_START,
    "DPAD_UP": BTN_DPAD_UP, "DPAD_DOWN": BTN_DPAD_DOWN,
    "DPAD_LEFT": BTN_DPAD_LEFT, "DPAD_RIGHT": BTN_DPAD_RIGHT,
}

# struct input_event: { struct timeval time; __u16 type; __u16 code; __s32 value; }
_EV_FMT = "llHHi"
EV_SIZE = struct.calcsize(_EV_FMT)


def ev(type_, code, value):
    now = time.time()
    sec = int(now)
    usec = int((now - sec) * 1_000_000)
    return struct.pack(_EV_FMT, sec, usec, type_, code, value)


class VirtualPad:
    def __init__(self):
        self.fd = os.open(UINPUT_PATH, os.O_WRONLY | os.O_NONBLOCK)
        fcntl_ioctl(self.fd, UI_SET_EVBIT, EV_SYN)
        fcntl_ioctl(self.fd, UI_SET_EVBIT, EV_KEY)
        fcntl_ioctl(self.fd, UI_SET_EVBIT, EV_ABS)
        for code in BUTTON_MAP.values():
            fcntl_ioctl(self.fd, UI_SET_KEYBIT, code)

        # Configure each axis range via UI_ABS_SETUP:
        # struct uinput_abs_setup {
        #     __u16 code; (__u16 pad);
        #     struct input_absinfo { __s32 value, minimum, maximum, fuzz, flat, resolution; } absinfo;
        # } -> 28 bytes (0x1c)
        axes = [
            (ABS_X, -32767, 32767),
            (ABS_Y, -32767, 32767),
            (ABS_RX, -32767, 32767),
            (ABS_RY, -32767, 32767),
            (ABS_Z, 0, 32767),
            (ABS_RZ, 0, 32767),
        ]
        for code, lo, hi in axes:
            fcntl_ioctl(self.fd, UI_SET_ABSBIT, code)
            abs_setup = bytearray(struct.pack("HHiiiiii", code, 0, 0, lo, hi, 16, 128, 0))
            fcntl_ioctl(self.fd, UI_ABS_SETUP, abs_setup)

        # struct uinput_setup {
        #     struct input_id { __u16 bustype, vendor, product, version; } id;
        #     char name[80];
        #     __u32 ff_effects_max;
        # } -> 92 bytes (0x5c)
        name = b"Trenchcoat Virtual Gamepad\x00"
        payload = bytearray(
            struct.pack("HHHH", 0x03, 0x0210, 0x0001, 0x0001)
            + name.ljust(80, b"\x00")[:80]
            + struct.pack("I", 0)
        )
        fcntl_ioctl(self.fd, UI_DEV_SETUP, payload)
        fcntl_ioctl(self.fd, UI_DEV_CREATE)
        # Let the host settle before we start emitting events.
        time.sleep(0.3)

    def write(self, data):
        os.write(self.fd, data)

    def axis(self, code, value):
        self.write(ev(EV_ABS, code, int(max(-1.0, min(1.0, value)) * 32767)))

    def trigger(self, code, value):
        self.write(ev(EV_ABS, code, int(max(0.0, min(1.0, value)) * 32767)))

    def button(self, code, pressed):
        self.write(ev(EV_KEY, code, 1 if pressed else 0))

    def sync(self):
        self.write(ev(EV_SYN, 0, 0))

    def close(self):
        try:
            fcntl_ioctl(self.fd, UI_DEV_DESTROY)
        except OSError:
            pass
        os.close(self.fd)


def fcntl_ioctl(fd, request, arg=0):
    """Issue an ioctl on the uinput device.

    `arg` is the value the ioctl takes: an integer for the simple ones and
    a mutable buffer for the ones that write back into it.
    """
    import fcntl
    if isinstance(arg, int):
        return fcntl.ioctl(fd, request, arg)
    return fcntl.ioctl(fd, request, arg)


def main():
    if not os.path.exists(UINPUT_PATH):
        print("gamepad-helper: %s not available; on-screen controls only" % UINPUT_PATH)
        return 1
    try:
        pad = VirtualPad()
    except OSError as e:
        print("gamepad-helper: cannot open %s (%s)" % (UINPUT_PATH, e))
        return 1
    except Exception as e:
        print("gamepad-helper: cannot create the virtual pad (%s: %s)"
              % (type(e).__name__, e))
        return 1

    # Read the command fifo inside app-private /tmp; the app writes one line per update.
    try:
        os.unlink(FIFO_PATH)
    except OSError:
        pass
    try:
        os.mkfifo(FIFO_PATH, 0o600)
    except OSError as e:
        if e.errno != errno.EEXIST:
            print("gamepad-helper: cannot create fifo: %s" % e)
            pad.close()
            return 1

    print("gamepad-helper: ready")
    sys.stdout.flush()

    pressed = set()
    try:
        # Open O_RDWR so writer disconnects do not send EOF and terminate the helper.
        fifo_fd = os.open(FIFO_PATH, os.O_RDWR)
        with os.fdopen(fifo_fd, "r") as fifo:
            for line in fifo:
                line = line.strip()
                if not line:
                    continue
                parts = line.split()
                if len(parts) < 6:
                    continue
                try:
                    lx, ly, rx, ry, lt, rt = (float(p) for p in parts[:6])
                except ValueError:
                    continue
                buttons = set(parts[6].split(",")) if len(parts) > 6 and parts[6] else set()

                pad.axis(ABS_X, lx)
                pad.axis(ABS_Y, ly)
                pad.axis(ABS_RX, rx)
                pad.axis(ABS_RY, ry)
                pad.trigger(ABS_Z, lt)
                pad.trigger(ABS_RZ, rt)

                for name, code in BUTTON_MAP.items():
                    now = name in buttons
                    was = name in pressed
                    if now != was:
                        pad.button(code, now)
                pressed = buttons
                pad.sync()
    except (OSError, KeyboardInterrupt):
        pass
    finally:
        pad.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
