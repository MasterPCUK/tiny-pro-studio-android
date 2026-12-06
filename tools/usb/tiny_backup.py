#!/usr/bin/env python3
"""Back up / restore every slot of a Chameleon Tiny (Pro) over USB CDC.

  tiny_backup.py backup  DIR   [--port /dev/ttyACM0]
  tiny_backup.py restore DIR   [--port /dev/ttyACM0]
  tiny_backup.py cmd "VERSION?" ...

backup writes DIR/meta.json (firmware version, active slot, global settings and
per-slot CONFIG/UID/ATQA/SAK/...) plus DIR/slotN.bin (card memory via XMODEM).
restore sets CONFIG/UID/... per slot, uploads slotN.bin and restores globals.
Card dumps can hold keys: keep DIR out of git.
"""
import argparse, json, os, sys, time
import serial

SOH, EOT, ACK, NAK, CAN = 0x01, 0x04, 0x06, 0x15, 0x18
GLOBALS = ["RBUTTON", "RBUTTON_LONG", "LBUTTON", "LBUTTON_LONG", "LEDGREEN", "LEDRED",
           "LOGMODE", "LEDMODE", "THRESHOLD", "UIDMODE"]
SLOT_KEYS = ["CONFIG", "UID", "ATQA", "SAK", "READONLY", "MEMSIZE", "UIDSIZE", "SAKMODE", "TIMEOUT"]
SLOTS = range(1, 9)


class Tiny:
    def __init__(self, port):
        self.s = serial.Serial(port, 115200, timeout=0.2)
        time.sleep(0.2)
        self.s.write(bytes([CAN] * 3) + b"\r\n")  # abort a stuck XMODEM / partial line
        time.sleep(0.3)
        self.s.reset_input_buffer()

    def _line(self, timeout=3.0):
        end, buf = time.time() + timeout, b""
        while time.time() < end:
            c = self.s.read(1)
            if not c:
                continue
            buf += c
            if buf.endswith(b"\r\n"):
                return buf[:-2].decode(errors="replace")
        raise TimeoutError(f"no reply (got {buf!r})")

    def cmd(self, c, timeout=3.0):
        """Returns (code, text-or-None)."""
        self.s.reset_input_buffer()
        self.s.write(c.encode() + b"\r\n")
        status = self._line(timeout)
        code = int(status.split(":")[0])
        text = self._line(timeout) if code == 101 else None
        return code, text, status

    def get(self, name):
        code, text, status = self.cmd(name + "?")
        if code == 101:
            return text
        if code == 120:
            return "TRUE"
        if code == 121:
            return "FALSE"
        if code == 100:
            return ""
        return None  # unknown command on this firmware

    def set(self, name, value):
        code, _, status = self.cmd(f"{name}={value}")
        if code != 100:
            raise RuntimeError(f"{name}={value}: {status}")

    def download(self):
        code, _, status = self.cmd("DOWNLOAD")
        if code != 110:
            raise RuntimeError(f"DOWNLOAD: {status}")
        data, expect = bytearray(), 1
        self.s.write(bytes([NAK]))
        while True:
            h = self.s.read(1)
            if not h:
                self.s.write(bytes([NAK]))
                continue
            if h[0] == EOT:
                self.s.write(bytes([ACK]))
                return bytes(data)
            if h[0] != SOH:
                continue
            pkt = h + self._readn(131)
            n, inv, body, chk = pkt[1], pkt[2], pkt[3:131], pkt[131]
            if n ^ inv != 0xFF or sum(body) & 0xFF != chk:
                self.s.write(bytes([NAK]))
                continue
            if n == expect & 0xFF:
                data += body
                expect += 1
            self.s.write(bytes([ACK]))

    def upload(self, data):
        code, _, status = self.cmd("UPLOAD")
        if code != 110:
            raise RuntimeError(f"UPLOAD: {status}")
        end = time.time() + 10
        while time.time() < end:  # receiver starts with NAK
            c = self.s.read(1)
            if c and c[0] == NAK:
                break
        else:
            raise TimeoutError("no NAK from device")
        data = data + b"\x00" * (-len(data) % 128)
        for i in range(0, len(data), 128):
            n, body = (i // 128 + 1) & 0xFF, data[i:i + 128]
            pkt = bytes([SOH, n, 0xFF - n]) + body + bytes([sum(body) & 0xFF])
            for _ in range(10):
                self.s.write(pkt)
                r = self._readn(1, 3.0)
                if r and r[0] == ACK:
                    break
                if r and r[0] == CAN:
                    raise RuntimeError("device cancelled upload")
            else:
                raise RuntimeError(f"block {n} not acknowledged")
        self.s.write(bytes([EOT]))
        self._readn(1, 3.0)

    def _readn(self, n, timeout=3.0):
        end, buf = time.time() + timeout, b""
        while len(buf) < n and time.time() < end:
            buf += self.s.read(n - len(buf))
        return buf


def backup(t, d):
    os.makedirs(d, exist_ok=True)
    meta = {"version": t.get("VERSION"), "active": t.get("SETTING"), "global": {}, "slots": {}}
    for g in GLOBALS:
        v = t.get(g)
        if v is not None:
            meta["global"][g] = v
    for i in SLOTS:
        t.set("SETTING", i)
        s = {k: v for k in SLOT_KEYS if (v := t.get(k)) is not None}
        if s.get("CONFIG") not in (None, "NONE") and int(s.get("MEMSIZE") or 0) > 0:
            data = t.download()[: int(s["MEMSIZE"])]
            fn = f"slot{i}.bin"
            open(os.path.join(d, fn), "wb").write(data)
            s.update(file=fn, bytes=len(data))
        meta["slots"][str(i)] = s
        print(f"slot {i}: {s.get('CONFIG')} UID {s.get('UID')} {s.get('bytes', 0)} B")
    t.set("SETTING", meta["active"])
    json.dump(meta, open(os.path.join(d, "meta.json"), "w"), indent=2)
    print("saved", d)


def restore(t, d):
    meta = json.load(open(os.path.join(d, "meta.json")))
    for i, s in meta["slots"].items():
        t.set("SETTING", i)
        t.set("CONFIG", s.get("CONFIG", "NONE"))
        if s.get("file"):
            t.upload(open(os.path.join(d, s["file"]), "rb").read())
        # SAKMODE is only accepted on MIFARE Classic configs; other slots warn harmlessly.
        for k in ("UID", "ATQA", "SAK", "SAKMODE", "READONLY"):
            if k in s and s[k] != "":
                try:
                    t.set(k, s[k])
                except RuntimeError as e:
                    print("  warn:", e)
        if s.get("TIMEOUT", "").endswith(" ms"):  # TIMEOUT? says "1000 ms", TIMEOUT= takes 100 ms units
            try:
                t.set("TIMEOUT", int(s["TIMEOUT"].split()[0]) // 100)
            except (RuntimeError, ValueError) as e:
                print("  warn:", e)
        print(f"slot {i}: {s.get('CONFIG')} UID {t.get('UID')}")
    for k, v in meta["global"].items():
        try:
            t.set(k, v)
        except RuntimeError as e:
            print("  warn:", e)
    t.set("SETTING", meta["active"])
    print("restored from", d)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("action", choices=["backup", "restore", "cmd"])
    ap.add_argument("args", nargs="+")
    ap.add_argument("--port", default="/dev/ttyACM0")
    a = ap.parse_args()
    t = Tiny(a.port)
    if a.action == "backup":
        backup(t, a.args[0])
    elif a.action == "restore":
        restore(t, a.args[0])
    else:
        for c in a.args:
            code, text, status = t.cmd(c)
            print(c, "->", status, text or "")
