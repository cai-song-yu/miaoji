"""Local, single-page preview. Never serve the workspace as a directory."""
import argparse
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit
if __package__:
    from .card_assets import ASSETS
else:
    from card_assets import ASSETS
import webbrowser

SOURCE = Path(__file__).resolve().parents[1] / "web/index.html"
HOST, PORT = "127.0.0.1", 8530
URL = f"http://{HOST}:{PORT}/index.html"


class Preview(BaseHTTPRequestHandler):
    def do_GET(self):
        route = urlsplit(self.path).path
        if route in ASSETS:
            source, mime = ASSETS[route]
        elif route in ("/", "/index.html"):
            source, mime = SOURCE, "text/html; charset=utf-8"
        else:
            return self.send_error(404)
        data = source.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Miaoji-Preview", "web/index.html")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    do_HEAD = do_GET


def running():
    conn = HTTPConnection(HOST, PORT, timeout=2)
    try:
        conn.request("GET", "/index.html")
        res = conn.getresponse()
        return (res.status == 200 and res.getheader("X-Miaoji-Preview") == "web/index.html"
                and res.read(SOURCE.stat().st_size + 1) == SOURCE.read_bytes())
    except OSError:
        return False
    finally:
        conn.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--open", action="store_true")
    args = parser.parse_args()
    if not SOURCE.exists():
        raise SystemExit(f"未找到 {SOURCE}")
    try:
        server = ThreadingHTTPServer((HOST, PORT), Preview)
    except OSError as err:
        if not running():
            raise SystemExit(f"无法启动预览，请检查端口 {PORT}。{err}")
        print(f"喵计预览已在运行 {URL}")
        if args.open:
            webbrowser.open(URL)
        return
    with server:
        print(f"喵计预览 {URL}\n按 Ctrl+C 停止。", flush=True)
        if args.open:
            webbrowser.open(URL)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
