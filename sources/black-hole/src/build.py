#!/usr/bin/env python3
"""Inline fonts, shared CSS and images so each page is one file that plays offline."""
import base64, pathlib, re
src = pathlib.Path(__file__).parent
out = src.parent
b64 = lambda p: base64.b64encode(p.read_bytes()).decode()
face = lambda fam, w, f: (f"@font-face{{font-family:'{fam}';font-weight:{w};font-display:swap;"
                          f"src:url(data:font/woff2;base64,{b64(src/'fonts'/f)}) format('woff2')}}")
fonts = "\n".join([face("Pixelify Sans", 600, "pixelify-600.woff2"),
                   face("Atkinson Hyperlegible", 400, "atkinson-400.woff2"),
                   face("Atkinson Hyperlegible", 700, "atkinson-700.woff2")])
for name in ("concept", "mockups"):
    page = src / f"{name}.src.html"
    if not page.exists():
        continue
    html = page.read_text()
    html = html.replace("/*FONTS*/", fonts).replace("/*UI*/", (src/"ui.css").read_text())
    html = html.replace("/*ICONS*/", (src/"icons.js").read_text())
    html = re.sub(r"\{\{img:([\w-]+\.jpg)\}\}", lambda m: "data:image/jpeg;base64," + b64(src/"shots"/m[1]), html)
    (out / f"{name}.html").write_text(html)
    print(name, len(html) // 1024, "KB")
