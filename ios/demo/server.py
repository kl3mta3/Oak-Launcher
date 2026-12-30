import json
import os
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

HERE = os.path.dirname(os.path.abspath(__file__))
FIX = os.path.join(HERE, "fixtures")
PANEL = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "panel.html")


def load(name):
    with open(os.path.join(FIX, name), encoding="utf-8") as handle:
        return json.load(handle)


STATE = {"config": load("config.json"), "editing": False}
RESULTS = {
    "/library/apply": "Set as the wallpaper",
    "/pack/apply": "Card art updated on the TV",
    "/card/reset": "Card art reset",
    "/edit/start": "The TV is showing your edits",
    "/edit/stop": "Edit mode closed on the TV",
}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def send(self, body, kind="application/json", status=200):
        if not isinstance(body, bytes):
            body = json.dumps(body).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def file(self, path, kind):
        if not os.path.isfile(path):
            self.send({"ok": False, "error": "Not found"}, status=404)
            return
        with open(path, "rb") as handle:
            self.send(handle.read(), kind)

    def do_GET(self):
        url = urlparse(self.path)
        query = {key: values[0] for key, values in parse_qs(url.query).items()}
        path = url.path
        if path == "/":
            self.file(PANEL, "text/html; charset=utf-8")
        elif path == "/icon.png":
            self.file(os.path.join(FIX, "icon.png"), "image/png")
        elif path == "/config":
            self.send({"ok": True, "config": STATE["config"]})
        elif path == "/edit/state":
            self.send({"ok": True, "editing": STATE["editing"]})
        elif path == "/pack/icons":
            self.send(load("icons.json"))
        elif path == "/library/thumb":
            self.file(os.path.join(FIX, "thumb", os.path.basename(query.get("name", "")) + ".jpg"), "image/jpeg")
        elif path == "/pack/icon":
            name = (query.get("pack", "") + "__" + query.get("name", "")).replace(":", "_").replace("/", "_")
            self.file(os.path.join(FIX, "icon", name + ".png"), "image/png")
        elif path in ("/info", "/apps", "/library", "/plugins", "/packs", "/addons"):
            self.send(load(path[1:] + ".json"))
        else:
            self.send({"ok": False, "error": "Not found"}, status=404)

    def do_POST(self):
        url = urlparse(self.path)
        path = url.path
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        if path == "/config":
            try:
                STATE["config"] = json.loads(body.decode("utf-8"))
                self.send({"ok": True, "result": "Saved"})
            except ValueError:
                self.send({"ok": False, "error": "That did not look like settings"})
        elif path == "/edit/select":
            self.send({"ok": True, "editing": STATE["editing"]})
        elif path in RESULTS:
            if path == "/edit/start":
                STATE["editing"] = True
            if path == "/edit/stop":
                STATE["editing"] = False
            self.send({"ok": True, "result": RESULTS[path]})
        else:
            self.send({"ok": True, "result": "Done"})

    def log_message(self, pattern, *args):
        sys.stderr.write("%s %s\n" % (self.command, self.path))


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
