#!/usr/bin/env python3
"""Automated Visual Showcase, Walkthrough GIF & Visual UE Changelog Updater.

Consumes native simulator screenshots (and optional simulator recordings) from CI:
  - iOS Simulator (`verification/output/real-simulator/*.png`)
  - Apple Watch Simulator (`verification/output/real-simulator/watch/W*.png`)
  - Android Emulator (`verification/output/android-emulator/*.png`)

Core capabilities:
  1. Blank-frame safety filter: skips monochrome/mid-launch glitch captures so bad frames
     never overwrite good committed screenshots.
  2. Visual diff detection: compares newly captured PNGs against `docs/images/screenshots/`
     and flags added screens or screens exceeding `--diff-threshold` (default 2.5%).
  3. Animated walkthrough GIFs: builds looping platform walkthrough GIFs from simulator
     recordings (via `ffmpeg` if provided) or key captured frames (via Pillow).
  4. Bounded README sync: updates ONLY `<!-- VISUAL_SHOWCASE:START --> ... <!-- VISUAL_SHOWCASE:END -->`
     in `README.md` when major UI changes or new screens are detected (or `--force`).
  5. Visual UE Changelog: prepends a visual release section (iOS | Android | Apple Watch
     side-by-side UE tables) to `CHANGELOG.md` and writes GitHub Release notes markdown.
"""
from __future__ import annotations

import argparse
import html
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zlib
from dataclasses import asdict, dataclass
from datetime import date
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
SHOWCASE_START = "<!-- VISUAL_SHOWCASE:START -->"
SHOWCASE_END = "<!-- VISUAL_SHOWCASE:END -->"
RELEASE_UE_START = "<!-- VISUAL_UE_CHANGELOG:START -->"
RELEASE_UE_END = "<!-- VISUAL_UE_CHANGELOG:END -->"

PHONE_MAX_WIDTH = 540
GIF_PHONE_WIDTH = 360
GIF_WATCH_WIDTH = 280

# Canonical screen ordering and concise human titles
PHONE_SCREEN_CATALOG: list[tuple[str, str, str]] = [
    ("ue00-welcome", "Welcome & Get Started", "Clean onboarding & quick connect entry"),
    ("ue00b-connect-host", "Connect to Remote Host", "QR pairing & offline demo floating card"),
    ("ue01-agents-home", "Agents Home", "Host switcher, approval banner & composer"),
    ("ue01-agents-home-light", "Agents Home (Light)", "Light appearance home & composer"),
    ("ue01b-sidebar-drawer", "Sidebar Drawer", "Local/Cloud projects, pinned & quick navigation"),
    ("ue01c-global-search", "Global Search", "Liquid Glass / M3 conversation & project search"),
    ("ue02-display-options", "Display Options", "Grouping, sorting, filtering & unread controls"),
    ("ue03-context-menu-pin", "Context Menu & Swipe", "Preview card, pin, archive & quick actions"),
    ("ue05-create-project", "New Project (Local/Cloud)", "Local host or Cloud VM from GitHub / Drive"),
    ("ue06-automations", "Automations Hub", "Scheduled, Always On & Paused workflows"),
    ("ue06b-automation-detail", "Automation Detail", "Prompt summary, schedule & recent runs"),
    ("ue06c-automation-edit", "Edit Schedule & Prompt", "Recurrence, trigger & model configuration"),
    ("ue07-chat-and-composer", "Cascade Chat & Biometric", "7-segment progress & biometric command gate"),
    ("ue07-chat-and-composer-light", "Cascade Chat (Light)", "Light mode conversation & approval gate"),
    ("ue07b-permissions-preset", "Permissions Preset", "Per-conversation Request Review / Auto / Turbo"),
    ("ue07c-conversation-overview", "Conversation Overview", "Changed files, artifacts & pull requests"),
    ("ue08-add-context", "Add Context Menu", "Attach files, folders, mentions, actions & Drive"),
    ("ue08b-slash-menu", "/ Actions & Skills", "Slash command & project skill autocomplete"),
    ("ue09-model-and-mode", "Model & Thinking Effort", "Claude-style model sheet & effort chips"),
    ("ue09b-model-usage", "Model Usage & Quotas", "5-hour & weekly remaining limit bars"),
    ("ue10-structured-question", "/plan Interview Card", "Multi-step multi-select interview prompt"),
    ("ue11-plan-review", "Implementation Plan", "Inline selection comments & Proceed gate"),
    ("ue12-turn-diff-review", "Changed Files & Diff", "All changed files in one scroll, sticky headers & line comments"),
    ("ue12-turn-diff-review-light", "Changed Files & Diff (Light)", "Light mode changed files & inline line comments"),
    ("ue13-live-activity-spec", "Live Activity / Live Updates", "7-state Dynamic Island / ProgressStyle showcase"),
    ("ue13b-dynamic-island-compact", "Dynamic Island (Live Compact)", "Real system Dynamic Island on Home Screen"),
    ("ue13c-dynamic-island-expanded", "Dynamic Island (Live Expanded)", "Real long-pressed Dynamic Island on Home Screen"),
    ("ue13b-live-update-notification", "Live Update (System Shade)", "Real Android notification shade Live Update"),
    ("ue14-rules-and-skills", "Rules, Skills & Plugins", "Token budget & project plugin toggles"),
    ("ue15-settings", "Settings", "Hosts, appearance, language & permissions"),
    ("ue15-settings-light", "Settings (Light)", "Light mode settings"),
]

WATCH_SCREEN_CATALOG: list[tuple[str, str, str]] = [
    ("w01-sessions", "W01 · Sessions", "Glance status & voice FAB"),
    ("w02-devices", "W02 · Online Devices", "Host & Cloud switcher"),
    ("w03-chat-stream", "W03 · Chat Stream", "Progress, walkthrough & voice"),
    ("w04-artifact-summary", "W04 · Artifact Summary", "3-point summary & See changes"),
    ("w05-changed-files-compact", "W05 · Changes (Compact)", "Compact files & wrist-unlocked Accept all"),
    ("w06-changed-files-grouped", "W06 · Risk-Grouped & Handoff", "Risk highlights & iPhone handoff"),
    ("w07-voice-input", "W07 · Voice Input", "Double Tap to send from wrist"),
    ("w08-approval-notification", "W08 · Command Approval", "Wrist-unlocked Allow / Deny"),
]

IOS_HERO_SLUGS = [
    ("ue01-agents-home", "Agents Home", "Host switcher, approval banner & composer"),
    ("ue07-chat-and-composer", "Cascade Chat & Face ID", "7-segment progress & command approval"),
    ("ue13c-dynamic-island-expanded", "Dynamic Island (Live)", "Real ActivityKit island on Home Screen"),
    ("ue12-turn-diff-review", "Changed Files & Diff", "All changed files, sticky headers & line comments"),
]

ANDROID_HERO_SLUGS = [
    ("ue01-agents-home", "Agents Home", "Material 3 greeting & composer"),
    ("ue07-chat-and-composer", "Cascade Chat & Biometric", "Progress bar & BiometricPrompt gate"),
    ("ue13b-live-update-notification", "Live Update (System Shade)", "Real Android ProgressStyle notification"),
    ("ue09-model-and-mode", "Model & Thinking Effort", "Claude-style model sheet & effort chips"),
]

WATCH_HERO_SLUGS = [
    ("w01-sessions", "W01 · Sessions", "Glance status & voice FAB"),
    ("w03-chat-stream", "W03 · Chat Stream", "Progress, walkthrough & voice"),
    ("w07-voice-input", "W07 · Voice Task", "Double Tap to send from wrist"),
    ("w08-approval-notification", "W08 · Approval Gate", "Wrist-unlocked Allow / Deny"),
]

# Preferred source filename overrides (e.g. SETTINGS_DARK is preferred over flaky UE15_SETTINGS)
IOS_SOURCE_ALIASES: dict[str, list[str]] = {
    "ue15-settings": ["SETTINGS_DARK.png", "UE15_SETTINGS.png"],
    "ue15-settings-light": ["SETTINGS_LIGHT.png"],
}

SKIP_SOURCE_STEMS = {
    "LIVE_CONNECTED_HOME",
    "REAL_SIMULATOR_LIGHT_DARK_COMPARISON",
    "WATCH_8_SCREENS_OVERVIEW",
    "WATCH_REF_VS_SIM_COMPARISON",
}


@dataclass
class ScreenDelta:
    platform: str
    slug: str
    title: str
    status: str  # "added" | "changed" | "unchanged" | "skipped_blank"
    diff_ratio: float
    rel_path: str


def _try_import_pil() -> Any:
    try:
        from PIL import Image, ImageChops, ImageStat  # type: ignore
        return Image, ImageChops, ImageStat
    except ImportError:
        return None


def canonical_slug(filename: str) -> str | None:
    stem = Path(filename).stem
    if stem in SKIP_SOURCE_STEMS:
        return None
    if any(tok in stem for tok in ("CMP_", "_SCREENS_OVERVIEW", "COMPARISON", "REF_VS_")):
        return None
    if stem == "SETTINGS_DARK":
        return "ue15-settings"
    if stem == "SETTINGS_LIGHT":
        return "ue15-settings-light"
    if re.match(r"^(?:UE|W)\d+[A-Z]?_", stem):
        return stem.lower().replace("_", "-")
    return None


def screen_title(platform: str, slug: str) -> str:
    catalog = WATCH_SCREEN_CATALOG if platform == "watch" else PHONE_SCREEN_CATALOG
    for item_slug, title, _ in catalog:
        if item_slug == slug:
            return title
    cleaned = re.sub(r"^(?:ue|w)\d+[a-z]?-", "", slug).replace("-", " ").title()
    return cleaned or slug


def is_blank_frame(img_path: Path) -> bool:
    """Detects monochrome or mid-launch blank splash frames safely."""
    pil = _try_import_pil()
    if pil is not None:
        Image, _, ImageStat = pil
        try:
            with Image.open(img_path) as im:
                rgb = im.convert("RGB")
                w, h = rgb.size
                # Crop out iOS status bar / Dynamic Island (top 8%) when inspecting body content
                body = rgb.crop((0, int(h * 0.08), w, int(h * 0.96)))
                stat = ImageStat.Stat(body)
                if max(stat.stddev) < 3.0:
                    return True
                # Detect white UILaunchScreen splash (centered app icon on pure-white canvas)
                upper = rgb.crop((0, int(h * 0.10), w, int(h * 0.28)))
                lower = rgb.crop((0, int(h * 0.72), w, int(h * 0.90)))
                u_stat, l_stat = ImageStat.Stat(upper), ImageStat.Stat(lower)
                if (
                    max(u_stat.stddev) < 2.0
                    and max(l_stat.stddev) < 2.0
                    and min(u_stat.mean) > 245.0
                    and min(l_stat.mean) > 245.0
                ):
                    return True
                return False
        except Exception:
            return True

    # Stdlib fallback: tiny compressed payload for a large image indicates uniform/blank canvas
    try:
        raw = img_path.read_bytes()
        if len(raw) < 24 or raw[:8] != b"\x89PNG\r\n\x1a\n":
            return True
        w, h = struct.unpack(">II", raw[16:24])
        if w * h >= 1_000_000 and len(raw) < 45_000:
            return True
        return False
    except OSError:
        return True


def compute_diff_ratio(old_path: Path, new_path: Path) -> float:
    """Returns fraction [0.0, 1.0] of pixels that visually differ beyond anti-aliasing noise."""
    if not old_path.is_file():
        return 1.0
    pil = _try_import_pil()
    if pil is not None:
        Image, ImageChops, _ = pil
        with Image.open(old_path) as im1, Image.open(new_path) as im2:
            size = (270, 580) if im2.height > im2.width * 1.4 else (208, 248)
            a = im1.convert("RGB").resize(size, Image.Resampling.BILINEAR)
            b = im2.convert("RGB").resize(size, Image.Resampling.BILINEAR)
            diff = ImageChops.difference(a, b)
            # Ignore top 6% status bar clock differences (e.g. Watch clock minute changes)
            y0 = int(size[1] * 0.08)
            crop = diff.crop((0, y0, size[0], size[1]))
            pixels = list(crop.getdata())
            if not pixels:
                return 0.0
            changed = sum(1 for r, g, bl in pixels if max(r, g, bl) > 18)
            return round(changed / len(pixels), 4)

    # Stdlib fallback: byte-level inequality
    return 0.0 if old_path.read_bytes() == new_path.read_bytes() else 1.0


def save_optimized_png(src: Path, dst: Path, max_width: int | None) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    pil = _try_import_pil()
    if pil is not None:
        Image, _, _ = pil
        with Image.open(src) as im:
            rgb = im.convert("RGB")
            if max_width and rgb.width > max_width:
                new_h = max(1, int(round(rgb.height * (max_width / rgb.width))))
                rgb = rgb.resize((max_width, new_h), Image.Resampling.LANCZOS)
            rgb.save(dst, format="PNG", optimize=True)
        return

    if max_width and shutil.which("sips"):
        subprocess.run(
            ["sips", "--resampleWidth", str(max_width), str(src), "--out", str(dst)],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        return

    shutil.copy2(src, dst)


def discover_platform_sources(platform: str, src_dir: Path | None) -> dict[str, Path]:
    if not src_dir or not src_dir.is_dir():
        return {}
    found: dict[str, Path] = {}
    if platform == "ios":
        for slug, candidates in IOS_SOURCE_ALIASES.items():
            for name in candidates:
                cand = src_dir / name
                if cand.is_file() and not is_blank_frame(cand):
                    found[slug] = cand
                    break

    for p in sorted(src_dir.glob("*.png")):
        slug = canonical_slug(p.name)
        if not slug or slug in found:
            continue
        found[slug] = p
    return found


def sync_platform_screenshots(
    repo_root: Path,
    platform: str,
    src_dir: Path | None,
    *,
    diff_threshold: float,
    force: bool,
    dry_run: bool,
) -> list[ScreenDelta]:
    sources = discover_platform_sources(platform, src_dir)
    dst_dir = repo_root / "docs" / "images" / "screenshots" / platform
    max_width = None if platform == "watch" else PHONE_MAX_WIDTH
    deltas: list[ScreenDelta] = []

    with tempfile.TemporaryDirectory(prefix=f"ag-showcase-{platform}-") as tmp:
        tmp_dir = Path(tmp)
        for slug, src_path in sorted(sources.items()):
            rel_path = f"docs/images/screenshots/{platform}/{slug}.png"
            dst_path = dst_dir / f"{slug}.png"
            title = screen_title(platform, slug)

            if is_blank_frame(src_path):
                deltas.append(ScreenDelta(platform, slug, title, "skipped_blank", 0.0, rel_path))
                continue

            staged = tmp_dir / f"{slug}.png"
            save_optimized_png(src_path, staged, max_width)
            existed = dst_path.is_file()
            ratio = compute_diff_ratio(dst_path, staged)

            if not existed:
                status = "added"
            elif force or ratio >= diff_threshold:
                status = "changed"
            else:
                status = "unchanged"

            if status in ("added", "changed") and not dry_run:
                dst_path.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(staged, dst_path)

            deltas.append(ScreenDelta(platform, slug, title, status, ratio, rel_path))
    return deltas


def generate_walkthrough_gif(
    frame_paths: list[Path],
    out_gif: Path,
    *,
    target_width: int,
    duration_ms: int = 1200,
    video_input: Path | None = None,
) -> bool:
    """Generates a compact looping GIF from an optional simulator video or key PNG frames."""
    out_gif.parent.mkdir(parents=True, exist_ok=True)
    if video_input and video_input.is_file() and shutil.which("ffmpeg"):
        vf = (
            f"fps=10,scale={target_width}:-1:flags=lanczos,"
            "split[s0][s1];[s0]palettegen=max_colors=128[p];[s1][p]paletteuse=dither=bayer"
        )
        proc = subprocess.run(
            ["ffmpeg", "-y", "-i", str(video_input), "-vf", vf, "-loop", "0", str(out_gif)],
            capture_output=True,
            check=False,
        )
        if proc.returncode == 0 and out_gif.is_file():
            return True

    pil = _try_import_pil()
    valid = [p for p in frame_paths if p.is_file()]
    if pil is None or len(valid) < 2:
        return False

    Image, _, _ = pil
    frames = []
    base_size: tuple[int, int] | None = None
    for fp in valid:
        with Image.open(fp) as im:
            rgb = im.convert("RGB")
            new_h = max(1, int(round(rgb.height * (target_width / rgb.width))))
            resized = rgb.resize((target_width, new_h), Image.Resampling.LANCZOS)
            if base_size is None:
                base_size = resized.size
            elif resized.size != base_size:
                resized = resized.resize(base_size, Image.Resampling.LANCZOS)
            frames.append(resized.quantize(colors=128, method=Image.Quantize.MEDIANCUT))

    frames[0].save(
        out_gif,
        save_all=True,
        append_images=frames[1:],
        duration=duration_ms,
        loop=0,
        optimize=True,
    )
    return out_gif.is_file()


def _ordered_existing_screens(repo_root: Path, platform: str) -> list[tuple[str, str]]:
    folder = repo_root / "docs" / "images" / "screenshots" / platform
    if not folder.is_dir():
        return []
    existing = {p.stem for p in folder.glob("*.png")}
    catalog = WATCH_SCREEN_CATALOG if platform == "watch" else PHONE_SCREEN_CATALOG
    ordered: list[tuple[str, str]] = []
    seen: set[str] = set()
    for slug, title, _ in catalog:
        if slug in existing:
            ordered.append((slug, title))
            seen.add(slug)
    for slug in sorted(existing - seen):
        ordered.append((slug, screen_title(platform, slug)))
    return ordered


def _render_grid_rows(platform: str, items: list[tuple[str, str]], img_width: int) -> list[str]:
    rows: list[str] = []
    for i in range(0, len(items), 4):
        chunk = items[i : i + 4]
        cells = []
        for slug, title in chunk:
            src = f"docs/images/screenshots/{platform}/{slug}.png"
            esc_title = html.escape(title)
            cells.append(
                f'<td align="center"><img src="{src}" alt="{esc_title}" width="{img_width}"/><br/><sub><b>{esc_title}</b></sub></td>'
            )
        while len(cells) < 4:
            cells.append("<td></td>")
        rows.append(f"  <tr>{''.join(cells)}</tr>")
    return rows


def render_readme_showcase_block(repo_root: Path) -> str:
    ios_all = _ordered_existing_screens(repo_root, "ios")
    android_all = _ordered_existing_screens(repo_root, "android")
    watch_all = _ordered_existing_screens(repo_root, "watch")

    def hero_table(platform: str, specs: list[tuple[str, str, str]], width: int) -> list[str]:
        plat_label = {"ios": "iOS", "android": "Android", "watch": "Apple Watch"}.get(platform, platform)
        cells = []
        for slug, title, subtitle in specs:
            src = f"docs/images/screenshots/{platform}/{slug}.png"
            if not (repo_root / src).is_file():
                continue
            alt_text = title if title.lower().startswith(plat_label.lower()) else f"{plat_label} {title}"
            cells.append(
                f'    <td align="center" width="25%"><img src="{src}" alt="{html.escape(alt_text)}" width="{width}"/><br/><sub><b>{html.escape(title)}</b><br/>{html.escape(subtitle)}</sub></td>'
            )
        return ["<table>", "  <tr>", *cells, "  </tr>", "</table>"]

    lines: list[str] = [
        "All screenshots below are captured directly from the real simulators — **iOS** on Xcode iPhone 17 Pro Simulator (Swift 6), **Android** on Pixel 6 API 35 Emulator (Jetpack Compose Material 3), and **Apple Watch** on Xcode Apple Watch Series 11 (46mm) Simulator (watchOS) — and kept in sync via CI ([visual showcase workflow](.github/workflows/visual-showcase-release.yml)).",
        "",
        "### iOS (Swift 6 · iPhone 17 Pro Simulator)",
        "",
        *hero_table("ios", IOS_HERO_SLUGS, 205),
        "",
        "<details>",
        f"<summary><b>Browse all {len(ios_all)} iOS Simulator screens (Drawer, Automations, Composer, Models, Live Activity, Plugins &amp; Settings)</b></summary>",
        "<table>",
        *_render_grid_rows("ios", ios_all, 190),
        "</table>",
        "</details>",
        "",
        "### Android (Jetpack Compose Material 3 · Pixel 6 API 35 Emulator)",
        "",
        *hero_table("android", ANDROID_HERO_SLUGS, 205),
        "",
        "<details>",
        f"<summary><b>Browse all {len(android_all)} Android Emulator screens (Full Material 3 Parity + Light Mode)</b></summary>",
        "<table>",
        *_render_grid_rows("android", android_all, 190),
        "</table>",
        "</details>",
        "",
        "### Apple Watch (watchOS 11+ · Series 11 46mm Simulator)",
        "",
        *hero_table("watch", WATCH_HERO_SLUGS, 175),
        "",
        "<details>",
        f"<summary><b>Browse all {len(watch_all)} Apple Watch Simulator screens (W01–W08)</b></summary>",
        "<table>",
        *_render_grid_rows("watch", watch_all, 170),
        "</table>",
        "</details>",
    ]
    return "\n".join(lines)


def update_readme_showcase(repo_root: Path, dry_run: bool = False) -> bool:
    readme_path = repo_root / "README.md"
    original = readme_path.read_text(encoding="utf-8")
    if SHOWCASE_START not in original or SHOWCASE_END not in original:
        raise RuntimeError(f"README.md is missing bounded markers {SHOWCASE_START} / {SHOWCASE_END}")

    body = render_readme_showcase_block(repo_root)
    pattern = re.compile(
        re.escape(SHOWCASE_START) + r".*?" + re.escape(SHOWCASE_END),
        re.DOTALL,
    )
    updated = pattern.sub(f"{SHOWCASE_START}\n{body}\n{SHOWCASE_END}", original, count=1)
    if updated == original:
        return False
    if not dry_run:
        readme_path.write_text(updated, encoding="utf-8")
    return True


def render_visual_changelog_section(
    version: str,
    deltas: list[ScreenDelta],
    *,
    image_base_url: str = "",
    gif_paths: dict[str, str] | None = None,
    release_date: str | None = None,
) -> str:
    """Builds a visual UE changelog entry grouping added/updated screens by feature."""
    day = release_date or date.today().isoformat()
    significant = [d for d in deltas if d.status in ("added", "changed")]

    def img_url(rel: str) -> str:
        return f"{image_base_url.rstrip('/')}/{rel}" if image_base_url else rel

    lines: list[str] = [f"## {version} ({day})", ""]
    if not significant:
        lines.append("No significant visual UE deltas detected in this build.")
        return "\n".join(lines)

    added_cnt = sum(1 for d in significant if d.status == "added")
    changed_cnt = sum(1 for d in significant if d.status == "changed")
    lines.append(
        f"Visual UE summary: **{added_cnt} new screen(s)**, **{changed_cnt} updated screen(s)** across iOS, Android, and Apple Watch."
    )
    lines.append("")

    if gif_paths:
        valid_gifs = [(plat, rel) for plat, rel in sorted(gif_paths.items()) if rel]
        if valid_gifs:
            lines.append("### Interactive Walkthrough Demos")
            lines.append("")
            lines.append("<table><tr>")
            for plat, rel in valid_gifs:
                label = {"ios": "iOS Simulator", "android": "Android Emulator", "watch": "Apple Watch"}.get(plat, plat)
                width = 180 if plat == "watch" else 220
                lines.append(
                    f'  <td align="center"><img src="{img_url(rel)}" alt="{html.escape(label)} Walkthrough" width="{width}"/><br/><sub><b>{html.escape(label)}</b></sub></td>'
                )
            lines.append("</tr></table>")
            lines.append("")

    # Group phone screens by slug for side-by-side iOS vs Android presentation
    phone_by_slug: dict[str, dict[str, ScreenDelta]] = {}
    watch_items: list[ScreenDelta] = []
    for d in significant:
        if d.platform == "watch":
            watch_items.append(d)
        else:
            phone_by_slug.setdefault(d.slug, {})[d.platform] = d

    if phone_by_slug:
        lines.append("### Mobile UE Changes (iOS & Android)")
        lines.append("")
        lines.append("| Feature / Screen | Change | iOS (Swift 6) | Android (Compose M3) |")
        lines.append("| :--- | :--- | :---: | :---: |")
        for slug in sorted(phone_by_slug.keys()):
            pair = phone_by_slug[slug]
            sample = pair.get("ios") or pair["android"]
            statuses = sorted({d.status for d in pair.values()})
            badge = "New" if "added" in statuses else f"Updated ({max(d.diff_ratio for d in pair.values())*100:.1f}%)"
            ios_cell = (
                f'<img src="{img_url(pair["ios"].rel_path)}" alt="iOS {html.escape(sample.title)}" width="160"/>'
                if "ios" in pair
                else "—"
            )
            and_cell = (
                f'<img src="{img_url(pair["android"].rel_path)}" alt="Android {html.escape(sample.title)}" width="160"/>'
                if "android" in pair
                else "—"
            )
            lines.append(f"| **{sample.title}** | {badge} | {ios_cell} | {and_cell} |")
        lines.append("")

    if watch_items:
        lines.append("### Apple Watch UE Changes (watchOS)")
        lines.append("")
        lines.append("<table><tr>")
        for d in watch_items[:4]:
            tag = "New" if d.status == "added" else f"Updated {d.diff_ratio*100:.1f}%"
            lines.append(
                f'  <td align="center"><img src="{img_url(d.rel_path)}" alt="{html.escape(d.title)}" width="150"/><br/><sub><b>{html.escape(d.title)}</b> ({tag})</sub></td>'
            )
        lines.append("</tr></table>")
        lines.append("")

    return "\n".join(lines).rstrip() + "\n"


def update_changelog_file(repo_root: Path, version: str, section_md: str, dry_run: bool = False) -> bool:
    changelog_path = repo_root / "CHANGELOG.md"
    header = "# Changelog\n\nVisual release history and UE snapshots for **Pocket AGY (`PocketAntigravity`)**.\n\n"
    existing = changelog_path.read_text(encoding="utf-8") if changelog_path.is_file() else header
    section_clean = section_md.rstrip() + "\n"

    # Replace existing entry for the same version if re-run idempotently
    ver_pat = re.compile(
        rf"^## {re.escape(version)} \([^\n]+\)\n.*?(?=^## |\Z)",
        re.MULTILINE | re.DOTALL,
    )
    match = ver_pat.search(existing)
    if match:
        suffix = "\n" if match.end() < len(existing) else ""
        updated = existing[: match.start()] + section_clean + suffix + existing[match.end() :]
    elif "\n## " in existing:
        idx = existing.index("\n## ")
        updated = existing[: idx + 1] + section_clean + "\n" + existing[idx + 1 :]
    else:
        updated = existing.rstrip() + "\n\n" + section_clean

    if updated == existing:
        return False
    if not dry_run:
        changelog_path.write_text(updated, encoding="utf-8")
    return True


def _make_synthetic_png(path: Path, width: int, height: int, rgb: tuple[int, int, int], stripe_rgb: tuple[int, int, int] | None = None) -> None:
    """Creates a minimal valid PNG using pure Python stdlib (no Pillow required for self-test)."""
    path.parent.mkdir(parents=True, exist_ok=True)
    raw_rows = bytearray()
    for y in range(height):
        raw_rows.append(0)  # filter type 0
        use_rgb = stripe_rgb if (stripe_rgb and (y % 4 == 0)) else rgb
        raw_rows.extend(bytes(use_rgb) * width)

    def chunk(tag: bytes, payload: bytes) -> bytes:
        crc = zlib.crc32(tag + payload) & 0xFFFFFFFF
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    idat = zlib.compress(bytes(raw_rows), level=6)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")
    path.write_bytes(png)


def run_self_test() -> int:
    with tempfile.TemporaryDirectory(prefix="ag-visual-showcase-test-") as tmp:
        root = Path(tmp)
        (root / "README.md").write_text(
            f"# Demo\n\n## 1. Intro\n\nHello.\n\n## 2. Showcase\n\n{SHOWCASE_START}\nold\n{SHOWCASE_END}\n\n## 3. Next\n",
            encoding="utf-8",
        )
        ios_in = root / "in_ios"
        android_in = root / "in_android"
        watch_in = root / "in_watch"

        # 1. Valid screens + one blank monochrome screen
        _make_synthetic_png(ios_in / "UE01_AGENTS_HOME.png", 120, 240, (12, 14, 18), (141, 184, 255))
        _make_synthetic_png(ios_in / "SETTINGS_DARK.png", 120, 240, (18, 20, 24), (111, 216, 166))
        _make_synthetic_png(ios_in / "UE15_SETTINGS.png", 1200, 2400, (255, 255, 255), None)
        _make_synthetic_png(android_in / "UE01_AGENTS_HOME.png", 120, 240, (16, 18, 22), (141, 184, 255))
        _make_synthetic_png(watch_in / "W01_SESSIONS.png", 80, 96, (0, 0, 0), (242, 184, 102))

        deltas = []
        deltas.extend(sync_platform_screenshots(root, "ios", ios_in, diff_threshold=0.025, force=False, dry_run=False))
        deltas.extend(sync_platform_screenshots(root, "android", android_in, diff_threshold=0.025, force=False, dry_run=False))
        deltas.extend(sync_platform_screenshots(root, "watch", watch_in, diff_threshold=0.025, force=False, dry_run=False))

        by_key = {(d.platform, d.slug): d for d in deltas}
        assert by_key[("ios", "ue01-agents-home")].status == "added"
        assert by_key[("ios", "ue15-settings")].status == "added"  # picked SETTINGS_DARK over blank UE15_SETTINGS
        assert by_key[("android", "ue01-agents-home")].status == "added"
        assert by_key[("watch", "w01-sessions")].status == "added"

        # 2. Re-running with identical images yields unchanged (no noisy churn)
        deltas2 = sync_platform_screenshots(root, "ios", ios_in, diff_threshold=0.025, force=False, dry_run=False)
        assert all(d.status == "unchanged" for d in deltas2), f"Expected unchanged, got {deltas2}"

        # 3. Updating README only touches bounded block
        changed_readme = update_readme_showcase(root, dry_run=False)
        assert changed_readme
        readme_text = (root / "README.md").read_text(encoding="utf-8")
        assert "## 1. Intro" in readme_text and "## 3. Next" in readme_text
        assert "docs/images/screenshots/ios/ue01-agents-home.png" in readme_text
        assert "docs/images/screenshots/watch/w01-sessions.png" in readme_text

        # 4. Visual changelog generation & idempotent CHANGELOG.md update
        cl_md = render_visual_changelog_section(
            "v2.38.0",
            deltas,
            image_base_url="https://raw.githubusercontent.com/demo/repo/v2.38.0",
            release_date="2026-12-04",
        )
        assert "## v2.38.0 (2026-12-04)" in cl_md
        assert "https://raw.githubusercontent.com/demo/repo/v2.38.0/docs/images/screenshots/ios/ue01-agents-home.png" in cl_md
        assert update_changelog_file(root, "v2.38.0", cl_md, dry_run=False)
        assert not update_changelog_file(root, "v2.38.0", cl_md, dry_run=False)

    print("update-visual-showcase.py --self-test PASSED")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Sync CI simulator screenshots into README.md & Visual UE Changelog.")
    parser.add_argument("--repo-root", type=Path, default=REPO_ROOT)
    parser.add_argument("--ios-dir", type=Path, default=None)
    parser.add_argument("--android-dir", type=Path, default=None)
    parser.add_argument("--watch-dir", type=Path, default=None)
    parser.add_argument("--ios-video", type=Path, default=None)
    parser.add_argument("--android-video", type=Path, default=None)
    parser.add_argument("--diff-threshold", type=float, default=0.025)
    parser.add_argument("--force", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--generate-gifs", action="store_true")
    parser.add_argument("--update-readme", action="store_true")
    parser.add_argument("--update-changelog", action="store_true")
    parser.add_argument("--version", default="Unreleased")
    parser.add_argument("--image-base-url", default="")
    parser.add_argument("--release-notes-out", type=Path, default=None)
    parser.add_argument("--report-out", type=Path, default=None)
    parser.add_argument("--github-output", type=Path, default=None)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    repo_root = args.repo_root.resolve()
    deltas: list[ScreenDelta] = []
    deltas.extend(sync_platform_screenshots(repo_root, "ios", args.ios_dir, diff_threshold=args.diff_threshold, force=args.force, dry_run=args.dry_run))
    deltas.extend(sync_platform_screenshots(repo_root, "android", args.android_dir, diff_threshold=args.diff_threshold, force=args.force, dry_run=args.dry_run))
    deltas.extend(sync_platform_screenshots(repo_root, "watch", args.watch_dir, diff_threshold=args.diff_threshold, force=args.force, dry_run=args.dry_run))

    significant = [d for d in deltas if d.status in ("added", "changed")]
    has_major_change = bool(significant or args.force)

    gif_paths: dict[str, str] = {}
    if args.generate_gifs and not args.dry_run:
        demos_dir = repo_root / "docs" / "images" / "screenshots" / "demos"
        ios_frames = [repo_root / f"docs/images/screenshots/ios/{s}.png" for s, _, _ in IOS_HERO_SLUGS]
        if generate_walkthrough_gif(ios_frames, demos_dir / "ios-walkthrough.gif", target_width=GIF_PHONE_WIDTH, video_input=args.ios_video):
            gif_paths["ios"] = "docs/images/screenshots/demos/ios-walkthrough.gif"
        and_frames = [repo_root / f"docs/images/screenshots/android/{s}.png" for s, _, _ in ANDROID_HERO_SLUGS]
        if generate_walkthrough_gif(and_frames, demos_dir / "android-walkthrough.gif", target_width=GIF_PHONE_WIDTH, video_input=args.android_video):
            gif_paths["android"] = "docs/images/screenshots/demos/android-walkthrough.gif"
        watch_frames = [repo_root / f"docs/images/screenshots/watch/{s}.png" for s, _, _ in WATCH_HERO_SLUGS]
        if generate_walkthrough_gif(watch_frames, demos_dir / "watch-walkthrough.gif", target_width=GIF_WATCH_WIDTH):
            gif_paths["watch"] = "docs/images/screenshots/demos/watch-walkthrough.gif"

    readme_updated = False
    if args.update_readme and has_major_change:
        readme_updated = update_readme_showcase(repo_root, dry_run=args.dry_run)

    changelog_updated = False
    changelog_local_md = render_visual_changelog_section(args.version, deltas, gif_paths=gif_paths)
    if args.update_changelog and has_major_change:
        changelog_updated = update_changelog_file(repo_root, args.version, changelog_local_md, dry_run=args.dry_run)

    if args.release_notes_out:
        release_md = render_visual_changelog_section(
            args.version,
            deltas,
            image_base_url=args.image_base_url,
            gif_paths=gif_paths,
        )
        args.release_notes_out.parent.mkdir(parents=True, exist_ok=True)
        args.release_notes_out.write_text(f"{RELEASE_UE_START}\n{release_md}{RELEASE_UE_END}\n", encoding="utf-8")

    summary = {
        "version": args.version,
        "diffThreshold": args.diff_threshold,
        "hasMajorChange": has_major_change,
        "addedCount": sum(1 for d in deltas if d.status == "added"),
        "changedCount": sum(1 for d in deltas if d.status == "changed"),
        "unchangedCount": sum(1 for d in deltas if d.status == "unchanged"),
        "skippedBlankCount": sum(1 for d in deltas if d.status == "skipped_blank"),
        "readmeUpdated": readme_updated,
        "changelogUpdated": changelog_updated,
        "gifs": gif_paths,
        "deltas": [asdict(d) for d in deltas],
    }

    if args.report_out:
        args.report_out.parent.mkdir(parents=True, exist_ok=True)
        args.report_out.write_text(json.dumps(summary, indent=2), encoding="utf-8")

    if args.github_output:
        with args.github_output.open("a", encoding="utf-8") as fp:
            fp.write(f"has_major_change={'true' if has_major_change else 'false'}\n")
            fp.write(f"added_count={summary['addedCount']}\n")
            fp.write(f"changed_count={summary['changedCount']}\n")
            fp.write(f"readme_updated={'true' if readme_updated else 'false'}\n")
            fp.write(f"changelog_updated={'true' if changelog_updated else 'false'}\n")

    print(
        f"[OK] Visual showcase sync: added={summary['addedCount']}, changed={summary['changedCount']}, "
        f"unchanged={summary['unchangedCount']}, skipped_blank={summary['skippedBlankCount']}, "
        f"readme_updated={readme_updated}, changelog_updated={changelog_updated}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
