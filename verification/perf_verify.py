#!/usr/bin/env python3
"""PocketAntigravity End-to-End Performance Verification & Release Acceptance Runner.

Designed to stay opt-in (zero normal PR CI overhead) while giving developers and release
pipelines a single command for deterministic KMP/Android/iOS/device performance checks:

  ./scripts/verify.py --suite perf                        # Fast CI/local baseline (KMP + Android JVM + Static)
  python3 verification/perf_verify.py --mode ci           # Same, with optional --only / --strict / --report-out
  python3 verification/perf_verify.py --mode device       # Auto-detect plugged-in physical iPhone / Android & run E2E perf
  python3 verification/perf_verify.py --self-test         # Deterministic parser & budget schema self-test
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import time
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Optional

REPO_ROOT = Path(__file__).resolve().parent.parent
BUDGETS_PATH = REPO_ROOT / "specs" / "perf-budgets.json"
DEFAULT_REPORT_PATH = REPO_ROOT / "verification" / "output" / "perf" / "perf-report.json"

ANDROID_PACKAGE = "com.thousandtimes.pocketagy"
ANDROID_MAIN_ACTIVITY = "dev.antigravity.android.MainActivity"

PERF_METRIC_PREFIX = "PERF_METRIC "


@dataclass
class MetricEvaluation:
    suite: str
    scenario: str
    metric: str
    value: float
    unit: str
    target: Optional[float] = None
    fail_threshold: Optional[float] = None
    status: str = "INFO"  # PASS | WARN | FAIL | INFO
    detail: str = ""


@dataclass
class SectionReport:
    name: str
    status: str  # passed | warn | failed | skipped
    duration_ms: int
    summary: str
    metrics: list[MetricEvaluation] = field(default_factory=list)
    notes: list[str] = field(default_factory=list)


def load_budgets(path: Path = BUDGETS_PATH) -> dict[str, Any]:
    with path.open("r", encoding="utf-8") as fh:
        data = json.load(fh)
    if not isinstance(data, dict) or "budgets" not in data or "scenarios" not in data:
        raise ValueError(f"Invalid perf-budgets.json schema at {path}")
    return data


def parse_perf_metric_lines(output: str) -> list[dict[str, Any]]:
    records: list[dict[str, Any]] = []
    for raw_line in output.splitlines():
        idx = raw_line.find(PERF_METRIC_PREFIX)
        if idx < 0:
            continue
        payload_str = raw_line[idx + len(PERF_METRIC_PREFIX) :].strip()
        try:
            obj = json.loads(payload_str)
            if isinstance(obj, dict) and "metric" in obj and "value" in obj:
                records.append(obj)
        except json.JSONDecodeError:
            continue
    return records


def evaluate_metric(
    record: dict[str, Any],
    budget_group: dict[str, Any],
    *,
    strict: bool = False,
) -> MetricEvaluation:
    metric_name = str(record["metric"])
    value = float(record["value"])
    unit = str(record.get("unit") or "")
    scenario = str(record.get("scenario") or "")
    suite = str(record.get("suite") or "")
    spec = budget_group.get(metric_name)

    if not isinstance(spec, dict):
        return MetricEvaluation(
            suite=suite,
            scenario=scenario,
            metric=metric_name,
            value=value,
            unit=unit,
            status="INFO",
            detail="Observed baseline metric (no explicit threshold)",
        )

    target = float(spec["target"]) if "target" in spec else None
    fail_thr = float(spec["fail"]) if "fail" in spec else None
    baseline_max = float(spec["baselineMax"]) if "baselineMax" in spec else None
    effective_unit = str(spec.get("unit") or unit)
    effective_scenario = str(spec.get("scenario") or scenario)

    if fail_thr is not None and value > fail_thr:
        status = "FAIL"
        detail = f"Exceeded hard ceiling ({value:.2f}{effective_unit} > {fail_thr:.2f}{effective_unit})"
    elif baseline_max is not None and value > baseline_max:
        status = "FAIL"
        detail = f"Regressed above v0 baseline cap ({value:.2f} > {baseline_max:.2f})"
    elif target is not None and value > target:
        status = "FAIL" if strict else "WARN"
        detail = (
            f"Above SLO target ({value:.2f}{effective_unit} > {target:.2f}{effective_unit}; "
            f"{'strict fail' if strict else 'tracked v0 gap'})"
        )
    else:
        status = "PASS"
        detail = f"Within target ({value:.2f}{effective_unit} <= {target:.2f}{effective_unit})" if target is not None else "OK"

    return MetricEvaluation(
        suite=suite,
        scenario=effective_scenario,
        metric=metric_name,
        value=round(value, 3),
        unit=effective_unit,
        target=target,
        fail_threshold=fail_thr if fail_thr is not None else baseline_max,
        status=status,
        detail=detail,
    )


def parse_am_start_total_time_ms(output: str) -> Optional[float]:
    m = re.search(r"TotalTime:\s*(\d+)", output)
    if m:
        return float(m.group(1))
    m2 = re.search(r"WaitTime:\s*(\d+)", output)
    return float(m2.group(1)) if m2 else None


def parse_gfxinfo_summary(output: str) -> dict[str, float]:
    stats: dict[str, float] = {}
    m_total = re.search(r"Total frames rendered:\s*(\d+)", output)
    if m_total:
        stats["totalFrames"] = float(m_total.group(1))
    m_janky = re.search(r"Janky frames:\s*(\d+)\s*\(([\d.]+)%\)", output)
    if m_janky:
        stats["jankyFrames"] = float(m_janky.group(1))
        stats["jankyFramesPercent"] = float(m_janky.group(2))
    m_p95 = re.search(r"95th percentile:\s*([\d.]+)ms", output)
    if m_p95:
        stats["frameTimeP95Ms"] = float(m_p95.group(1))
    m_frozen = re.search(r"Number High input latency:\s*(\d+)", output)
    if m_frozen:
        stats["highInputLatencyCount"] = float(m_frozen.group(1))
    return stats


def _run_cmd(cmd: list[str], *, env: Optional[dict[str, str]] = None, timeout: int = 900) -> tuple[int, str]:
    merged_env = os.environ.copy()
    if env:
        merged_env.update(env)
    proc = subprocess.run(
        cmd,
        cwd=str(REPO_ROOT),
        env=merged_env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=timeout,
    )
    return proc.returncode, proc.stdout or ""


def _has_android_sdk() -> bool:
    for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(key) or ""
        if val and Path(val).is_dir():
            return True
    local_props = REPO_ROOT / "local.properties"
    if local_props.exists():
        for line in local_props.read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.strip().startswith("sdk.dir="):
                sdk_val = line.split("=", 1)[1].strip().replace("\\:", ":").replace("\\\\", "\\")
                if sdk_val and Path(sdk_val).is_dir():
                    return True
    return False


def _find_adb() -> Optional[str]:
    direct = shutil.which("adb")
    if direct:
        return direct
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(env_key) or ""
        if root:
            candidate = Path(root) / "platform-tools" / "adb"
            if candidate.is_file():
                return str(candidate)
    mac_default = Path.home() / "Library" / "Android" / "sdk" / "platform-tools" / "adb"
    return str(mac_default) if mac_default.is_file() else None


def run_static_perf_audit(budgets: dict[str, Any], *, strict: bool) -> SectionReport:
    """Fast static hygiene audit tracking known cross-platform perf hotspots & invariants."""
    t0 = time.monotonic()
    notes: list[str] = []
    metrics: list[MetricEvaluation] = []

    ios_signpost = REPO_ROOT / "apps" / "ios" / "SharedUI" / "DesignSystem" / "AntigravityPerfSignpost.swift"
    android_trace = (
        REPO_ROOT
        / "apps"
        / "android"
        / "core-platform"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "core"
        / "platform"
        / "AntigravityPerfTrace.kt"
    )
    main_activity = (
        REPO_ROOT
        / "apps"
        / "android"
        / "app"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "MainActivity.kt"
    )

    missing_files = [
        str(p.relative_to(REPO_ROOT))
        for p in (ios_signpost, android_trace, main_activity, BUDGETS_PATH)
        if not p.is_file()
    ]
    if missing_files:
        return SectionReport(
            name="static",
            status="failed",
            duration_ms=int((time.monotonic() - t0) * 1000),
            summary=f"Missing required perf foundation files: {', '.join(missing_files)}",
        )

    # Check extension safety: AntigravityPerfSignpost must never import UIKit or call UIApplication.shared
    signpost_src = ios_signpost.read_text(encoding="utf-8")
    if "import UIKit" in signpost_src or "UIApplication.shared" in signpost_src:
        return SectionReport(
            name="static",
            status="failed",
            duration_ms=int((time.monotonic() - t0) * 1000),
            summary="AntigravityPerfSignpost violates extension safety (UIKit / UIApplication.shared)",
        )

    # Check Android reportFullyDrawn() is wired in MainActivity
    main_act_src = main_activity.read_text(encoding="utf-8")
    if "reportFullyDrawn()" not in main_act_src:
        return SectionReport(
            name="static",
            status="failed",
            duration_ms=int((time.monotonic() - t0) * 1000),
            summary="MainActivity is missing reportFullyDrawn() startup telemetry hook",
        )

    # Deterministic static perf anti-pattern checks (run in <10ms; catch regressions immediately)
    kmp_md = (
        REPO_ROOT
        / "shared"
        / "core-markdown"
        / "src"
        / "commonMain"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "shared"
        / "markdown"
        / "AntigravityMarkdownParser.kt"
    )
    inline_regex_count = 0
    if kmp_md.is_file():
        for raw_line in kmp_md.read_text(encoding="utf-8").splitlines():
            stripped = raw_line.strip()
            if re.search(r"\bRegex\(", stripped) and not stripped.startswith("private val "):
                inline_regex_count += 1
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S6",
            metric="kmpMarkdownInlineRegexSites",
            value=float(inline_regex_count),
            unit="count",
            target=0.0,
            status="PASS" if inline_regex_count == 0 else "FAIL",
            detail="Inline Regex(...) allocations inside AntigravityMarkdownParser.kt methods must be precompiled as private val constants",
        )
    )

    swift_md = (
        REPO_ROOT
        / "apps"
        / "ios"
        / "Packages"
        / "AntigravityData"
        / "Sources"
        / "AntigravityData"
        / "Models"
        / "AntigravityMarkdownParser.swift"
    )
    swift_inline_regex_count = 0
    if swift_md.is_file():
        for raw_line in swift_md.read_text(encoding="utf-8").splitlines():
            stripped = raw_line.strip()
            if "NSRegularExpression(" in stripped and not stripped.startswith("private static let "):
                swift_inline_regex_count += 1
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S6",
            metric="swiftMarkdownInlineRegexSites",
            value=float(swift_inline_regex_count),
            unit="count",
            target=0.0,
            status="PASS" if swift_inline_regex_count == 0 else "FAIL",
            detail="Inline NSRegularExpression(...) allocations inside AntigravityMarkdownParser.swift methods must be static constants",
        )
    )

    android_app_file = (
        REPO_ROOT
        / "apps"
        / "android"
        / "app"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "AntigravityApplication.kt"
    )
    sync_app_init = 1 if (android_app_file.is_file() and "AppGraph.init(this)" in android_app_file.read_text(encoding="utf-8")) else 0
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S1",
            metric="androidStartupSyncAppGraphInit",
            value=float(sync_app_init),
            unit="count",
            target=0.0,
            status="PASS" if sync_app_init == 0 else "FAIL",
            detail="AntigravityApplication.onCreate must use AppGraph.prewarmAsync instead of main-thread AppGraph.init",
        )
    )

    android_sheets_file = (
        REPO_ROOT
        / "apps"
        / "android"
        / "core-ui"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "core"
        / "ui"
        / "components"
        / "AntigravityMaterialSheets.kt"
    )
    sheet_layout_offset = 1 if (android_sheets_file.is_file() and ".offset {" in android_sheets_file.read_text(encoding="utf-8")) else 0
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S5",
            metric="androidSheetLayoutDragOffset",
            value=float(sheet_layout_offset),
            unit="count",
            target=0.0,
            status="PASS" if sheet_layout_offset == 0 else "FAIL",
            detail="AntigravityMaterialSheetContainer drag must use graphicsLayer { translationY } instead of layout-phase .offset",
        )
    )

    android_root_file = (
        REPO_ROOT
        / "apps"
        / "android"
        / "app"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "ui"
        / "AntigravityAppRoot.kt"
    )
    missing_route_transition = 0 if (android_root_file.is_file() and "AntigravityMotion.routeTransition" in android_root_file.read_text(encoding="utf-8")) else 1
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S4",
            metric="androidMissingRouteTransition",
            value=float(missing_route_transition),
            unit="count",
            target=0.0,
            status="PASS" if missing_route_transition == 0 else "FAIL",
            detail="AntigravityAppRoot must wire AntigravityMotion.routeTransition via AnimatedContent",
        )
    )

    ios_home_file = (
        REPO_ROOT
        / "apps"
        / "ios"
        / "App"
        / "ViewControllers"
        / "Home"
        / "AgentsHomeViewController.swift"
    )
    ios_home_src = ios_home_file.read_text(encoding="utf-8") if ios_home_file.is_file() else ""
    ios_per_row_viewport_scroll = 1 if (
        "stickyTracker.updateEntryFrame(" in ios_home_src
        or "onScrollGeometryChange" not in ios_home_src
    ) else 0
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S3",
            metric="iosDrawerPerRowViewportScrollObserver",
            value=float(ios_per_row_viewport_scroll),
            unit="count",
            target=0.0,
            status="PASS" if ios_per_row_viewport_scroll == 0 else "FAIL",
            detail="iOS drawer must use single onScrollGeometryChange + static content-space boundary frames (never per-row viewport onGeometryChange)",
        )
    )

    android_home_file = (
        REPO_ROOT
        / "apps"
        / "android"
        / "app"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "ui"
        / "home"
        / "AgentsHomeScreen.kt"
    )
    android_home_src = android_home_file.read_text(encoding="utf-8") if android_home_file.is_file() else ""
    android_drawer_scroll_antipatterns = 0
    if "cachedSectionHeaderHeightsPx = sectionHeaderHeightsPx.toMap()" in android_home_src:
        android_drawer_scroll_antipatterns += 1
    if ".offset { IntOffset(0, stickyState.tier1OffsetYPx)" in android_home_src:
        android_drawer_scroll_antipatterns += 1
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S3",
            metric="androidDrawerScrollAntiPatterns",
            value=float(android_drawer_scroll_antipatterns),
            unit="count",
            target=0.0,
            status="PASS" if android_drawer_scroll_antipatterns == 0 else "FAIL",
            detail="Android DrawerStickyHeaderOverlay must avoid per-scroll .toMap() copies and layout-phase .offset push-out",
        )
    )

    ios_voice = REPO_ROOT / "apps" / "ios" / "App" / "Views" / "Composer" / "ChatComposerView.swift"
    android_voice = (
        REPO_ROOT
        / "apps"
        / "android"
        / "app"
        / "src"
        / "main"
        / "kotlin"
        / "dev"
        / "antigravity"
        / "android"
        / "ui"
        / "chat"
        / "VoiceRecordingToolbar.kt"
    )
    blur_count = 0
    if ios_voice.is_file():
        blur_count += len(re.findall(r"\.blur\(radius:", ios_voice.read_text(encoding="utf-8")))
    if android_voice.is_file():
        blur_count += len(re.findall(r"\.blur\(", android_voice.read_text(encoding="utf-8")))
    metrics.append(
        MetricEvaluation(
            suite="static",
            scenario="S2",
            metric="voiceToolbarDynamicBlurPasses",
            value=float(blur_count),
            unit="count",
            target=0.0,
            status="PASS" if blur_count == 0 else ("FAIL" if strict else "WARN"),
            detail="Tracked hotspot: simultaneous dynamic blur passes across iOS/Android voice toolbars",
        )
    )

    has_fail = any(m.status == "FAIL" for m in metrics)
    has_warn = any(m.status == "WARN" for m in metrics)
    return SectionReport(
        name="static",
        status="failed" if has_fail else ("warn" if has_warn else "passed"),
        duration_ms=int((time.monotonic() - t0) * 1000),
        summary=(
            f"Perf contracts valid (extension-safe signpost + reportFullyDrawn); "
            f"tracked hotspots: regex={inline_regex_count}, voiceBlur={blur_count}"
        ),
        metrics=metrics,
        notes=notes,
    )


def run_kmp_benchmarks(budgets: dict[str, Any], *, strict: bool) -> SectionReport:
    t0 = time.monotonic()
    if not (REPO_ROOT / "gradlew").is_file() or shutil.which("java") is None:
        return SectionReport(
            name="kmp",
            status="skipped",
            duration_ms=0,
            summary="Java/Gradle not available",
        )

    cmd = [
        "./gradlew",
        ":shared:core-domain:jvmTest",
        "--tests",
        "dev.antigravity.shared.domain.KmpCorePerformanceBenchmarkTest",
        "--rerun-tasks",
        "-Dpocketagy.perf.run=true",
        *(["-Dpocketagy.perf.strict=true"] if strict else []),
        "--info",
        "--no-daemon",
    ]
    rc, out = _run_cmd(cmd, timeout=600)
    duration_ms = int((time.monotonic() - t0) * 1000)
    records = parse_perf_metric_lines(out)
    kmp_budgets = budgets["budgets"].get("kmp", {})
    evals = [evaluate_metric(rec, kmp_budgets, strict=strict) for rec in records]

    if rc != 0:
        tail = [line.strip() for line in out.splitlines() if line.strip()][-12:]
        return SectionReport(
            name="kmp",
            status="failed",
            duration_ms=duration_ms,
            summary=f"KMP benchmark Gradle task failed (exit {rc})",
            metrics=evals,
            notes=tail,
        )

    has_fail = any(m.status == "FAIL" for m in evals)
    has_warn = any(m.status == "WARN" for m in evals)
    status = "failed" if has_fail else ("warn" if has_warn else "passed")
    return SectionReport(
        name="kmp",
        status=status,
        duration_ms=duration_ms,
        summary=f"Collected {len(evals)} KMP micro-benchmark metrics",
        metrics=evals,
    )


def run_android_jvm_perf(budgets: dict[str, Any], *, strict: bool) -> SectionReport:
    t0 = time.monotonic()
    if not (REPO_ROOT / "gradlew").is_file() or shutil.which("java") is None or not _has_android_sdk():
        return SectionReport(
            name="android-jvm",
            status="skipped",
            duration_ms=0,
            summary="Android SDK or Java/Gradle not available",
        )

    cmd = [
        "./gradlew",
        ":apps:android:app:testDebugUnitTest",
        "--tests",
        "dev.antigravity.android.AndroidPerfRegressionTest",
        "--rerun-tasks",
        "-Dpocketagy.perf.run=true",
        *(["-Dpocketagy.perf.strict=true"] if strict else []),
        "--info",
        "--no-daemon",
    ]
    rc, out = _run_cmd(cmd, timeout=600)
    duration_ms = int((time.monotonic() - t0) * 1000)
    records = parse_perf_metric_lines(out)
    android_budgets = budgets["budgets"].get("androidJvm", {})
    evals = [evaluate_metric(rec, android_budgets, strict=strict) for rec in records]

    if rc != 0:
        tail = [line.strip() for line in out.splitlines() if line.strip()][-12:]
        return SectionReport(
            name="android-jvm",
            status="failed",
            duration_ms=duration_ms,
            summary=f"Android JVM perf regression test failed (exit {rc})",
            metrics=evals,
            notes=tail,
        )

    has_fail = any(m.status == "FAIL" for m in evals)
    has_warn = any(m.status == "WARN" for m in evals)
    status = "failed" if has_fail else ("warn" if has_warn else "passed")
    return SectionReport(
        name="android-jvm",
        status=status,
        duration_ms=duration_ms,
        summary=f"Collected {len(evals)} Android JVM perf metrics",
        metrics=evals,
    )


def detect_connected_ios_devices() -> list[dict[str, str]]:
    if platform.system() != "Darwin" or shutil.which("xcrun") is None:
        return []
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as tmp:
        tmp_path = Path(tmp.name)
    try:
        rc, _ = _run_cmd(["xcrun", "devicectl", "list", "devices", "--timeout", "5", "--json-output", str(tmp_path)], timeout=20)
        if rc != 0 or not tmp_path.exists():
            return []
        payload = json.loads(tmp_path.read_text(encoding="utf-8"))
        devices = []
        for dev in payload.get("result", {}).get("devices", []) or []:
            hw = dev.get("hardwareProperties") or {}
            conn = dev.get("connectionProperties") or {}
            props = dev.get("deviceProperties") or {}
            if hw.get("reality") != "physical":
                continue
            udid = str(hw.get("udid") or dev.get("identifier") or "")
            state = str(conn.get("tunnelState") or conn.get("pairingState") or "unknown")
            devices.append(
                {
                    "name": str(props.get("name") or hw.get("marketingName") or "iPhone"),
                    "udid": udid,
                    "model": str(hw.get("marketingName") or hw.get("productType") or ""),
                    "state": state,
                }
            )
        return devices
    except Exception:
        return []
    finally:
        tmp_path.unlink(missing_ok=True)


def detect_connected_android_devices() -> list[str]:
    adb = _find_adb()
    if not adb:
        return []
    rc, out = _run_cmd([adb, "devices"], timeout=15)
    if rc != 0:
        return []
    serials: list[str] = []
    for line in out.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            serials.append(parts[0])
    return serials


def run_ios_device_or_sim_perf(*, physical: bool, iterations: int) -> SectionReport:
    t0 = time.monotonic()
    name = "ios-device" if physical else "ios-sim"
    if platform.system() != "Darwin" or shutil.which("xcodebuild") is None:
        return SectionReport(name=name, status="skipped", duration_ms=0, summary="macOS/xcodebuild unavailable")

    destination: Optional[str] = None
    extra_notes: list[str] = []
    if physical:
        devices = detect_connected_ios_devices()
        connected = [d for d in devices if d.get("state") in ("connected", "available")]
        if not connected:
            seen = ", ".join(f"{d['name']} ({d['state']})" for d in devices) or "none"
            return SectionReport(
                name=name,
                status="skipped",
                duration_ms=int((time.monotonic() - t0) * 1000),
                summary=f"No connected physical iPhone available (detected: {seen})",
                notes=[
                    "Connect your unlocked iPhone via USB or same Wi-Fi, then rerun: "
                    "python3 verification/perf_verify.py --mode device --only ios-device"
                ],
            )
        target = connected[0]
        destination = f"platform=iOS,id={target['udid']}"
        extra_notes.append(f"Target physical iPhone: {target['name']} ({target['model']})")
    else:
        rc, sim_out = _run_cmd(["xcrun", "simctl", "list", "devices", "available", "-j"], timeout=30)
        if rc != 0:
            return SectionReport(name=name, status="skipped", duration_ms=0, summary="CoreSimulator unavailable")
        sim_data = json.loads(sim_out)
        for runtime in sorted(sim_data.get("devices", {}).keys(), reverse=True):
            if "iOS" not in runtime:
                continue
            for dev in sim_data["devices"][runtime]:
                if dev.get("isAvailable") and "iPhone" in dev.get("name", ""):
                    destination = f"platform=iOS Simulator,id={dev['udid']}"
                    extra_notes.append(f"Target Simulator: {dev['name']} ({dev['udid']})")
                    break
            if destination:
                break
        if not destination:
            return SectionReport(name=name, status="skipped", duration_ms=0, summary="No available iPhone Simulator")

    xcresult = REPO_ROOT / "verification" / "output" / "perf" / f"{name}.xcresult"
    xcresult.parent.mkdir(parents=True, exist_ok=True)
    shutil.rmtree(xcresult, ignore_errors=True)

    cmd = [
        "xcodebuild",
        "test",
        "-project",
        "PocketAntigravity.xcodeproj",
        "-scheme",
        "PocketAGY",
        "-destination",
        destination,
        "-only-testing:PocketAGYUITests/AntigravityPerformanceUITests",
        "-resultBundlePath",
        str(xcresult),
    ]
    if not physical:
        cmd.extend(["CODE_SIGN_IDENTITY=-", "CODE_SIGNING_REQUIRED=NO", "AD_HOC_CODE_SIGNING_ALLOWED=YES"])

    rc, out = _run_cmd(
        cmd,
        env={
            "TEST_RUNNER_ANTIGRAVITY_RUN_PERF_TESTS": "1",
            "ANTIGRAVITY_RUN_PERF_TESTS": "1",
            "TEST_RUNNER_ANTIGRAVITY_PERF_ITERATIONS": str(iterations),
            "ANTIGRAVITY_PERF_ITERATIONS": str(iterations),
        },
        timeout=1800,
    )
    duration_ms = int((time.monotonic() - t0) * 1000)
    if rc != 0:
        tail = [line.strip() for line in out.splitlines() if line.strip()][-15:]
        return SectionReport(
            name=name,
            status="failed",
            duration_ms=duration_ms,
            summary=f"XCUITest performance suite failed (exit {rc})",
            notes=extra_notes + tail,
        )
    extra_notes.append(f"Result bundle saved to {xcresult.relative_to(REPO_ROOT)}")
    return SectionReport(
        name=name,
        status="passed",
        duration_ms=duration_ms,
        summary=f"AntigravityPerformanceUITests passed ({iterations} iterations)",
        notes=extra_notes,
    )


def run_android_device_perf(budgets: dict[str, Any], *, strict: bool, iterations: int) -> SectionReport:
    t0 = time.monotonic()
    adb = _find_adb()
    devices = detect_connected_android_devices()
    if not adb or not devices:
        return SectionReport(
            name="android-device",
            status="skipped",
            duration_ms=int((time.monotonic() - t0) * 1000),
            summary="No connected Android device/emulator via adb",
            notes=[
                "Connect an Android device with USB debugging enabled (adb devices), install Release APK, "
                "and rerun: python3 verification/perf_verify.py --mode device --only android-device"
            ],
        )

    serial = devices[0]
    # Ensure animations are ENABLED (1.0) so gfxinfo framestats measures real animation jank!
    for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        _run_cmd([adb, "-s", serial, "shell", "settings", "put", "global", setting, "1.0"], timeout=15)

    cold_times: list[float] = []
    for _ in range(iterations):
        _run_cmd([adb, "-s", serial, "shell", "am", "force-stop", ANDROID_PACKAGE], timeout=15)
        time.sleep(0.6)
        rc, start_out = _run_cmd(
            [
                adb,
                "-s",
                serial,
                "shell",
                "am",
                "start",
                "-W",
                "-a",
                "android.intent.action.VIEW",
                "-d",
                "pocketagy://verify/agents-home",
                f"{ANDROID_PACKAGE}/{ANDROID_MAIN_ACTIVITY}",
            ],
            timeout=30,
        )
        if rc == 0:
            ms = parse_am_start_total_time_ms(start_out)
            if ms is not None:
                cold_times.append(ms)
        time.sleep(1.0)

    # Reset gfxinfo, exercise drawer edge swipe + sheet gestures, collect framestats
    _run_cmd([adb, "-s", serial, "shell", "dumpsys", "gfxinfo", ANDROID_PACKAGE, "reset"], timeout=15)
    for _ in range(3):
        _run_cmd([adb, "-s", serial, "shell", "input", "swipe", "25", "900", "850", "900", "220"], timeout=15)
        time.sleep(0.5)
        _run_cmd([adb, "-s", serial, "shell", "input", "swipe", "820", "900", "60", "900", "220"], timeout=15)
        time.sleep(0.5)
    _, gfx_out = _run_cmd([adb, "-s", serial, "shell", "dumpsys", "gfxinfo", ANDROID_PACKAGE, "framestats"], timeout=20)
    gfx_stats = parse_gfxinfo_summary(gfx_out)

    device_budgets = budgets["budgets"].get("androidDeviceRelease", {})
    evals: list[MetricEvaluation] = []
    if cold_times:
        cold_sorted = sorted(cold_times)
        p50 = cold_sorted[len(cold_sorted) // 2]
        evals.append(
            evaluate_metric(
                {"suite": "android-device", "scenario": "S1", "metric": "coldLaunchTtidP50Ms", "value": p50, "unit": "ms"},
                device_budgets,
                strict=strict,
            )
        )
    if "jankyFramesPercent" in gfx_stats:
        evals.append(
            evaluate_metric(
                {
                    "suite": "android-device",
                    "scenario": "S3",
                    "metric": "jankyFramesPercent",
                    "value": gfx_stats["jankyFramesPercent"],
                    "unit": "%",
                },
                device_budgets,
                strict=strict,
            )
        )

    has_fail = any(m.status == "FAIL" for m in evals)
    has_warn = any(m.status == "WARN" for m in evals)
    return SectionReport(
        name="android-device",
        status="failed" if has_fail else ("warn" if has_warn else "passed"),
        duration_ms=int((time.monotonic() - t0) * 1000),
        summary=f"Measured {len(evals)} real-device metrics on {serial}",
        metrics=evals,
        notes=[f"Device serial: {serial}", f"Cold launch samples (ms): {cold_times}"],
    )


def run_self_test() -> int:
    budgets = load_budgets()
    assert len(budgets["scenarios"]) == 7, "Expected 7 core E2E perf scenarios (S1–S7)"
    assert budgets["gatePolicy"]["prCiEnforced"] is False
    assert budgets["gatePolicy"]["releaseEnforced"] is True

    sample_log = (
        'noise line\n'
        'PERF_METRIC {"suite":"kmp","scenario":"S7","metric":"protobufDecode605StepsP95Ms","value":12.4,"unit":"ms"}\n'
        'PERF_METRIC {"suite":"kmp","scenario":"S6","metric":"markdownParse20KbP95Ms","value":18.5,"unit":"ms"}\n'
    )
    parsed = parse_perf_metric_lines(sample_log)
    assert len(parsed) == 2
    ev_pass = evaluate_metric(parsed[0], budgets["budgets"]["kmp"], strict=True)
    assert ev_pass.status == "PASS", ev_pass
    ev_warn = evaluate_metric(parsed[1], budgets["budgets"]["kmp"], strict=False)
    assert ev_warn.status == "WARN", ev_warn
    ev_strict_fail = evaluate_metric(parsed[1], budgets["budgets"]["kmp"], strict=True)
    assert ev_strict_fail.status == "FAIL", ev_strict_fail

    assert parse_am_start_total_time_ms("Status: ok\nTotalTime: 412\nWaitTime: 415\n") == 412.0
    gfx = parse_gfxinfo_summary(
        "Total frames rendered: 120\nJanky frames: 3 (2.50%)\n95th percentile: 14ms\n"
    )
    assert gfx["totalFrames"] == 120.0 and gfx["jankyFramesPercent"] == 2.5 and gfx["frameTimeP95Ms"] == 14.0

    static_rep = run_static_perf_audit(budgets, strict=False)
    assert static_rep.status == "passed", f"Static perf audit detected regression: {static_rep}"
    print("perf_verify.py --self-test PASSED")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="verification/perf_verify.py",
        description="PocketAntigravity End-to-End Performance Verification & Release Acceptance Runner.",
    )
    parser.add_argument(
        "--mode",
        choices=("ci", "device"),
        default="ci",
        help="Execution profile: 'ci' (KMP + Android JVM + static) or 'device' (physical iPhone / Android + static).",
    )
    parser.add_argument(
        "--only",
        default=None,
        help="Comma-separated sections: static,kmp,android-jvm,ios-sim,ios-device,android-device",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Fail when metrics exceed SLO targets (default warns on tracked v0 gaps and only fails catastrophic ceilings).",
    )
    parser.add_argument(
        "--iterations",
        type=int,
        default=3,
        help="Iteration count for iOS/Android device/simulator UI perf runs (default: 3).",
    )
    parser.add_argument(
        "--report-out",
        default=str(DEFAULT_REPORT_PATH),
        help="Path to write JSON performance report.",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Print final JSON report to stdout.",
    )
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="Run fast deterministic self-tests and exit.",
    )
    return parser


def main(argv: Optional[list[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.self_test:
        return run_self_test()

    budgets = load_budgets()
    if args.only:
        sections = [s.strip().lower() for s in args.only.split(",") if s.strip()]
    elif args.mode == "device":
        sections = ["static", "ios-device", "android-device"]
    else:
        sections = ["static", "kmp", "android-jvm"]

    reports: list[SectionReport] = []
    t0 = time.monotonic()
    for sec in sections:
        if sec == "static":
            reports.append(run_static_perf_audit(budgets, strict=args.strict))
        elif sec == "kmp":
            reports.append(run_kmp_benchmarks(budgets, strict=args.strict))
        elif sec == "android-jvm":
            reports.append(run_android_jvm_perf(budgets, strict=args.strict))
        elif sec == "ios-sim":
            reports.append(run_ios_device_or_sim_perf(physical=False, iterations=args.iterations))
        elif sec == "ios-device":
            reports.append(run_ios_device_or_sim_perf(physical=True, iterations=args.iterations))
        elif sec == "android-device":
            reports.append(run_android_device_perf(budgets, strict=args.strict, iterations=args.iterations))
        else:
            print(f"Unknown perf section: {sec}", file=sys.stderr)
            return 2

    total_ms = int((time.monotonic() - t0) * 1000)
    failed = [r.name for r in reports if r.status == "failed"]
    payload = {
        "ok": len(failed) == 0,
        "mode": args.mode,
        "strict": args.strict,
        "platform": platform.system(),
        "duration_ms": total_ms,
        "failed_sections": failed,
        "sections": [asdict(r) for r in reports],
    }

    report_path = Path(args.report_out)
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")

    if args.json:
        print(json.dumps(payload, indent=2))
    else:
        print(f"[perf] mode={args.mode} strict={args.strict} sections={','.join(sections)}")
        for rep in reports:
            badge = rep.status.upper()
            print(f"  [{badge:<7}] {rep.name:<14} ({rep.duration_ms}ms)  {rep.summary}")
            for m in rep.metrics:
                thr = f" (target <= {m.target}{m.unit})" if m.target is not None else ""
                print(f"             - [{m.status:<4}] [{m.scenario}] {m.metric}: {m.value}{m.unit}{thr}")
            for note in rep.notes:
                print(f"             | {note}")
        print(f"[perf] {'PASSED' if payload['ok'] else 'FAILED'} in {total_ms}ms -> {report_path}")

    return 0 if payload["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
