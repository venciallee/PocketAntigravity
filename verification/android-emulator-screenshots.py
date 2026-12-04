#!/usr/bin/env python3
"""Real Android Emulator Screenshot & Walkthrough Video Runner (`android-emulator-screenshots.py`).

Runs against a live booted Android Emulator (e.g. GitHub Actions KVM API 35 Pixel 6):
  1. Enables Android SystemUI Demo Mode (clean `9:41` clock, 100% battery, full Wi-Fi, zero
     notification clutter) and gestural navigation bar for publication-grade parity with iOS.
  2. Launches all 22 deterministic `pocketagy://verify/<case>?appearance=<dark|light>` routes
     (19 Dark + 3 Light Mode variants) and captures native Pixel frames via `adb exec-out screencap -p`.
  3. Optionally records a real Android Emulator interactive walkthrough clip via `screenrecord`.
"""
from __future__ import annotations

import argparse
import json
import shutil
import struct
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
ANDROID_SPEC_PATH = REPO_ROOT / "specs" / "android" / "esdd-android-ir.json"
APP_PACKAGE = "com.thousandtimes.pocketagy"
MAIN_ACTIVITY = f"{APP_PACKAGE}/dev.antigravity.android.MainActivity"

LIGHT_VARIANT_SCENES: list[tuple[str, str, str]] = [
    ("UE01_AGENTS_HOME_LIGHT", "UE01_AGENTS_HOME", "light"),
    ("UE07_CHAT_AND_COMPOSER_LIGHT", "UE07_CHAT_AND_COMPOSER", "light"),
    ("UE15_SETTINGS_LIGHT", "UE15_SETTINGS", "light"),
]

WALKTHROUGH_SCENES: list[tuple[str, str]] = [
    ("UE01_AGENTS_HOME", "dark"),
    ("UE01B_SIDEBAR_DRAWER", "dark"),
    ("UE07_CHAT_AND_COMPOSER", "dark"),
    ("UE11_PLAN_REVIEW", "dark"),
    ("UE12_TURN_DIFF_REVIEW", "dark"),
    ("UE13_LIVE_ACTIVITY_SPEC", "dark"),
    ("UE15_SETTINGS", "dark"),
]


def load_capture_plan(spec_path: Path = ANDROID_SPEC_PATH) -> list[tuple[str, str, str]]:
    """Returns ordered list of (output_stem, scene_id, appearance) tuples."""
    spec = json.loads(spec_path.read_text(encoding="utf-8"))
    plan: list[tuple[str, str, str]] = []
    for state in list(spec.get("states", [])) + list(spec.get("extendedScreens", [])):
        sid = state["id"]
        plan.append((sid, sid, "dark"))
    plan.extend(LIGHT_VARIANT_SCENES)
    return plan


def build_verify_uri(scene_id: str, appearance: str) -> str:
    return f"pocketagy://verify/{scene_id}?appearance={appearance}"


def validate_png_bytes(data: bytes) -> tuple[bool, int, int, str]:
    if len(data) < 32 or data[:8] != b"\x89PNG\r\n\x1a\n":
        return False, 0, 0, f"Invalid PNG header ({len(data)} bytes)"
    w, h = struct.unpack(">II", data[16:24])
    if w < 300 or h < 500:
        return False, w, h, f"Unexpectedly small dimensions {w}x{h}"
    if len(data) < 12_000:
        return False, w, h, f"Suspiciously tiny PNG payload ({len(data)} bytes)"
    return True, w, h, "ok"


def _adb(args: list[str], *, check: bool = True, binary: bool = False, timeout: int = 60) -> subprocess.CompletedProcess:
    cmd = ["adb", *args]
    return subprocess.run(
        cmd,
        check=check,
        capture_output=True,
        text=not binary,
        timeout=timeout,
    )


def configure_clean_emulator_chrome() -> None:
    """Locks portrait orientation, enables gestural navbar, and enters SystemUI Demo Mode (9:41)."""
    setup_cmds = [
        ["shell", "input", "keyevent", "KEYCODE_WAKEUP"],
        ["shell", "wm", "dismiss-keyguard"],
        ["shell", "settings", "put", "system", "accelerometer_rotation", "0"],
        ["shell", "settings", "put", "system", "user_rotation", "0"],
        ["shell", "settings", "put", "global", "window_animation_scale", "0"],
        ["shell", "settings", "put", "global", "transition_animation_scale", "0"],
        ["shell", "settings", "put", "global", "animator_duration_scale", "0"],
        ["shell", "cmd", "overlay", "enable", "com.android.internal.systemui.navbar.gestural"],
        ["shell", "settings", "put", "global", "sysui_demo_allowed", "1"],
        ["shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "enter"],
        ["shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "clock", "-e", "hhmm", "0941"],
        ["shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "battery", "-e", "level", "100", "-e", "plugged", "false"],
        [
            "shell",
            "am",
            "broadcast",
            "-a",
            "com.android.systemui.demo",
            "-e",
            "command",
            "network",
            "-e",
            "wifi",
            "show",
            "-e",
            "level",
            "4",
            "-e",
            "mobile",
            "show",
            "-e",
            "datatype",
            "none",
            "-e",
            "level",
            "4",
        ],
        ["shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "notifications", "-e", "visible", "false"],
    ]
    for cmd in setup_cmds:
        _adb(cmd, check=False)
    time.sleep(1.0)


def exit_demo_mode() -> None:
    _adb(["shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "exit"], check=False)


def launch_scene(scene_id: str, appearance: str, settle_sec: float) -> None:
    uri = build_verify_uri(scene_id, appearance)
    _adb(["shell", "am", "force-stop", APP_PACKAGE], check=False)
    time.sleep(0.25)
    _adb(
        [
            "shell",
            "am",
            "start",
            "-W",
            "-a",
            "android.intent.action.VIEW",
            "-d",
            uri,
            "-n",
            MAIN_ACTIVITY,
        ],
        check=True,
    )
    time.sleep(settle_sec)


def capture_screencap(out_path: Path, retries: int = 2) -> tuple[int, int]:
    last_err = "unknown"
    for attempt in range(retries + 1):
        proc = _adb(["exec-out", "screencap", "-p"], check=True, binary=True)
        raw = proc.stdout
        ok, w, h, reason = validate_png_bytes(raw)
        if ok:
            out_path.parent.mkdir(parents=True, exist_ok=True)
            out_path.write_bytes(raw)
            return w, h
        last_err = reason
        if attempt < retries:
            time.sleep(1.2)
    raise RuntimeError(f"Failed to capture valid emulator screenshot for {out_path.name}: {last_err}")


def record_walkthrough_video(out_video: Path) -> bool:
    remote_path = "/sdcard/pocketagy-android-walkthrough.mp4"
    _adb(["shell", "rm", "-f", remote_path], check=False)
    rec_proc = subprocess.Popen(
        ["adb", "shell", "screenrecord", "--time-limit", "22", "--bit-rate", "4000000", remote_path],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    try:
        for sid, appearance in WALKTHROUGH_SCENES:
            launch_scene(sid, appearance, settle_sec=2.0)
    finally:
        _adb(["shell", "pkill", "-2", "screenrecord"], check=False)
        try:
            rec_proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            rec_proc.kill()
        time.sleep(1.0)

    out_video.parent.mkdir(parents=True, exist_ok=True)
    pull = _adb(["pull", remote_path, str(out_video)], check=False)
    _adb(["shell", "rm", "-f", remote_path], check=False)
    return pull.returncode == 0 and out_video.is_file() and out_video.stat().st_size > 10_000


def run_self_test() -> int:
    plan = load_capture_plan()
    stems = [stem for stem, _, _ in plan]
    assert len(plan) >= 22, f"Expected >=22 Android emulator capture scenes, got {len(plan)}"
    assert "UE01_AGENTS_HOME" in stems
    assert "UE01_AGENTS_HOME_LIGHT" in stems
    assert "UE07_CHAT_AND_COMPOSER_LIGHT" in stems
    assert "UE15_SETTINGS_LIGHT" in stems
    assert build_verify_uri("UE01_AGENTS_HOME", "light") == "pocketagy://verify/UE01_AGENTS_HOME?appearance=light"
    ok, _, _, _ = validate_png_bytes(b"not-a-png")
    assert not ok
    fake_png = b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sII", 13, b"IHDR", 1080, 2400) + (b"\x00" * 16_000)
    ok2, w, h, _ = validate_png_bytes(fake_png)
    assert ok2 and w == 1080 and h == 2400
    print("android-emulator-screenshots.py --self-test PASSED")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Capture real Android KVM Emulator screenshots via adb.")
    parser.add_argument("--apk", type=Path, default=None, help="Optional APK to install before capturing.")
    parser.add_argument("--out-dir", type=Path, default=REPO_ROOT / "verification" / "output" / "android-emulator")
    parser.add_argument("--settle-sec", type=float, default=1.8)
    parser.add_argument("--record-video", type=Path, default=None)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    if not shutil.which("adb"):
        print("[ERROR] `adb` not found in PATH.", file=sys.stderr)
        return 1

    t0 = time.monotonic()
    _adb(["wait-for-device"], check=True, timeout=120)
    if args.apk and args.apk.is_file():
        print(f"=== Installing Debug APK: {args.apk} ===", flush=True)
        _adb(["install", "-r", "-g", str(args.apk)], check=True, timeout=120)

    device_model = _adb(["shell", "getprop", "ro.product.model"], check=False).stdout.strip() or "Android Emulator"
    api_level = _adb(["shell", "getprop", "ro.build.version.sdk"], check=False).stdout.strip() or "35"
    print(f"=== Capturing Real Android Emulator Screens ({device_model} · API {api_level}) ===", flush=True)

    plan = load_capture_plan()
    captured: list[dict[str, Any]] = []
    video_recorded = False

    try:
        configure_clean_emulator_chrome()
        for stem, scene_id, appearance in plan:
            launch_scene(scene_id, appearance, settle_sec=args.settle_sec)
            out_png = args.out_dir / f"{stem}.png"
            w, h = capture_screencap(out_png)
            captured.append(
                {
                    "stem": stem,
                    "sceneId": scene_id,
                    "appearance": appearance,
                    "width": w,
                    "height": h,
                    "bytes": out_png.stat().st_size,
                }
            )
            print(f"  [CAPTURED] {stem} ({w}x{h}, {out_png.stat().st_size:,} B)", flush=True)

        if args.record_video:
            print(f"=== Recording Real Android Emulator Walkthrough Video -> {args.record_video} ===", flush=True)
            video_recorded = record_walkthrough_video(args.record_video)
            print(f"  [VIDEO] recorded={video_recorded}", flush=True)
    finally:
        exit_demo_mode()

    manifest = {
        "deviceModel": device_model,
        "apiLevel": api_level,
        "packageName": APP_PACKAGE,
        "capturedCount": len(captured),
        "videoRecorded": video_recorded,
        "elapsedSec": round(time.monotonic() - t0, 2),
        "screens": captured,
    }
    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "android_emulator_manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(f"[PASS] Captured {len(captured)} real Android Emulator screenshot(s) in {manifest['elapsedSec']}s.", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
