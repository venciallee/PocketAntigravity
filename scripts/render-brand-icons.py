#!/usr/bin/env python3
"""Render 100% original Pocket AGY iOS AppIcon (Default, Dark, Tinted 1024x1024 opaque sRGB),
Apple Watch AppIcon, in-app preview badges, Android mipmaps, and Google Play 512x512 icon.

Copyright (c) 2026 PocketAntigravity Contributors. All rights reserved.
Contains 100% original geometric vector artwork aligned with "Make Things Simple and Safe" —
Deep Indigo-Obsidian (#090D18 -> #182542), Electric Cobalt-to-Ice-White continuous orbital arc
(#1E46D8 -> #9BC2FF -> #F8FCFF), and Titanium White (#FAFCFF) — zero third-party or
Google LLC trademarked graphic assets.
"""
import base64
import io
import json
import shutil
import socket
import subprocess
import time
import urllib.request
from pathlib import Path
from urllib.parse import urlparse

from PIL import Image
from wsproto import ConnectionType, WSConnection
from wsproto.events import AcceptConnection, Message, Ping, Request


def find_chromium() -> str:
    for candidate in ("chromium", "chromium-browser", "google-chrome"):
        path = shutil.which(candidate)
        if path:
            return path
    raise RuntimeError("Headless Chromium not found on PATH")


def render_html_to_rgb_png(chromium_bin: str, html: str, size: int = 1024) -> Image.Image:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]

    proc = subprocess.Popen(
        [
            chromium_bin,
            "--headless",
            "--no-sandbox",
            "--disable-gpu",
            "--hide-scrollbars",
            "--disable-dev-shm-usage",
            f"--remote-debugging-port={port}",
            "about:blank",
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    sock = None
    try:
        ws_url = None
        for _ in range(60):
            try:
                targets = json.loads(
                    urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=1).read()
                )
                for t in targets:
                    if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                        ws_url = t["webSocketDebuggerUrl"]
                        break
                if ws_url:
                    break
            except Exception:
                time.sleep(0.1)
        if not ws_url:
            raise RuntimeError("Failed to attach to Headless Chromium CDP target")

        parsed = urlparse(ws_url)
        sock = socket.create_connection((parsed.hostname, parsed.port), timeout=15)
        ws = WSConnection(ConnectionType.CLIENT)
        target_path = parsed.path + (f"?{parsed.query}" if parsed.query else "")
        sock.sendall(ws.send(Request(host=f"{parsed.hostname}:{parsed.port}", target=target_path)))

        accepted = False
        while not accepted:
            ws.receive_data(sock.recv(65536))
            for ev in ws.events():
                if isinstance(ev, AcceptConnection):
                    accepted = True

        msg_id = 0
        rx_buf = ""

        def cdp(method: str, params: dict = None) -> dict:
            nonlocal msg_id, rx_buf
            msg_id += 1
            req_id = msg_id
            sock.sendall(ws.send(Message(data=json.dumps({"id": req_id, "method": method, "params": params or {}}))))
            while True:
                for ev in ws.events():
                    if isinstance(ev, Ping):
                        sock.sendall(ws.send(ev.response()))
                    elif isinstance(ev, Message):
                        rx_buf += ev.data
                        if ev.message_finished:
                            raw = rx_buf
                            rx_buf = ""
                            resp = json.loads(raw)
                            if resp.get("id") == req_id:
                                if "error" in resp:
                                    raise RuntimeError(f"CDP {method} error: {resp['error']}")
                                return resp.get("result", {})
                ws.receive_data(sock.recv(65536))

        cdp("Page.enable")
        cdp(
            "Emulation.setDeviceMetricsOverride",
            {"width": size, "height": size, "deviceScaleFactor": 1, "mobile": False},
        )
        frame_tree = cdp("Page.getFrameTree")
        frame_id = frame_tree["frameTree"]["frame"]["id"]
        cdp("Page.setDocumentContent", {"frameId": frame_id, "html": html})
        time.sleep(0.15)
        shot = cdp(
            "Page.captureScreenshot",
            {"format": "png", "clip": {"x": 0, "y": 0, "width": size, "height": size, "scale": 1}},
        )
        png_bytes = base64.b64decode(shot["data"])
        return Image.open(io.BytesIO(png_bytes)).convert("RGB")
    finally:
        if sock:
            try:
                sock.close()
            except Exception:
                pass
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except Exception:
            proc.kill()


DEFAULT_HTML_TEMPLATE = """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<style>
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  html, body {{
    width: 1024px;
    height: 1024px;
    overflow: hidden;
    background:
      radial-gradient(circle at 50% 48%, rgba(82, 136, 255, 0.24) 0%, rgba(49, 91, 224, 0.11) 36%, rgba(9, 13, 24, 0.0) 64%),
      linear-gradient(180deg, #182542 0%, #0F172D 52%, #090D18 100%);
    display: flex;
    align-items: center;
    justify-content: center;
  }}
  svg {{ width: 1024px; height: 1024px; display: block; }}
</style>
</head>
<body>
{svg}
</body>
</html>
"""

DARK_HTML_TEMPLATE = """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<style>
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  html, body {{
    width: 1024px;
    height: 1024px;
    overflow: hidden;
    background:
      radial-gradient(circle at 50% 48%, rgba(91, 146, 255, 0.28) 0%, rgba(47, 91, 224, 0.12) 34%, rgba(6, 8, 15, 0.0) 62%),
      linear-gradient(180deg, #121B31 0%, #0A0F1E 55%, #06080F 100%);
    display: flex;
    align-items: center;
    justify-content: center;
  }}
  svg {{ width: 1024px; height: 1024px; display: block; }}
</style>
</head>
<body>
{svg}
</body>
</html>
"""

TINTED_HTML = """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    width: 1024px;
    height: 1024px;
    overflow: hidden;
    background: #000000;
    display: flex;
    align-items: center;
    justify-content: center;
  }
  svg { width: 1024px; height: 1024px; display: block; }
</style>
</head>
<body>
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" fill="none">
  <defs>
    <linearGradient id="tintedArc" x1="795.5" y1="703.2" x2="853.8" y2="500.1" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#4C4C4C" />
      <stop offset="50%" stop-color="#B0B0B0" />
      <stop offset="100%" stop-color="#FFFFFF" />
    </linearGradient>
  </defs>
  <path d="M795.53 703.24 A342 342 0 1 1 853.79 500.06"
    stroke="url(#tintedArc)" stroke-width="58" stroke-linecap="round" />
  <path d="M392 434L480 510L392 586"
    stroke="#FFFFFF" stroke-width="44" stroke-linecap="round" stroke-linejoin="round" />
  <line x1="516" y1="588" x2="636" y2="588"
    stroke="#FFFFFF" stroke-width="38" stroke-linecap="round" />
</svg>
</body>
</html>
"""


def main() -> None:
    repo_root = Path(__file__).resolve().parent.parent
    master_svg = (repo_root / "scripts" / "assets" / "pocket-agy-original-icon.svg").read_text(encoding="utf-8")

    appicon_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    preview_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AntigravityAppIconPreview.imageset"
    watch_appicon_dir = repo_root / "apps" / "ios" / "Watch" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    appicon_dir.mkdir(parents=True, exist_ok=True)
    preview_dir.mkdir(parents=True, exist_ok=True)
    watch_appicon_dir.mkdir(parents=True, exist_ok=True)

    chromium = find_chromium()

    default_img = render_html_to_rgb_png(
        chromium,
        DEFAULT_HTML_TEMPLATE.format(svg=master_svg),
        size=1024,
    )
    default_path = appicon_dir / "AppIcon.png"
    default_img.save(default_path, format="PNG", optimize=True)

    watch_path = watch_appicon_dir / "AppIcon.png"
    default_img.save(watch_path, format="PNG", optimize=True)

    dark_img = render_html_to_rgb_png(
        chromium,
        DARK_HTML_TEMPLATE.format(svg=master_svg),
        size=1024,
    )
    dark_path = appicon_dir / "AppIcon-Dark.png"
    dark_img.save(dark_path, format="PNG", optimize=True)

    tinted_img = render_html_to_rgb_png(
        chromium,
        TINTED_HTML,
        size=1024,
    )
    tinted_path = appicon_dir / "AppIcon-Tinted.png"
    tinted_img.save(tinted_path, format="PNG", optimize=True)

    # In-app brand badge preview inside Welcome & Settings screens
    default_img.resize((128, 128), Image.Resampling.LANCZOS).save(
        preview_dir / "AntigravityAppIconPreview@2x.png", format="PNG", optimize=True
    )
    default_img.resize((192, 192), Image.Resampling.LANCZOS).save(
        preview_dir / "AntigravityAppIconPreview@3x.png", format="PNG", optimize=True
    )

    # Render Android legacy mipmap PNG fallbacks, in-app brand badge, and Google Play 512x512 icon
    android_res_dir = repo_root / "apps" / "android" / "app" / "src" / "main" / "res"
    android_densities = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for folder, size in android_densities.items():
        target_dir = android_res_dir / folder
        target_dir.mkdir(parents=True, exist_ok=True)
        resized = default_img.resize((size, size), Image.Resampling.LANCZOS)
        resized.save(target_dir / "ic_launcher.png", format="PNG", optimize=True)
        resized.save(target_dir / "ic_launcher_round.png", format="PNG", optimize=True)

    badge_dir = android_res_dir / "drawable-nodpi"
    badge_dir.mkdir(parents=True, exist_ok=True)
    default_img.resize((192, 192), Image.Resampling.LANCZOS).save(
        badge_dir / "ic_brand_badge.png", format="PNG", optimize=True
    )

    play_store_dir = repo_root / "docs" / "store" / "google-play"
    play_store_dir.mkdir(parents=True, exist_ok=True)
    play_icon_path = play_store_dir / "ic_play_store_512.png"
    default_img.resize((512, 512), Image.Resampling.LANCZOS).save(
        play_icon_path, format="PNG", optimize=True
    )

    for p in (default_path, dark_path, tinted_path, watch_path):
        with Image.open(p) as verify_im:
            assert verify_im.size == (1024, 1024), f"Unexpected size {verify_im.size} for {p}"
            assert verify_im.mode == "RGB", f"Expected alpha-free RGB mode for {p}, got {verify_im.mode}"
        print(f"[OK] Rendered original icon {p.relative_to(repo_root)} (1024x1024 opaque RGB)")

    with Image.open(play_icon_path) as play_im:
        assert play_im.size == (512, 512), f"Unexpected Play icon size {play_im.size}"
        assert play_im.mode == "RGB", f"Expected opaque RGB Play icon, got {play_im.mode}"
    print(f"[OK] Rendered Android mipmaps + Play Store icon {play_icon_path.relative_to(repo_root)} (512x512 RGB)")


if __name__ == "__main__":
    main()
