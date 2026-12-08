#!/usr/bin/env python3
"""Pre-Release Incremental MR -> E2E Test Gap Auditor (`scripts/audit-release-e2e-gaps.py`).

Scans all merged MRs/commits since the previous release tag (or explicit `--base` ref),
inventories existing iOS/watchOS/Android/RPC E2E suites, and classifies every MR into:
  - MUST_REVIEW_E2E_GAP: New screens/views, feat/ux UI changes without E2E updates,
    protocol/RPC additions without RPC E2E coverage, high-severity bug fixes without
    regression tests, or dual-platform E2E asymmetry (iOS vs Android).
  - UNIT_TEST_RECOMMENDED: Internal store/domain/sync changes lacking unit test updates.
  - COVERED_OR_EXEMPT: Already covered by E2E updates or pure docs/CI/chore commits.

Run before cutting any release (and automatically on Release PRs / Batch E2E summaries)
so high-value new features and critical regressions are captured as new E2E tests.
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]

HIGH_RISK_FIX_KEYWORDS = (
    "blank",
    "white screen",
    "crash",
    "freeze",
    "hang",
    "duplicate",
    "disconnect",
    "offline",
    "approval",
    "revert",
    "auth",
    "login",
    "sign-in",
    "loading",
    "keyboard",
    "notification",
    "live-activity",
    "dynamic island",
    "missing",
    "loss",
    "lost",
    "stale",
    "empty",
    "routing",
    "selection",
    "steer",
    "queue",
)

IOS_UI_PREFIXES = (
    "apps/ios/App/ViewControllers/",
    "apps/ios/App/Views/",
    "apps/ios/App/Navigation/",
    "apps/ios/Watch/",
    "apps/ios/Extensions/",
)

ANDROID_UI_PREFIXES = (
    "apps/android/app/src/main/",
    "apps/android/core-ui/src/main/",
)

PROTOCOL_PREFIXES = (
    "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/",
    "shared/core-protocol/src/commonMain/",
)

PROTOCOL_FILES = {
    "specs/upstream-rpc-catalog.json",
    "scripts/mac-companion-bridge.py",
}

IOS_E2E_PREFIXES = ("tests/ios-ui/", "tests/watchos-ui/")
ANDROID_E2E_PATTERNS = (
    "apps/android/app/src/androidTest/",
    "E2eTest.kt",
    "GestureTest.kt",
)
RPC_E2E_FILES = {
    "verification/verify-live-rpc-flow.py",
    "verification/verify-v233-capabilities.py",
    "verification/verify-compat-matrix.py",
}


@dataclass(frozen=True)
class FileChange:
    status: str  # A, M, D, R...
    path: str


@dataclass(frozen=True)
class AuditedCommit:
    sha: str
    subject: str
    changes: tuple[FileChange, ...]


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


def detect_default_base_ref(repo_root: Path, head_ref: str = "HEAD") -> tuple[str, str]:
    """Finds the latest release tag reachable from HEAD, falling back to recent history."""
    for pattern in ("v*", "release-*", "android-v*"):
        tag = (_git_output(repo_root, ["describe", "--tags", "--abbrev=0", "--match", pattern, f"{head_ref}~1"]) or "").strip()
        if tag:
            return tag, f"latest release tag `{tag}`"
    # Fallback when no release tags exist yet in repo history
    fallback = (_git_output(repo_root, ["rev-parse", "--verify", f"{head_ref}~25"]) or "").strip()
    if fallback:
        return fallback, "recent 25 commits (no prior release tag found)"
    root_sha = (_git_output(repo_root, ["rev-list", "--max-parents=0", head_ref]) or "").splitlines()
    if root_sha:
        return root_sha[0].strip(), "repository root commit (no prior release tag found)"
    return "", "unavailable"


def inventory_existing_e2e_tests(repo_root: Path) -> dict[str, list[str]]:
    ios_tests: list[str] = []
    ios_file = repo_root / "tests" / "ios-ui" / "AntigravityInteractiveUITests.swift"
    if ios_file.is_file():
        ios_tests = re.findall(r"func\s+(test\w+)\s*\(\)", ios_file.read_text(encoding="utf-8", errors="ignore"))

    watch_tests: list[str] = []
    watch_file = repo_root / "tests" / "watchos-ui" / "PocketIonWatchUITests.swift"
    if watch_file.is_file():
        watch_tests = re.findall(r"func\s+(test\w+)\s*\(\)", watch_file.read_text(encoding="utf-8", errors="ignore"))

    android_emu_tests: list[str] = []
    emu_root = repo_root / "apps" / "android" / "app" / "src" / "androidTest"
    if emu_root.is_dir():
        for kt in sorted(emu_root.rglob("*.kt")):
            text = kt.read_text(encoding="utf-8", errors="ignore")
            android_emu_tests.extend(re.findall(r"@Test\s+(?:@\w+(?:\([^)]*\))?\s+)*fun\s+`?([^\(`]+)`?\s*\(", text))

    android_jvm_e2e: list[str] = []
    jvm_root = repo_root / "apps" / "android" / "app" / "src" / "test"
    if jvm_root.is_dir():
        for kt in sorted(jvm_root.rglob("*.kt")):
            if kt.name.endswith(("E2eTest.kt", "GestureTest.kt")):
                text = kt.read_text(encoding="utf-8", errors="ignore")
                android_jvm_e2e.extend(re.findall(r"@Test\s+(?:@\w+(?:\([^)]*\))?\s+)*fun\s+`?([^\(`]+)`?\s*\(", text))

    return {
        "iosXcuitests": ios_tests,
        "watchXcuitests": watch_tests,
        "androidEmulatorE2eTests": android_emu_tests,
        "androidJvmComposeE2eTests": android_jvm_e2e,
    }


def collect_commits(repo_root: Path, base_ref: str, head_ref: str) -> list[AuditedCommit]:
    rev_range = f"{base_ref}..{head_ref}" if base_ref else head_ref
    raw = _git_output(repo_root, ["log", "--first-parent", "--format=%H\x1f%s", rev_range]) or ""
    commits: list[AuditedCommit] = []
    for line in raw.splitlines():
        if not line.strip() or "\x1f" not in line:
            continue
        sha, subject = line.split("\x1f", 1)
        ns_raw = _git_output(
            repo_root,
            ["diff-tree", "--no-commit-id", "--name-status", "-r", "-m", "--first-parent", sha.strip()],
        ) or ""
        changes: list[FileChange] = []
        seen: set[tuple[str, str]] = set()
        for row in ns_raw.splitlines():
            parts = row.split("\t")
            if len(parts) < 2:
                continue
            status = parts[0].strip()[:1]
            path = parts[-1].strip().replace("\\", "/")
            key = (status, path)
            if path and key not in seen:
                seen.add(key)
                changes.append(FileChange(status=status, path=path))
        commits.append(AuditedCommit(sha=sha.strip(), subject=subject.strip(), changes=tuple(changes)))
    return commits


def _is_ios_e2e_file(path: str) -> bool:
    return path.startswith(IOS_E2E_PREFIXES)


def _is_android_e2e_file(path: str) -> bool:
    return any(p in path for p in ANDROID_E2E_PATTERNS)


def _is_unit_test_file(path: str) -> bool:
    return (
        "/Tests/" in path
        or "/src/test/" in path
        or "/src/commonTest/" in path
        or "/src/jvmTest/" in path
        or "/src/iosTest/" in path
        or path.endswith(("Tests.swift", "Test.kt"))
    )


def _is_docs_or_ci_only(path: str) -> bool:
    return (
        path in {"README.md", "AGENTS.md", "CHANGELOG.md", "PRIVACY.md", "NOTICE", "LICENSE"}
        or path.startswith(("docs/", ".github/", ".agents/", ".gemini/", "assets/", "scripts/assets/"))
        or (path.endswith(".md") and not path.startswith("specs/"))
    )


def _extract_commit_kind(subject: str) -> str:
    m = re.match(r"^([a-zA-Z0-9,_-]+)(?:\([^)]*\))?!?:", subject.strip())
    if not m:
        return "other"
    first = m.group(1).lower().split(",")[0].strip()
    return first


def audit_commits(commits: list[AuditedCommit]) -> dict[str, Any]:
    must_review: list[dict[str, Any]] = []
    unit_recommended: list[dict[str, Any]] = []
    covered_or_exempt: list[dict[str, Any]] = []

    for commit in commits:
        paths = [c.path for c in commit.changes]
        if not paths or all(_is_docs_or_ci_only(p) for p in paths):
            covered_or_exempt.append(
                {
                    "sha": commit.sha[:8],
                    "subject": commit.subject,
                    "bucket": "COVERED_OR_EXEMPT",
                    "reasons": ["Docs, CI, or non-runtime assets only"],
                    "recommendedTargets": [],
                }
            )
            continue

        kind = _extract_commit_kind(commit.subject)
        lower_subj = commit.subject.lower()

        touched_ios_ui = [c for c in commit.changes if c.path.startswith(IOS_UI_PREFIXES)]
        added_ios_ui = [c for c in touched_ios_ui if c.status == "A"]
        touched_android_ui = [c for c in commit.changes if c.path.startswith(ANDROID_UI_PREFIXES)]
        added_android_ui = [c for c in touched_android_ui if c.status == "A"]
        touched_protocol = [
            c for c in commit.changes if c.path.startswith(PROTOCOL_PREFIXES) or c.path in PROTOCOL_FILES
        ]
        touched_runtime_core = [
            c
            for c in commit.changes
            if c.path.startswith(
                (
                    "shared/",
                    "apps/ios/Packages/AntigravityData/Sources/",
                    "apps/ios/App/Services/",
                    "apps/android/core-platform/src/main/",
                )
            )
            and not _is_unit_test_file(c.path)
        ]

        has_ios_e2e = any(_is_ios_e2e_file(p) for p in paths)
        has_android_e2e = any(_is_android_e2e_file(p) for p in paths)
        has_rpc_e2e = any(p in RPC_E2E_FILES for p in paths)
        has_any_unit_test = any(_is_unit_test_file(p) for p in paths)

        reasons: list[str] = []
        targets: list[str] = []

        # 1. Brand-new UI screen/view added without E2E test coverage
        if added_ios_ui and not has_ios_e2e:
            reasons.append(f"Added {len(added_ios_ui)} new iOS UI file(s) without updating iOS XCUITests")
            targets.append("tests/ios-ui/AntigravityInteractiveUITests.swift")
        if added_android_ui and not has_android_e2e:
            reasons.append(f"Added {len(added_android_ui)} new Android UI file(s) without updating Android E2E tests")
            targets.append("apps/android/app/src/androidTest/kotlin/dev/antigravity/android/AndroidEmulatorE2eTest.kt")

        # 2. Feature or UX flow change touching UI without E2E test updates
        if kind in {"feat", "ux"}:
            if touched_ios_ui and not has_ios_e2e and not added_ios_ui:
                reasons.append(f"`{kind}:` modified iOS UI flow without iOS XCUITest coverage update")
                targets.append("tests/ios-ui/AntigravityInteractiveUITests.swift")
            if touched_android_ui and not has_android_e2e and not added_android_ui:
                reasons.append(f"`{kind}:` modified Android UI flow without Android E2E coverage update")
                targets.append("apps/android/app/src/test/kotlin/dev/antigravity/android/AndroidInteractiveE2eTest.kt")

        # 3. Protocol / Connect-RPC surface changed without RPC E2E verification update
        if touched_protocol and not has_rpc_e2e:
            reasons.append("Modified Connect-RPC / protocol surface without updating live RPC/compat E2E verifier")
            targets.append("verification/verify-live-rpc-flow.py")

        # 4. Dual-platform E2E asymmetry (added E2E on one OS while changing both)
        if touched_ios_ui and touched_android_ui:
            if has_ios_e2e and not has_android_e2e:
                reasons.append("Dual-platform UI change added iOS E2E but missed Android E2E parity")
                targets.append("apps/android/app/src/androidTest/kotlin/dev/antigravity/android/AndroidEmulatorE2eTest.kt")
            elif has_android_e2e and not has_ios_e2e:
                reasons.append("Dual-platform UI change added Android E2E but missed iOS XCUITest parity")
                targets.append("tests/ios-ui/AntigravityInteractiveUITests.swift")

        # 5. High-severity bug fix without ANY regression test (neither unit nor E2E)
        matched_kw = [kw for kw in HIGH_RISK_FIX_KEYWORDS if kw in lower_subj]
        if kind == "fix" and matched_kw and not (has_ios_e2e or has_android_e2e or has_rpc_e2e or has_any_unit_test):
            reasons.append(
                f"High-severity fix ({', '.join(matched_kw[:3])}) landed with zero unit or E2E regression tests"
            )
            if touched_ios_ui:
                targets.append("tests/ios-ui/AntigravityInteractiveUITests.swift")
            if touched_android_ui:
                targets.append("apps/android/app/src/test/kotlin/dev/antigravity/android/AndroidInteractiveE2eTest.kt")
            if not targets:
                targets.append("shared/core-domain/src/commonTest/ or apps/ios/Packages/AntigravityData/Tests/")

        unique_targets = list(dict.fromkeys(targets))
        if reasons:
            must_review.append(
                {
                    "sha": commit.sha[:8],
                    "subject": commit.subject,
                    "bucket": "MUST_REVIEW_E2E_GAP",
                    "reasons": reasons,
                    "recommendedTargets": unique_targets,
                }
            )
        elif (touched_runtime_core or touched_ios_ui or touched_android_ui) and not (
            has_ios_e2e or has_android_e2e or has_rpc_e2e or has_any_unit_test
        ):
            unit_recommended.append(
                {
                    "sha": commit.sha[:8],
                    "subject": commit.subject,
                    "bucket": "UNIT_TEST_RECOMMENDED",
                    "reasons": ["Runtime logic/UI changed without unit test update (prefer fast unit/JVM test over heavy UI E2E)"],
                    "recommendedTargets": ["KMP commonTest / AntigravityDataTests / Android JVM test"],
                }
            )
        else:
            covered_or_exempt.append(
                {
                    "sha": commit.sha[:8],
                    "subject": commit.subject,
                    "bucket": "COVERED_OR_EXEMPT",
                    "reasons": ["E2E or unit test coverage included"],
                    "recommendedTargets": [],
                }
            )

    return {
        "totalCommits": len(commits),
        "mustReviewCount": len(must_review),
        "unitRecommendedCount": len(unit_recommended),
        "coveredOrExemptCount": len(covered_or_exempt),
        "mustReview": must_review,
        "unitRecommended": unit_recommended,
        "coveredOrExempt": covered_or_exempt,
    }


def render_markdown(
    *,
    base_label: str,
    head_ref: str,
    inventory: dict[str, list[str]],
    result: dict[str, Any],
) -> str:
    lines = [
        "## 🔍 Pre-Release Incremental MR → E2E Coverage Gap Audit",
        "",
        f"- **Range**: `{base_label}` → `{head_ref}` (`{result['totalCommits']}` merged MR(s)/commit(s))",
        f"- **Existing E2E Suite Inventory**: iOS XCUITests=`{len(inventory['iosXcuitests'])}`, "
        f"watchOS XCUITests=`{len(inventory['watchXcuitests'])}`, "
        f"Android Emulator E2E=`{len(inventory['androidEmulatorE2eTests'])}`, "
        f"Android JVM Compose E2E=`{len(inventory['androidJvmComposeE2eTests'])}`",
        f"- **Audit Summary**: 🔴 `{result['mustReviewCount']}` need E2E review | "
        f"🟡 `{result['unitRecommendedCount']}` recommend unit test | "
        f"🟢 `{result['coveredOrExemptCount']}` covered/exempt",
        "",
    ]

    if result["mustReview"]:
        lines.extend(
            [
                "### 🔴 MRs Requiring New E2E Test Review Before Release",
                "",
                "| Commit | MR / Summary | Gap Signal(s) | Suggested Test Target(s) |",
                "| :--- | :--- | :--- | :--- |",
            ]
        )
        for item in result["mustReview"][:35]:
            subj = item["subject"].replace("|", "\\|")
            reasons = "; ".join(item["reasons"]).replace("|", "\\|")
            targets = ", ".join(f"`{t}`" for t in item["recommendedTargets"]) or "—"
            lines.append(f"| `{item['sha']}` | {subj} | {reasons} | {targets} |")
        if len(result["mustReview"]) > 35:
            lines.append(f"| — | *...and {len(result['mustReview']) - 35} more* | — | — |")
        lines.append("")
    else:
        lines.extend(
            [
                "### 🟢 No High-Priority E2E Coverage Gaps Detected",
                "",
                "All runtime feature/UX/protocol/high-risk changes in this range already have matching E2E or regression test updates.",
                "",
            ]
        )

    if result["unitRecommended"]:
        lines.extend(
            [
                f"### 🟡 MRs Better Suited for Fast Unit Tests (`{len(result['unitRecommended'])}`)",
                "",
            ]
        )
        for item in result["unitRecommended"][:15]:
            lines.append(f"- `{item['sha']}` {item['subject']}")
        if len(result["unitRecommended"]) > 15:
            lines.append(f"- *...and {len(result['unitRecommended']) - 15} more*")
        lines.append("")

    return "\n".join(lines)


def run_self_tests() -> None:
    sample = [
        # 1. New iOS & Android UI feature with NO E2E -> MUST_REVIEW_E2E_GAP
        AuditedCommit(
            sha="1" * 40,
            subject="feat(composer): add voice queue preview sheet (#301)",
            changes=(
                FileChange("A", "apps/ios/App/Views/Composer/QueuePreviewSheet.swift"),
                FileChange("A", "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/QueuePreviewSheet.kt"),
            ),
        ),
        # 2. Dual-platform UI fix with ONLY iOS E2E -> asymmetry MUST_REVIEW_E2E_GAP
        AuditedCommit(
            sha="2" * 40,
            subject="fix(chat): keep approval banner visible (#302)",
            changes=(
                FileChange("M", "apps/ios/App/ViewControllers/Cascade/CascadeChatViewController.swift"),
                FileChange("M", "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/ChatScreen.kt"),
                FileChange("M", "tests/ios-ui/AntigravityInteractiveUITests.swift"),
            ),
        ),
        # 3. High-severity blank screen fix with zero tests -> MUST_REVIEW_E2E_GAP
        AuditedCommit(
            sha="3" * 40,
            subject="fix(chat): resolve blank screen when sending during loading (#303)",
            changes=(
                FileChange("M", "shared/core-domain/src/commonMain/kotlin/dev/antigravity/shared/domain/Store.kt"),
            ),
        ),
        # 4. Protocol RPC addition without RPC E2E verifier update -> MUST_REVIEW_E2E_GAP
        AuditedCommit(
            sha="4" * 40,
            subject="feat(protocol): wire GetDemoMetrics RPC (#304)",
            changes=(
                FileChange("M", "specs/upstream-rpc-catalog.json"),
                FileChange("M", "shared/core-protocol/src/commonMain/kotlin/dev/antigravity/shared/protocol/Client.kt"),
            ),
        ),
        # 5. Internal store refactor without tests -> UNIT_TEST_RECOMMENDED
        AuditedCommit(
            sha="5" * 40,
            subject="refactor(sync): simplify backoff helper (#305)",
            changes=(
                FileChange("M", "shared/core-domain/src/commonMain/kotlin/dev/antigravity/shared/domain/Backoff.kt"),
            ),
        ),
        # 6. Dual-platform feature WITH both iOS & Android E2E -> COVERED_OR_EXEMPT
        AuditedCommit(
            sha="6" * 40,
            subject="feat(home): add demo filter pill (#306)",
            changes=(
                FileChange("M", "apps/ios/App/ViewControllers/Home/AgentsHomeViewController.swift"),
                FileChange("M", "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/HomeScreen.kt"),
                FileChange("M", "tests/ios-ui/AntigravityInteractiveUITests.swift"),
                FileChange("M", "apps/android/app/src/androidTest/kotlin/dev/antigravity/android/AndroidEmulatorE2eTest.kt"),
            ),
        ),
        # 7. Pure docs -> COVERED_OR_EXEMPT
        AuditedCommit(
            sha="7" * 40,
            subject="docs(readme): update install note (#307)",
            changes=(FileChange("M", "README.md"),),
        ),
    ]

    res = audit_commits(sample)
    assert res["totalCommits"] == 7
    assert res["mustReviewCount"] == 4, f"Expected 4 must-review gaps, got {res['mustReviewCount']}: {res['mustReview']}"
    assert res["unitRecommendedCount"] == 1
    assert res["coveredOrExemptCount"] == 2
    assert any("asymmetry" in " ".join(x["reasons"]).lower() or "parity" in " ".join(x["reasons"]).lower() for x in res["mustReview"])

    inv = inventory_existing_e2e_tests(REPO_ROOT)
    assert len(inv["iosXcuitests"]) >= 1, "Expected existing iOS XCUITests in repository"
    print(
        f"✓ audit-release-e2e-gaps self-test PASSED "
        f"(7/7 classification rules + live inventory: iOS={len(inv['iosXcuitests'])}, "
        f"AndroidEmu={len(inv['androidEmulatorE2eTests'])}, AndroidJvmE2E={len(inv['androidJvmComposeE2eTests'])})"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Pre-Release Incremental MR -> E2E Test Gap Auditor")
    parser.add_argument("--self-test", action="store_true", help="Run built-in unit self-tests")
    parser.add_argument("--base", default=None, help="Base release tag or SHA (default: auto-detect latest release tag)")
    parser.add_argument("--head", default="HEAD", help="Head ref/SHA (default: HEAD)")
    parser.add_argument("--markdown-out", default=None, help="Write Markdown report to file")
    parser.add_argument("--json-out", default=None, help="Write JSON report to file")
    parser.add_argument("--github-step-summary", default=None, help="Append Markdown report to GITHUB_STEP_SUMMARY")
    parser.add_argument("--fail-on-gaps", action="store_true", help="Exit 1 if any high-priority E2E gaps are detected")
    args = parser.parse_args()

    if args.self_test:
        run_self_tests()
        return 0

    if args.base:
        base_ref = args.base.strip()
        base_label = base_ref
    else:
        base_ref, base_label = detect_default_base_ref(REPO_ROOT, args.head)
        base_label = base_label.replace("`", "")

    commits = collect_commits(REPO_ROOT, base_ref, args.head)
    inventory = inventory_existing_e2e_tests(REPO_ROOT)
    result = audit_commits(commits)
    md = render_markdown(base_label=base_label, head_ref=args.head, inventory=inventory, result=result)

    print(md)

    if args.markdown_out:
        out_p = Path(args.markdown_out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(md + "\n", encoding="utf-8")

    if args.json_out:
        json_p = Path(args.json_out)
        json_p.parent.mkdir(parents=True, exist_ok=True)
        json_p.write_text(json.dumps({"base": base_ref, "head": args.head, "inventory": inventory, "audit": result}, indent=2) + "\n", encoding="utf-8")

    if args.github_step_summary:
        with Path(args.github_step_summary).open("a", encoding="utf-8") as fh:
            fh.write(md + "\n")

    if args.fail_on_gaps and result["mustReviewCount"] > 0:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
