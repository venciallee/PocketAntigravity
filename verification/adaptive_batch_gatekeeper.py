#!/usr/bin/env python3
"""Adaptive Batch E2E Gatekeeper (`verification/adaptive_batch_gatekeeper.py`).

Decides whether scheduled Batch E2E on `main` should execute based on:
  1. Volume of unverified runtime/code MRs merged since the last green E2E SHA.
  2. Elapsed time since the oldest unverified code MR (freshness SLA).
  3. Zero-waste guards: skips when 0 code MRs changed (e.g., idle or pure docs),
     or when `HEAD` already failed and awaits a fix commit.
  4. Mandatory full override on releases (`release/**`, tags `v*`/`release-*`,
     GitHub `release` events, or manual `workflow_dispatch`).

Emits a standard `e2e_impact_planner`-compatible JSON plan (`--plan-out`), a human-readable
batch summary Markdown (`--summary-out`), and GitHub Actions outputs (`--github-output`).
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from verification import e2e_impact_planner as planner  # noqa: E402

NON_RUNTIME_DOMAINS = {
    "docs-meta",
    "verification-output",
    "cr-agent",
    "helper-scripts",
}


@dataclass(frozen=True)
class BatchCommit:
    sha: str
    timestamp: int
    subject: str
    files: tuple[str, ...]


def is_runtime_impacting_file(path: str) -> bool:
    imp = planner.classify_file(path)
    return imp["domain"] not in NON_RUNTIME_DOMAINS


def _git_output(repo_root: Path, args: list[str]) -> str | None:
    try:
        return subprocess.check_output(
            ["git", *args],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            text=True,
        )
    except Exception:
        return None


def _is_valid_ancestor(repo_root: Path, candidate_sha: str, head_ref: str) -> bool:
    if not candidate_sha:
        return False
    res = subprocess.run(
        ["git", "merge-base", "--is-ancestor", candidate_sha, head_ref],
        cwd=repo_root,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return res.returncode == 0


def collect_commits_since(
    repo_root: Path,
    last_green_sha: str,
    head_ref: str = "HEAD",
) -> tuple[str, bool, list[BatchCommit]]:
    """Returns (head_sha, baseline_reachable, commits_newest_first)."""
    head_sha = (_git_output(repo_root, ["rev-parse", head_ref]) or "").strip()
    if not head_sha:
        return "", False, []

    if not last_green_sha or not _is_valid_ancestor(repo_root, last_green_sha, head_sha):
        return head_sha, False, []

    if last_green_sha == head_sha:
        return head_sha, True, []

    raw = _git_output(
        repo_root,
        ["log", "--first-parent", "--format=%H\x1f%ct\x1f%s", f"{last_green_sha}..{head_sha}"],
    )
    if raw is None:
        return head_sha, False, []

    commits: list[BatchCommit] = []
    for line in raw.splitlines():
        if not line.strip():
            continue
        parts = line.split("\x1f", 2)
        if len(parts) != 3:
            continue
        sha, ts_raw, subject = parts
        files_out = _git_output(
            repo_root,
            ["diff-tree", "--no-commit-id", "--name-only", "-r", "-m", "--first-parent", sha],
        ) or ""
        files = tuple(sorted({f.strip() for f in files_out.splitlines() if f.strip()}))
        commits.append(
            BatchCommit(
                sha=sha.strip(),
                timestamp=int(ts_raw.strip() or "0"),
                subject=subject.strip(),
                files=files,
            )
        )
    return head_sha, True, commits


def evaluate_batch_decision(
    *,
    head_sha: str,
    last_green_sha: str,
    last_failed_sha: str,
    baseline_reachable: bool,
    commits: list[BatchCommit],
    now_epoch: int,
    event_name: str = "schedule",
    ref: str = "refs/heads/main",
    dispatch_mode: str = "adaptive",
    burst_mr_threshold: int = 6,
    medium_mr_threshold: int = 3,
    medium_age_hours: float = 6.0,
    low_age_hours: float = 20.0,
) -> dict[str, Any]:
    """Pure decision engine for Adaptive Batch E2E & Release Full E2E."""
    ev = (event_name or "").strip().lower()
    dm = (dispatch_mode or "adaptive").strip().lower()
    ref_s = (ref or "").strip()

    is_release = (
        ev == "release"
        or dm == "release"
        or ref_s.startswith("refs/tags/v")
        or ref_s.startswith("refs/tags/release-")
        or ref_s.startswith("refs/tags/release/")
        or ref_s.startswith("refs/heads/release/")
    )
    force_batch = ev == "workflow_dispatch" and dm == "batch"

    all_changed_files = sorted({f for c in commits for f in c.files})
    code_commits = [c for c in commits if any(is_runtime_impacting_file(f) for f in c.files)]
    code_commit_count = len(code_commits)
    total_commit_count = len(commits)

    oldest_code_ts = min((c.timestamp for c in code_commits), default=0)
    oldest_code_age_hours = (
        max(0.0, (now_epoch - oldest_code_ts) / 3600.0) if oldest_code_ts > 0 else 0.0
    )

    should_run = False
    trigger_tier = "skip"
    reason = ""

    if is_release:
        should_run = True
        trigger_tier = "release"
        reason = f"Mandatory 100% Release Full E2E triggered (event={ev or 'manual'}, ref={ref_s or 'HEAD'})"
    elif force_batch:
        should_run = True
        trigger_tier = "manual-batch"
        reason = "Manual Batch E2E requested via workflow_dispatch (mode=batch)"
    elif last_failed_sha and head_sha and last_failed_sha == head_sha:
        should_run = False
        trigger_tier = "skip-awaiting-fix"
        reason = f"HEAD ({head_sha[:8]}) already failed Batch E2E and is tracked in regression issue; waiting for fix commit"
    elif not baseline_reachable:
        should_run = True
        trigger_tier = "initial-baseline"
        reason = "No reachable prior green Batch E2E baseline on main — running initial full baseline"
    elif code_commit_count == 0:
        should_run = False
        trigger_tier = "skip-no-code-changes"
        if total_commit_count == 0:
            reason = f"No new commits on main since last green E2E ({last_green_sha[:8]})"
        else:
            reason = f"{total_commit_count} commit(s) since {last_green_sha[:8]} are docs/CI-only (0 runtime code MRs)"
    elif code_commit_count >= burst_mr_threshold:
        should_run = True
        trigger_tier = "burst"
        reason = (
            f"High-velocity burst threshold reached ({code_commit_count} >= {burst_mr_threshold} "
            f"unverified code MRs since {last_green_sha[:8]})"
        )
    elif code_commit_count >= medium_mr_threshold and oldest_code_age_hours >= medium_age_hours:
        should_run = True
        trigger_tier = "medium"
        reason = (
            f"Medium batch threshold reached ({code_commit_count} >= {medium_mr_threshold} code MRs, "
            f"oldest {oldest_code_age_hours:.1f}h >= {medium_age_hours:.1f}h)"
        )
    elif oldest_code_age_hours >= low_age_hours:
        should_run = True
        trigger_tier = "daily-sla"
        reason = (
            f"Daily freshness SLA reached ({code_commit_count} code MR(s), "
            f"oldest {oldest_code_age_hours:.1f}h >= {low_age_hours:.1f}h)"
        )
    else:
        should_run = False
        trigger_tier = "defer-batching"
        reason = (
            f"Deferring to batch more MRs ({code_commit_count}/{burst_mr_threshold} code MR(s), "
            f"oldest {oldest_code_age_hours:.1f}h; next trigger at >={burst_mr_threshold} MRs, "
            f">={medium_mr_threshold} MRs after {medium_age_hours:.0f}h, or {low_age_hours:.0f}h SLA)"
        )

    # Build the concrete multi-platform E2E plan when running.
    if is_release or trigger_tier == "initial-baseline" or (force_batch and not all_changed_files):
        e2e_plan = planner.build_verification_plan(
            changed_files=all_changed_files,
            force_mode="release" if is_release else "full",
            event_name=event_name,
            ref=ref,
        )
        run_ios_e2e = True
        run_android_e2e = True
        run_kmp_ios_tests = True
        run_watchos_sim = True
        run_esdd_full = True
    elif should_run:
        # Platform-scoped union across all MRs in the batch; whenever a platform is touched,
        # run full E2E on that platform so subtle cross-PR interactions are always caught.
        scoped = planner.build_verification_plan(changed_files=all_changed_files, force_mode="auto")
        touches_shared_or_gradle = any(
            f.startswith(("shared/", "gradle/"))
            or f in {"settings.gradle.kts", "build.gradle.kts", "gradle.properties"}
            for f in all_changed_files
        )
        touches_ios_or_watch = (
            scoped["gates"]["needsMacOS"]
            or touches_shared_or_gradle
            or any(f.startswith(("apps/ios/", "tests/ios-ui/", "tests/watchos-ui/", "specs/watch/")) or f == "project.yml" for f in all_changed_files)
        )
        touches_watch = scoped["gates"]["runWatchOSSim"] or any(
            f.startswith(("apps/ios/Watch/", "apps/ios/WatchWidgets/", "tests/watchos-ui/", "specs/watch/"))
            for f in all_changed_files
        )
        touches_android = scoped["gates"]["needsAndroid"] or touches_shared_or_gradle

        run_ios_e2e = bool(touches_ios_or_watch)
        run_android_e2e = bool(touches_android)
        run_kmp_ios_tests = bool(touches_shared_or_gradle)
        run_watchos_sim = bool(touches_watch)
        run_esdd_full = True

        # Generate full iOS E2E plan when iOS is impacted (keeping watchOS scoped to watch changes)
        if run_ios_e2e:
            e2e_plan = planner.build_verification_plan(changed_files=all_changed_files, force_mode="full")
            e2e_plan["gates"]["runWatchOSSim"] = run_watchos_sim
        else:
            e2e_plan = scoped
    else:
        e2e_plan = planner.build_verification_plan(changed_files=[], force_mode="auto")
        run_ios_e2e = False
        run_android_e2e = False
        run_kmp_ios_tests = False
        run_watchos_sim = False
        run_esdd_full = False

    return {
        "shouldRun": should_run,
        "isRelease": is_release,
        "triggerTier": trigger_tier,
        "reason": reason,
        "headSha": head_sha,
        "lastGreenSha": last_green_sha if baseline_reachable else "",
        "lastFailedSha": last_failed_sha,
        "totalCommitCount": total_commit_count,
        "codeCommitCount": code_commit_count,
        "oldestCodeAgeHours": round(oldest_code_age_hours, 2),
        "lanes": {
            "runIosE2e": run_ios_e2e,
            "runAndroidE2e": run_android_e2e,
            "runKmpIosTests": run_kmp_ios_tests,
            "runWatchosSim": run_watchos_sim,
            "runEsddFull": run_esdd_full,
        },
        "commits": [
            {
                "sha": c.sha,
                "shortSha": c.sha[:8],
                "timestamp": c.timestamp,
                "subject": c.subject,
                "isRuntime": any(is_runtime_impacting_file(f) for f in c.files),
                "fileCount": len(c.files),
            }
            for c in commits
        ],
        "e2ePlan": e2e_plan,
    }


def render_batch_summary(decision: dict[str, Any]) -> str:
    icon = "🚀" if decision["isRelease"] else ("✅" if decision["shouldRun"] else "⏭️")
    verdict = "RUN" if decision["shouldRun"] else "SKIP / DEFER"
    lanes = decision["lanes"]
    base_label = decision["lastGreenSha"][:8] if decision["lastGreenSha"] else "(initial baseline)"

    lines = [
        f"## {icon} Adaptive Batch E2E Decision — `{verdict}` (`{decision['triggerTier']}`)",
        "",
        f"- **Reason**: {decision['reason']}",
        f"- **HEAD**: `{decision['headSha'][:8]}` | **Last Green E2E**: `{base_label}`",
        f"- **Unverified Commits Since Last Green**: `{decision['codeCommitCount']}` runtime code MR(s) (`{decision['totalCommitCount']}` total), oldest code MR age `{decision['oldestCodeAgeHours']}h`",
        "",
    ]

    if decision["shouldRun"]:
        lines.extend(
            [
                "### Scheduled E2E Lanes",
                "",
                "| Lane | Action |",
                "| :--- | :--- |",
                f"| Fast Gates + KMP JVM + Full ESDD Headless | ✅ RUN |",
                f"| iOS Simulator Full XCUITest + Live RPC + `iphoneos` Build | {'✅ RUN' if lanes['runIosE2e'] else '⏭️ SKIP (iOS untouched)'} |",
                f"| KMP iOS Simulator Tests + XCFramework (single macOS runner) | {'✅ RUN' if lanes['runKmpIosTests'] else '⏭️ SKIP (shared/ untouched)'} |",
                f"| Apple Watch Simulator E2E (W01–W08) | {'✅ RUN' if lanes['runWatchosSim'] else '⏭️ SKIP (Watch untouched)'} |",
                f"| Android KVM Emulator E2E + R8 Release APK/AAB + 16KB + Roborazzi | {'✅ RUN' if lanes['runAndroidE2e'] else '⏭️ SKIP (Android untouched)'} |",
                "",
            ]
        )

    commits = decision["commits"]
    if commits:
        lines.extend(
            [
                f"### MRs / Commits Included in Batch (`{len(commits)}`)",
                "",
            ]
        )
        for item in commits[:40]:
            tag = "code" if item["isRuntime"] else "docs/meta"
            lines.append(f"- `{item['shortSha']}` [{tag}] {item['subject']}")
        if len(commits) > 40:
            lines.append(f"- *...and {len(commits) - 40} more commits*")
        lines.append("")

    return "\n".join(lines)


def write_github_outputs(path: Path, decision: dict[str, Any]) -> None:
    lanes = decision["lanes"]
    kv = {
        "should_run": "true" if decision["shouldRun"] else "false",
        "is_release": "true" if decision["isRelease"] else "false",
        "trigger_tier": decision["triggerTier"],
        "head_sha": decision["headSha"],
        "last_green_sha": decision["lastGreenSha"],
        "code_commit_count": str(decision["codeCommitCount"]),
        "total_commit_count": str(decision["totalCommitCount"]),
        "run_ios_e2e": "true" if lanes["runIosE2e"] else "false",
        "run_android_e2e": "true" if lanes["runAndroidE2e"] else "false",
        "run_kmp_ios_tests": "true" if lanes["runKmpIosTests"] else "false",
        "run_watchos_sim": "true" if lanes["runWatchosSim"] else "false",
        "run_esdd_full": "true" if lanes["runEsddFull"] else "false",
    }
    with path.open("a", encoding="utf-8") as fh:
        for k, v in kv.items():
            fh.write(f"{k}={v}\n")


def run_self_tests() -> None:
    now = 1_800_000_000
    base = "a" * 40
    head = "b" * 40

    def mk_commit(idx: int, hours_ago: float, files: list[str], subject: str = "fix: demo") -> BatchCommit:
        return BatchCommit(
            sha=f"{idx:040x}",
            timestamp=int(now - hours_ago * 3600),
            subject=f"{subject} (#{100 + idx})",
            files=tuple(files),
        )

    # 1. Zero commits -> skip
    d1 = evaluate_batch_decision(
        head_sha=base,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=[],
        now_epoch=now,
    )
    assert d1["shouldRun"] is False and d1["triggerTier"] == "skip-no-code-changes"

    # 2. Docs-only commits (even 10 of them!) -> skip
    docs_commits = [mk_commit(i, 1.0, ["README.md", "AGENTS.md"]) for i in range(1, 11)]
    d2 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=docs_commits,
        now_epoch=now,
    )
    assert d2["shouldRun"] is False and d2["codeCommitCount"] == 0

    # 3. 2 fresh code MRs (2h old) -> defer to accumulate batch
    d3 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=[
            mk_commit(1, 2.0, ["apps/ios/App/Views/Composer/ChatComposerView.swift"]),
            mk_commit(2, 1.0, ["apps/android/app/src/main/kotlin/MainActivity.kt"]),
        ],
        now_epoch=now,
    )
    assert d3["shouldRun"] is False and d3["triggerTier"] == "defer-batching"

    # 4. Burst: 6 fresh code MRs (only 1h old) -> RUN immediately!
    d4 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=[
            mk_commit(i, 1.0, ["apps/android/app/src/main/kotlin/MainActivity.kt"])
            for i in range(1, 7)
        ],
        now_epoch=now,
    )
    assert d4["shouldRun"] is True and d4["triggerTier"] == "burst"
    assert d4["lanes"]["runAndroidE2e"] is True
    assert d4["lanes"]["runIosE2e"] is False  # Android-only batch skips macOS!
    assert d4["lanes"]["runKmpIosTests"] is False

    # 5. Medium batch: 3 code MRs, oldest 6.5h -> RUN!
    d5 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=[
            mk_commit(1, 6.5, ["shared/core-domain/src/commonMain/kotlin/Store.kt"]),
            mk_commit(2, 3.0, ["apps/ios/App/Views/Composer/ChatComposerView.swift"]),
            mk_commit(3, 1.0, ["apps/android/app/src/main/kotlin/MainActivity.kt"]),
        ],
        now_epoch=now,
    )
    assert d5["shouldRun"] is True and d5["triggerTier"] == "medium"
    assert d5["lanes"]["runIosE2e"] is True
    assert d5["lanes"]["runAndroidE2e"] is True
    assert d5["lanes"]["runKmpIosTests"] is True
    assert d5["lanes"]["runWatchosSim"] is False

    # 6. Low volume (1 code MR) aged 21h -> daily freshness SLA RUN!
    d6 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha="",
        baseline_reachable=True,
        commits=[mk_commit(1, 21.0, ["apps/ios/App/Views/Composer/ChatComposerView.swift"])],
        now_epoch=now,
    )
    assert d6["shouldRun"] is True and d6["triggerTier"] == "daily-sla"
    assert d6["lanes"]["runIosE2e"] is True
    assert d6["lanes"]["runAndroidE2e"] is False

    # 7. Already failed on exact same HEAD -> skip scheduled spam until fix arrives
    d7 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha=base,
        last_failed_sha=head,
        baseline_reachable=True,
        commits=[mk_commit(i, 1.0, ["apps/ios/App/Views/Composer/ChatComposerView.swift"]) for i in range(1, 8)],
        now_epoch=now,
    )
    assert d7["shouldRun"] is False and d7["triggerTier"] == "skip-awaiting-fix"

    # 8. Release tag / branch ALWAYS forces 100% full E2E across all platforms even with 0 new commits
    for release_ref in (
        "refs/tags/v2.5.0",
        "refs/tags/release-2026-12",
        "refs/tags/release-ios-v2.5.0",
        "refs/tags/release-android-v2.5.0",
    ):
        d8 = evaluate_batch_decision(
            head_sha=base,
            last_green_sha=base,
            last_failed_sha=base,
            baseline_reachable=True,
            commits=[],
            now_epoch=now,
            event_name="push",
            ref=release_ref,
        )
        assert d8["shouldRun"] is True and d8["isRelease"] is True and d8["triggerTier"] == "release", release_ref
        assert all(d8["lanes"].values()), release_ref

    # 9. First-ever baseline (no prior green SHA) -> run full baseline
    d9 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha="",
        last_failed_sha="",
        baseline_reachable=False,
        commits=[],
        now_epoch=now,
    )
    assert d9["shouldRun"] is True and d9["triggerTier"] == "initial-baseline"
    assert all(d9["lanes"].values())

    # 10. No prior green baseline yet, but HEAD already failed -> skip scheduled spam until fix commit
    d10 = evaluate_batch_decision(
        head_sha=head,
        last_green_sha="",
        last_failed_sha=head,
        baseline_reachable=False,
        commits=[],
        now_epoch=now,
    )
    assert d10["shouldRun"] is False and d10["triggerTier"] == "skip-awaiting-fix"

    print("✓ adaptive_batch_gatekeeper self-test PASSED (10/10 adaptive batch & release scenarios verified)")


def main() -> int:
    parser = argparse.ArgumentParser(description="Adaptive Batch E2E Gatekeeper")
    parser.add_argument("--self-test", action="store_true", help="Run deterministic self-tests")
    parser.add_argument("--last-green-sha", default="", help="SHA of last successful Batch E2E on main")
    parser.add_argument("--last-failed-sha", default="", help="SHA of last failed Batch E2E on main")
    parser.add_argument("--head", default="HEAD", help="Git head ref/SHA")
    parser.add_argument("--event-name", default=os.environ.get("GITHUB_EVENT_NAME", "schedule"))
    parser.add_argument("--ref", default=os.environ.get("GITHUB_REF", "refs/heads/main"))
    parser.add_argument("--dispatch-mode", default=os.environ.get("BATCH_DISPATCH_MODE", "adaptive"))
    parser.add_argument("--burst-mr-threshold", type=int, default=int(os.environ.get("BATCH_BURST_MR_THRESHOLD", "6")))
    parser.add_argument("--medium-mr-threshold", type=int, default=int(os.environ.get("BATCH_MEDIUM_MR_THRESHOLD", "3")))
    parser.add_argument("--medium-age-hours", type=float, default=float(os.environ.get("BATCH_MEDIUM_AGE_HOURS", "6")))
    parser.add_argument("--low-age-hours", type=float, default=float(os.environ.get("BATCH_LOW_AGE_HOURS", "20")))
    parser.add_argument("--plan-out", default=None, help="Path to write e2e-plan.json for runners")
    parser.add_argument("--decision-out", default=None, help="Path to write full decision JSON")
    parser.add_argument("--summary-out", default=None, help="Path to write Markdown summary")
    parser.add_argument("--github-output", default=None, help="Append key=value lines to GITHUB_OUTPUT")
    parser.add_argument("--github-step-summary", default=None, help="Append Markdown summary to GITHUB_STEP_SUMMARY")
    args = parser.parse_args()

    if args.self_test:
        run_self_tests()
        return 0

    head_sha, reachable, commits = collect_commits_since(
        REPO_ROOT,
        last_green_sha=args.last_green_sha.strip(),
        head_ref=args.head,
    )
    decision = evaluate_batch_decision(
        head_sha=head_sha,
        last_green_sha=args.last_green_sha.strip(),
        last_failed_sha=args.last_failed_sha.strip(),
        baseline_reachable=reachable,
        commits=commits,
        now_epoch=int(time.time()),
        event_name=args.event_name,
        ref=args.ref,
        dispatch_mode=args.dispatch_mode,
        burst_mr_threshold=args.burst_mr_threshold,
        medium_mr_threshold=args.medium_mr_threshold,
        medium_age_hours=args.medium_age_hours,
        low_age_hours=args.low_age_hours,
    )

    summary_md = render_batch_summary(decision)
    print(summary_md)

    if args.plan_out:
        out_p = Path(args.plan_out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(json.dumps(decision["e2ePlan"], indent=2) + "\n", encoding="utf-8")

    if args.decision_out:
        dec_p = Path(args.decision_out)
        dec_p.parent.mkdir(parents=True, exist_ok=True)
        dec_p.write_text(json.dumps(decision, indent=2) + "\n", encoding="utf-8")

    if args.summary_out:
        sum_p = Path(args.summary_out)
        sum_p.parent.mkdir(parents=True, exist_ok=True)
        sum_p.write_text(summary_md + "\n", encoding="utf-8")

    if args.github_output:
        write_github_outputs(Path(args.github_output), decision)

    if args.github_step_summary:
        with Path(args.github_step_summary).open("a", encoding="utf-8") as fh:
            fh.write(summary_md + "\n")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
