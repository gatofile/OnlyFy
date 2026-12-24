#!/usr/bin/env python3
"""The animation after a tap on + has the chosen color, in the browser engine OnlyFy uses.

accent-animation.py /path/to/firefox (Chrome works too)
"""
import pathlib, struct, subprocess, sys, tempfile, zlib

ROOT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/appearance"
FILLS = ["30,215,96", "255,255,255", "18,18,18", "143,235,176"]
WANTED = [(169, 112, 255), (255, 255, 255), (18, 18, 18), (212, 184, 255)]
PAGE = """<!doctype html><html class="encore-dark-theme"><meta charset="utf-8"><style>%s</style>
<body style="margin:0;background:#000"><script>%s</script><script>
onlyfyTheme({black:false,accent:"#a970ff"});
const box = document.createElement("div"), host = document.createElement("div");
Object.assign(box.style,{position:"relative",pointerEvents:"none",width:"16px",height:"16px"});
const place = document.createElement("div"); place.style.cssText = "position:absolute;left:92px;top:92px";
box.append(host); place.append(box); document.body.append(place);
host.attachShadow({mode:"open"}).innerHTML = '<div style="display:flex;position:absolute;transform:scale(2.5)"><svg width="16" height="16" shape-rendering="crispEdges">%s</svg></div>';
</script>"""


def pixels(path):
    data = path.read_bytes()
    at, parts = 8, b""
    while at < len(data):
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        body = data[at + 8:at + 8 + size]
        if kind == b"IHDR":
            width, height, depth, color, _, _, interlace = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            parts += body
        at += size + 12
    assert depth == 8 and color in (2, 6) and not interlace, (depth, color, interlace)
    step = 4 if color == 6 else 3
    raw, rows, last = zlib.decompress(parts), [], bytearray(width * step)
    for y in range(height):
        start = y * (width * step + 1)
        method, line = raw[start], bytearray(raw[start + 1:start + 1 + width * step])
        for x in range(len(line)):
            left = line[x - step] if x >= step else 0
            corner = last[x - step] if x >= step else 0
            up = last[x]
            if method == 1: line[x] = line[x] + left & 255
            elif method == 2: line[x] = line[x] + up & 255
            elif method == 3: line[x] = line[x] + (left + up) // 2 & 255
            elif method == 4:
                guess = left + up - corner
                line[x] = line[x] + min((left, up, corner), key=lambda part: abs(guess - part)) & 255
        rows.append(line)
        last = line
    return lambda x, y: tuple(rows[y][x * step:x * step + 3])


with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as folder:
    folder = pathlib.Path(folder)
    rects = "".join(f'<rect x="{at * 4}" width="4" height="16" fill="rgb({fill})"/>' for at, fill in enumerate(FILLS))
    (folder / "page.html").write_text(PAGE % ((ROOT / "dark.css").read_text(encoding="utf-8"), (ROOT / "accent.js").read_text(encoding="utf-8"), rects), encoding="utf-8")
    shot, address = folder / "shot.png", (folder / "page.html").as_uri()
    (folder / "profile").mkdir()
    if "firefox" in sys.argv[1]:
        command = ["--headless", "--profile", str(folder / "profile"), "--window-size=200,200", "--screenshot", str(shot), address]
    else:
        command = ["--headless", f"--user-data-dir={folder / 'profile'}", "--window-size=200,200", f"--screenshot={shot}", address]
    subprocess.run([sys.argv[1], *command], check=True, timeout=60, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    pixel = pixels(shot)
    seen = [pixel(85 + at * 10, 100) for at in range(4)]
assert all(abs(a - b) <= 3 for one, two in zip(seen, WANTED) for a, b in zip(one, two)), f"FAIL: the + is drawn as {seen}, not {WANTED}"
print("PASS: the animation of the + has the chosen color.")
