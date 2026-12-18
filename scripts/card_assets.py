# Only these shared assets are exposed by the local preview servers.
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ART = "miaoji/app/src/main/res/drawable-nodpi"
ASSETS = {
    "/shortcut.js": (ROOT / "web/shortcut.js", "text/javascript; charset=utf-8"),
    "/month.css": (ROOT / "web/month.css", "text/css; charset=utf-8"),
    "/month.js": (ROOT / "web/month.js", "text/javascript; charset=utf-8"),
}
for name in ("ice", "rose", "butter", "orbit", "hill"):
    path = f"{ART}/month_{name}.png"
    ASSETS["/" + path] = (ROOT / path, "image/png")
