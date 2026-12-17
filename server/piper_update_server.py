"""
Piper update server  -  runs on the desktop, the tablet app checks it for new versions.

Serves (only to the addresses in ALLOWED, because the settings file holds your API keys):
  /manifest   what's available (newest APK version, page and settings file fingerprints)
  /apk        newest  Tablet App\\mabu-companion-vX.YY.apk
  /html       Tablet App\\mabu_face.html   (the face page: updates without reinstalling)
  /settings   Settings\\mabu_settings.txt
  /log        (POST from the tablet) Piper's event log, saved to Logs\\piper-YYYY-MM-DD.log
  /backup     (POST from the tablet = Settings > Back up; saved in Piper Backups\\, newest 20 kept.  GET = newest, for Restore)
  /settings   (POST from the tablet = changes made on Piper's settings page are written back into this file;
               the previous version is kept in Settings\\Backups)

Start it:  double-click "Piper Update Server.bat" in D:\\Mabu 2 Robot  (or: python piper_update_server.py)
The first time, Windows asks about the firewall: allow it on Private networks.
Leave the window open while Piper checks for updates; close it whenever you like.
"""
import hashlib, http.server, json, os, re, shutil, socketserver, sys, time

PORT = 8765
ROOT = os.path.dirname(os.path.abspath(__file__))           # D:\Mabu 2 Robot
APP_DIR = os.path.join(ROOT, "Tablet App")
HTML = os.path.join(APP_DIR, "mabu_face.html")
SETTINGS = os.path.join(ROOT, "Settings", "mabu_settings.txt")
ALLOWED = {"192.168.1.50", "127.0.0.1"}                     # YOUR TABLET's IP (give it a DHCP reservation) + this PC
BACKUPS = os.path.join(ROOT, "Settings", "Backups")
PIPER_BACKUPS = os.path.join(ROOT, "Piper Backups")                # Settings > Back up: her memory, diary, reminders, stations, usage counters
LOGS = os.path.join(ROOT, "Logs")                            # Piper's event log, one file per day (timings and events only)
KEEP_BACKUPS = 10
LINE = re.compile(r'^(\s*)"([a-z0-9_]+)"(\s*:\s*)(.*?)(,?)(\s*)$')


def write_settings(changes):
    """Put the tablet's values into mabu_settings.txt, keeping every comment and the layout."""
    with open(SETTINGS, "r", encoding="utf-8-sig", newline="") as fh:
        text = fh.read()
    nl = "\r\n" if "\r\n" in text else "\n"
    lines = text.split(nl)
    done, changed = set(), 0
    for n, line in enumerate(lines):
        m = LINE.match(line)
        if not m or m.group(2) not in changes:
            continue
        key = m.group(2)
        new = json.dumps(str(changes[key]), ensure_ascii=False)
        done.add(key)
        if m.group(4).strip() != new:
            lines[n] = m.group(1) + '"' + key + '"' + m.group(3) + new + m.group(5) + m.group(6)
            changed += 1
    extra = [k for k in changes if k not in done and re.match(r"^[a-z0-9_]+$", k)]
    if extra:                                                  # options the file doesn't have yet: add them at the end
        close = max(i for i, l in enumerate(lines) if l.strip() == "}")
        last = max((i for i in range(close) if LINE.match(lines[i])), default=None)
        if last is not None and not lines[last].rstrip().endswith(","):
            lines[last] = lines[last].rstrip() + ","
        add = ["", "# ---------------- Added from Piper's settings page ----------------------------"]
        add += ['  "%s": %s,' % (k, json.dumps(str(changes[k]), ensure_ascii=False)) for k in extra]
        lines[close:close] = add
        changed += len(extra)
    if not changed:
        return 0
    os.makedirs(BACKUPS, exist_ok=True)                       # keep the previous file, newest 10
    shutil.copy2(SETTINGS, os.path.join(BACKUPS, time.strftime("mabu_settings-%Y%m%d-%H%M%S.txt")))
    old = sorted(f for f in os.listdir(BACKUPS) if f.startswith("mabu_settings-"))
    for f in old[:-KEEP_BACKUPS]:
        os.remove(os.path.join(BACKUPS, f))
    tmp = SETTINGS + ".tmp"
    with open(tmp, "w", encoding="utf-8", newline="") as fh:
        fh.write(nl.join(lines))
    os.replace(tmp, SETTINGS)
    return changed


def newest_apk():
    best, bestv = None, ()
    for f in os.listdir(APP_DIR):
        m = re.match(r"mabu-companion-v(\d+)\.(\d+)\.apk$", f, re.I)
        if m:
            v = (int(m.group(1)), int(m.group(2)))
            if v > bestv:
                best, bestv = f, v
    return best, ("%d.%02d" % bestv if bestv else "")


def fingerprint(path):
    if not os.path.exists(path):
        return ""
    with open(path, "rb") as fh:
        return hashlib.sha1(fh.read()).hexdigest()[:16]


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        if self.path.startswith("/log"):
            return                                              # Piper's log uploads would flood the window
        print(time.strftime("%H:%M:%S"), self.client_address[0], fmt % args)

    def send(self, code, body, ctype="application/octet-stream"):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")   # the page on the tablet posts settings back
        self.end_headers()
        self.wfile.write(body)

    def send_file(self, path, ctype):
        if not path or not os.path.exists(path):
            return self.send(404, b"not found", "text/plain")
        with open(path, "rb") as fh:
            self.send(200, fh.read(), ctype)

    def do_GET(self):
        if self.client_address[0] not in ALLOWED:
            return self.send(403, b"not allowed", "text/plain")
        p = self.path.split("?")[0]
        apk, ver = newest_apk()
        if p == "/manifest":
            m = {"apk": ver, "apkFile": apk or "", "html": fingerprint(HTML), "settings": fingerprint(SETTINGS)}
            return self.send(200, json.dumps(m).encode(), "application/json")
        if p == "/apk":
            return self.send_file(os.path.join(APP_DIR, apk) if apk else None, "application/vnd.android.package-archive")
        if p == "/html":
            return self.send_file(HTML, "text/html; charset=utf-8")
        if p == "/settings":
            return self.send_file(SETTINGS, "text/plain; charset=utf-8")
        if p == "/backup":                                       # the newest backup, for Settings > Restore
            files = sorted(f for f in os.listdir(PIPER_BACKUPS) if f.endswith(".json")) if os.path.isdir(PIPER_BACKUPS) else []
            return self.send_file(os.path.join(PIPER_BACKUPS, files[-1]) if files else None, "application/json")
        self.send(200, b"Piper update server is running.", "text/plain")


    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_POST(self):
        if self.client_address[0] not in ALLOWED:
            return self.send(403, b"not allowed", "text/plain")
        if self.path.split("?")[0] == "/log":
            try:
                size = int(self.headers.get("Content-Length") or 0)
                if size <= 0 or size > 500000:
                    raise ValueError("bad size")
                lines = json.loads(self.rfile.read(size).decode("utf-8")).get("lines") or []
                os.makedirs(LOGS, exist_ok=True)
                for line in lines:                              # each line starts with its own date: file it under that day
                    line = str(line).replace("\r", " ").replace("\n", " ")[:400]
                    day = line[:10] if re.match(r"\d{4}-\d{2}-\d{2}", line) else time.strftime("%Y-%m-%d")
                    with open(os.path.join(LOGS, "piper-%s.log" % day), "a", encoding="utf-8") as fh:
                        fh.write(line + "\n")
                return self.send(200, json.dumps({"ok": True, "lines": len(lines)}).encode(), "application/json")
            except Exception as e:
                return self.send(400, json.dumps({"ok": False, "error": str(e)}).encode(), "application/json")
        if self.path.split("?")[0] == "/backup":
            try:
                size = int(self.headers.get("Content-Length") or 0)
                if size <= 0 or size > 8000000:
                    raise ValueError("bad size")
                data = json.loads(self.rfile.read(size).decode("utf-8"))
                if not isinstance(data, dict) or not isinstance(data.get("items"), dict):
                    raise ValueError("not a Piper backup")
                os.makedirs(PIPER_BACKUPS, exist_ok=True)
                name = "piper-backup-%s.json" % time.strftime("%Y%m%d-%H%M%S")
                with open(os.path.join(PIPER_BACKUPS, name), "w", encoding="utf-8") as fh:
                    json.dump(data, fh, ensure_ascii=False, indent=1)
                old = sorted(f for f in os.listdir(PIPER_BACKUPS) if f.endswith(".json"))
                for f in old[:-20]:                             # keep the newest 20
                    os.remove(os.path.join(PIPER_BACKUPS, f))
                print(time.strftime("%H:%M:%S"), "backup from Piper saved: %s" % name)
                return self.send(200, json.dumps({"ok": True, "file": name}).encode(), "application/json")
            except Exception as e:
                return self.send(400, json.dumps({"ok": False, "error": str(e)}).encode(), "application/json")
        if self.path.split("?")[0] != "/settings":
            return self.send(404, b"not found", "text/plain")
        try:
            size = int(self.headers.get("Content-Length") or 0)
            if size <= 0 or size > 300000:
                raise ValueError("bad size")
            changes = json.loads(self.rfile.read(size).decode("utf-8"))
            if not isinstance(changes, dict):
                raise ValueError("not an object")
            n = write_settings(changes)
            print(time.strftime("%H:%M:%S"), "settings from Piper: %d value(s) changed" % n)
            body = json.dumps({"ok": True, "changed": n, "settings": fingerprint(SETTINGS)}).encode()
            self.send(200, body, "application/json")
        except Exception as e:
            self.send(400, json.dumps({"ok": False, "error": str(e)}).encode(), "application/json")


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


if __name__ == "__main__":
    apk, ver = newest_apk()
    print("Piper update server on port %d" % PORT)
    print("  newest app : %s" % (apk or "none found in Tablet App"))
    print("  face page  : %s" % ("found" if os.path.exists(HTML) else "missing"))
    print("  settings   : %s" % ("found" if os.path.exists(SETTINGS) else "missing"))
    print("  answering  : %s" % ", ".join(sorted(ALLOWED)))
    print("Leave this window open while Piper updates. Ctrl+C to stop.\n")
    try:
        Server(("0.0.0.0", PORT), Handler).serve_forever()
    except KeyboardInterrupt:
        sys.exit(0)
