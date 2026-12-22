#!/usr/bin/env python3
"""The virtual Phone Guard phone in a web browser: shows the emulator's screen and sends it key presses.

Run it with rig/webphone.sh. Standard library only. Every request needs the token (kept in ~/.config/pg-webphone/token);
it only ever talks to the emulator, never to a real phone. See docs/emulator.md.
"""
import hashlib
import json
import os
import re
import secrets
import shlex
import subprocess
import threading
from http.cookies import SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

HERE = Path(__file__).resolve().parent
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
ADB = [str(SDK / "platform-tools/adb"), "-s", os.environ.get("WEBPHONE_SERIAL", "emulator-5554")]
PORT = int(os.environ.get("WEBPHONE_PORT", "8600"))
PKG = "io.github.durkimat.phoneguard"

# Names the page may send, to Android key codes. Nothing else is accepted.
KEYS = {
    "softleft": 82, "softright": 4, "ok": 23, "up": 19, "down": 20, "left": 21, "right": 22,
    "call": 5, "end": 6, "star": 17, "hash": 18, "f2": 132, "volup": 24, "voldown": 25, "power": 26,
    "del": 67, **{str(d): 7 + d for d in range(10)},
}
starting = threading.Lock()


def token():
    path = Path.home() / ".config/pg-webphone/token"
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as f:
            f.write(secrets.token_urlsafe(18))
    return path.read_text().strip()


TOKEN = token()


def adb(*args, timeout=15):
    r = subprocess.run(ADB + list(args), capture_output=True, timeout=timeout)
    if r.returncode != 0:
        raise RuntimeError((r.stderr or r.stdout).decode(errors="replace").strip()[:200] or "adb failed")
    return r.stdout


def console(*args):
    """An emulator console command; it reports failure as a line starting KO, with exit code 0."""
    out = adb("emu", *args).decode(errors="replace")
    if "KO:" in out:
        raise RuntimeError(out.split("KO:", 1)[1].strip()[:200])


def number(value):
    if not re.fullmatch(r"\+?[0-9]{2,15}", value or ""):
        raise ValueError("Use digits only, with an optional + at the start.")
    return value


def line(value):
    value = "".join(c for c in (value or "") if " " <= c <= "~")[:300]
    if not value:
        raise ValueError("Type some plain text first.")
    return value


def act(body):
    what = body.get("do")
    if what == "key":
        code = KEYS[body["key"]]
        adb("shell", "input", "keyevent", *(["--longpress"] if body.get("long") else []), str(code))
    elif what == "tap":
        x, y = int(body["x"]), int(body["y"])
        adb("shell", "input", "tap", str(max(0, min(x, 4000))), str(max(0, min(y, 4000))))
    elif what == "type":
        # the device runs this through its own shell, so quote it; "input text" reads %s as a space
        adb("shell", "input", "text", shlex.quote(line(body.get("text")).replace(" ", "%s")))
    elif what == "sms":
        console("sms", "send", number(body.get("number")), line(body.get("text")))
    elif what == "ring":
        console("gsm", "call", number(body.get("number")))
    elif what == "hangup":
        console("gsm", "cancel", number(body.get("number")))
    elif what == "open":
        adb("shell", "am", "start", "-n", PKG + "/.launcher.LauncherActivity")
    elif what == "restart":
        if not starting.acquire(blocking=False):
            raise RuntimeError("Already restarting.")
        threading.Thread(target=restart, daemon=True).start()
    else:
        raise ValueError("Unknown request.")


def restart():
    try:
        script = str(HERE.parent / "emulator.sh")
        subprocess.run([script, "stop"], capture_output=True, timeout=60)
        for _ in range(60):  # wait for the old one to go
            if subprocess.run(["pgrep", "-f", "qemu-system.*pg480"], capture_output=True).returncode:
                break
            threading.Event().wait(1)
        subprocess.run([script, "start"], capture_output=True, timeout=300)
    finally:
        starting.release()


class Handler(BaseHTTPRequestHandler):
    server_version = "webphone"

    def log_message(self, *args):  # the default log would write the token from the first address
        pass

    def reply(self, status, body=b"", kind="text/plain; charset=utf-8", extra=()):
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Frame-Options", "DENY")
        for k, v in extra:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def allowed(self):
        c = SimpleCookie(self.headers.get("Cookie", "")).get("webphone")
        return bool(c) and secrets.compare_digest(c.value.encode(), TOKEN.encode())

    def do_GET(self):
        url = urlparse(self.path)
        given = parse_qs(url.query).get("t", [""])[0]
        if url.path == "/" and given and secrets.compare_digest(given.encode(), TOKEN.encode()):
            cookie = f"webphone={TOKEN}; HttpOnly; SameSite=Strict; Max-Age=31536000; Path=/"
            return self.reply(303, extra=[("Set-Cookie", cookie), ("Location", "/")])
        if not self.allowed():
            return self.reply(403, b"Open the address that rig/webphone.sh printed (it ends in ?t=...).")
        if url.path == "/":
            return self.reply(200, (HERE / "page.html").read_bytes(), "text/html; charset=utf-8")
        if url.path == "/screen":
            try:
                png = adb("exec-out", "screencap", "-p", timeout=10)
                if not png.startswith(b"\x89PNG"):
                    raise RuntimeError("no picture")
            except Exception:
                return self.reply(503, b"restarting" if starting.locked() else b"off")
            tag = '"' + hashlib.sha1(png).hexdigest() + '"'
            if self.headers.get("If-None-Match") == tag:
                return self.reply(304, extra=[("ETag", tag)])
            return self.reply(200, png, "image/png", [("ETag", tag)])
        self.reply(404, b"not found")

    def do_POST(self):
        # the extra header cannot be sent by another site's page without this server agreeing to it
        if not self.allowed() or self.headers.get("X-Webphone") != "1" or self.path != "/do":
            return self.reply(403, b"refused")
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 4096:
                raise ValueError("Bad request.")
            act(json.loads(self.rfile.read(size)))
        except (ValueError, KeyError, TypeError) as e:
            return self.reply(400, str(e).encode())
        except Exception as e:
            return self.reply(502, str(e).encode())
        self.reply(200, b"ok")


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
