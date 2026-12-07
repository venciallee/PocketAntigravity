#!/usr/bin/env python3
"""Deterministic UI performance anti-pattern guardrails for iOS and Android.

Catches high-frequency jank regressions before PR merge:
1. android-broad-chatstate-collect:
   Non-chat Android UI files subscribing to the entire `coordinator.chatState`
   instead of narrowed `map { ... }.distinctUntilChanged()` projections.
2. android-row-launched-effect-preload:
   Calling `prioritizeConversationPreload(...)` directly inside a per-row
   `LaunchedEffect(...)` instead of batching on scroll idle via `snapshotFlow`.
3. ios-uncoalesced-onappear-preload:
   Calling `requestPreloadForVisibleConversation(...)` directly inside `.onAppear`
   without routing through a scroll preload coalescer (`preloadCoalescer` / `handleVisible`).
4. ios-unthrottled-keystroke-fulltext-search:
   Calling `runFullTextConversationSearch(...)` directly inside `.onChange(of: ...)`
   on every keystroke.
5. ios-eager-vstack-dynamic-list:
   Rendering dynamic repo/conversation collections inside an eager `VStack` instead
   of `LazyVStack`.

Escape hatch: add `// ui-perf-allow: <rule-id>` on the flagged line or the
immediately preceding line when an exception is genuinely required.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import asdict, dataclass
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parent.parent
ANDROID_UI_ROOT = REPO_ROOT / "apps" / "android"
IOS_APP_ROOT = REPO_ROOT / "apps" / "ios" / "App"

ALLOW_RE = re.compile(r"ui-perf-allow:\s*([a-z0-9_,-]+)")
ANDROID_CHAT_SCOPE_RE = re.compile(r"(?:/ui/(?:chat|review)/|(?:Chat|Conversation)[^/]*\.kt$)")
ANDROID_BROAD_CHATSTATE_RE = re.compile(
    r"\bcoordinator\.chatState\.collectAsState(?:WithLifecycle)?\s*\("
)
ANDROID_LAUNCHED_EFFECT_RE = re.compile(r"\bLaunchedEffect\s*\(")
ANDROID_PRELOAD_RE = re.compile(r"\bprioritizeConversationPreload\s*\(")
IOS_ON_APPEAR_RE = re.compile(r"\.onAppear\s*\{")
IOS_PRELOAD_RE = re.compile(r"\brequestPreloadForVisibleConversation\s*\(")
IOS_COALESCER_RE = re.compile(r"\b(preloadCoalescer|handleVisible|setScrolling)\b")
IOS_ON_CHANGE_RE = re.compile(r"\.onChange\s*\(\s*of:")
IOS_FULLTEXT_SEARCH_RE = re.compile(r"\brunFullTextConversationSearch\s*\(")
IOS_EAGER_VSTACK_RE = re.compile(r"\bVStack\s*(?:\([^)]*\))?\s*\{")
IOS_DYNAMIC_FOREACH_RE = re.compile(
    r"\bForEach\s*\(\s*(?:visibleRepos|repositories|summaries|matchingConversations)\b"
)


@dataclass(frozen=True)
class Violation:
    rule_id: str
    file: str
    line: int
    message: str


def _is_allowed(lines: list[str], idx: int, rule_id: str) -> bool:
    for check_idx in (idx, idx - 1):
        if 0 <= check_idx < len(lines):
            m = ALLOW_RE.search(lines[check_idx])
            if m:
                tokens = {t.strip() for t in m.group(1).split(",")}
                if rule_id in tokens or "all" in tokens:
                    return True
    return False


def _block_window(lines: list[str], start_idx: int, max_lines: int = 12) -> str:
    """Return text from start_idx until brace depth returns to 0 (bounded)."""
    depth = 0
    seen_open = False
    collected: list[str] = []
    end = min(len(lines), start_idx + max_lines)
    for i in range(start_idx, end):
        line = lines[i]
        collected.append(line)
        opens = line.count("{")
        closes = line.count("}")
        if opens:
            seen_open = True
        depth += opens - closes
        if seen_open and depth <= 0:
            break
    return "\n".join(collected)


def check_android_source(rel_path: str, text: str) -> list[Violation]:
    violations: list[Violation] = []
    lines = text.splitlines()
    is_chat_screen = bool(ANDROID_CHAT_SCOPE_RE.search(rel_path))

    for idx, line in enumerate(lines):
        if not is_chat_screen and ANDROID_BROAD_CHATSTATE_RE.search(line):
            rule_id = "android-broad-chatstate-collect"
            if not _is_allowed(lines, idx, rule_id):
                violations.append(
                    Violation(
                        rule_id=rule_id,
                        file=rel_path,
                        line=idx + 1,
                        message=(
                            "Avoid subscribing to full `coordinator.chatState` outside chat screens; "
                            "narrow with `.map { ... }.distinctUntilChanged()`."
                        ),
                    )
                )

        if ANDROID_LAUNCHED_EFFECT_RE.search(line):
            window = _block_window(lines, idx, max_lines=10)
            if ANDROID_PRELOAD_RE.search(window) and "snapshotFlow" not in window:
                rule_id = "android-row-launched-effect-preload"
                if not _is_allowed(lines, idx, rule_id):
                    violations.append(
                        Violation(
                            rule_id=rule_id,
                            file=rel_path,
                            line=idx + 1,
                            message=(
                                "Avoid calling `prioritizeConversationPreload` directly in a per-row "
                                "`LaunchedEffect`; batch visible items on scroll idle via `snapshotFlow`."
                            ),
                        )
                    )

    return violations


def check_ios_source(rel_path: str, text: str) -> list[Violation]:
    violations: list[Violation] = []
    lines = text.splitlines()

    for idx, line in enumerate(lines):
        if IOS_ON_APPEAR_RE.search(line):
            window = _block_window(lines, idx, max_lines=8)
            if IOS_PRELOAD_RE.search(window) and not IOS_COALESCER_RE.search(window):
                rule_id = "ios-uncoalesced-onappear-preload"
                if not _is_allowed(lines, idx, rule_id):
                    violations.append(
                        Violation(
                            rule_id=rule_id,
                            file=rel_path,
                            line=idx + 1,
                            message=(
                                "Route `.onAppear` `requestPreloadForVisibleConversation` calls through "
                                "`DrawerScrollPreloadCoalescer` (`handleVisible` + `.onScrollPhaseChange`)."
                            ),
                        )
                    )

        if IOS_ON_CHANGE_RE.search(line):
            window = _block_window(lines, idx, max_lines=8)
            if IOS_FULLTEXT_SEARCH_RE.search(window):
                rule_id = "ios-unthrottled-keystroke-fulltext-search"
                if not _is_allowed(lines, idx, rule_id):
                    violations.append(
                        Violation(
                            rule_id=rule_id,
                            file=rel_path,
                            line=idx + 1,
                            message=(
                                "Do not call `runFullTextConversationSearch` directly inside `.onChange` "
                                "on every keystroke."
                            ),
                        )
                    )

        if IOS_EAGER_VSTACK_RE.search(line) and "LazyVStack" not in line:
            window = _block_window(lines, idx, max_lines=5)
            if IOS_DYNAMIC_FOREACH_RE.search(window):
                rule_id = "ios-eager-vstack-dynamic-list"
                if not _is_allowed(lines, idx, rule_id):
                    violations.append(
                        Violation(
                            rule_id=rule_id,
                            file=rel_path,
                            line=idx + 1,
                            message=(
                                "Use `LazyVStack` instead of eager `VStack` for dynamic repo/conversation lists."
                            ),
                        )
                    )

    return violations


def scan_repo(repo_root: Path = REPO_ROOT) -> list[Violation]:
    violations: list[Violation] = []
    android_root = repo_root / "apps" / "android"
    if android_root.exists():
        for path in sorted(android_root.rglob("*.kt")):
            if "/test/" in path.as_posix() or "/androidTest/" in path.as_posix():
                continue
            rel = path.relative_to(repo_root).as_posix()
            violations.extend(check_android_source(rel, path.read_text(encoding="utf-8")))

    ios_root = repo_root / "apps" / "ios" / "App"
    if ios_root.exists():
        for path in sorted(ios_root.rglob("*.swift")):
            rel = path.relative_to(repo_root).as_posix()
            violations.extend(check_ios_source(rel, path.read_text(encoding="utf-8")))

    return violations


def run_self_test() -> int:
    # 1. Android broad chatState on non-chat screen should fail, chat screen should pass.
    v1 = check_android_source(
        "apps/android/app/src/main/kotlin/HomeScreen.kt",
        "val chatState by coordinator.chatState.collectAsStateWithLifecycle()\n",
    )
    assert len(v1) == 1 and v1[0].rule_id == "android-broad-chatstate-collect", v1

    v1_chat = check_android_source(
        "apps/android/app/src/main/kotlin/ChatDetailScreen.kt",
        "val chatState by coordinator.chatState.collectAsStateWithLifecycle()\n",
    )
    assert len(v1_chat) == 0, v1_chat

    # 2. Android per-row LaunchedEffect preload vs snapshotFlow idle preload.
    v2 = check_android_source(
        "apps/android/app/src/main/kotlin/HomeScreen.kt",
        "LaunchedEffect(item.cascadeId) {\n    coordinator.prioritizeConversationPreload(item.cascadeId)\n}\n",
    )
    assert len(v2) == 1 and v2[0].rule_id == "android-row-launched-effect-preload", v2

    v2_ok = check_android_source(
        "apps/android/app/src/main/kotlin/HomeScreen.kt",
        "LaunchedEffect(listState) {\n    snapshotFlow { listState.isScrollInProgress }.collect {\n        coordinator.prioritizeConversationPreload(id)\n    }\n}\n",
    )
    assert len(v2_ok) == 0, v2_ok

    # 3. iOS uncoalesced onAppear preload vs coalesced.
    v3 = check_ios_source(
        "apps/ios/App/Home.swift",
        ".onAppear {\n    store.requestPreloadForVisibleConversation(id)\n}\n",
    )
    assert len(v3) == 1 and v3[0].rule_id == "ios-uncoalesced-onappear-preload", v3

    v3_ok = check_ios_source(
        "apps/ios/App/Home.swift",
        ".onAppear {\n    preloadCoalescer.handleVisible(id: id) { id in\n        store.requestPreloadForVisibleConversation(id)\n    }\n}\n",
    )
    assert len(v3_ok) == 0, v3_ok

    # 4. iOS keystroke fulltext search.
    v4 = check_ios_source(
        "apps/ios/App/Home.swift",
        ".onChange(of: query) { _, v in\n    Task { await store.runFullTextConversationSearch(v) }\n}\n",
    )
    assert len(v4) == 1 and v4[0].rule_id == "ios-unthrottled-keystroke-fulltext-search", v4

    # 5. iOS eager VStack over dynamic repos vs LazyVStack + allow comment.
    v5 = check_ios_source(
        "apps/ios/App/CreateProject.swift",
        "VStack(spacing: 0) {\n    ForEach(visibleRepos) { repo in\n        Text(repo.name)\n    }\n}\n",
    )
    assert len(v5) == 1 and v5[0].rule_id == "ios-eager-vstack-dynamic-list", v5

    v5_ok = check_ios_source(
        "apps/ios/App/CreateProject.swift",
        "LazyVStack(spacing: 0) {\n    ForEach(visibleRepos) { repo in\n        Text(repo.name)\n    }\n}\n",
    )
    assert len(v5_ok) == 0, v5_ok

    v5_allow = check_ios_source(
        "apps/ios/App/CreateProject.swift",
        "// ui-perf-allow: ios-eager-vstack-dynamic-list\nVStack(spacing: 0) {\n    ForEach(visibleRepos) { repo in\n        Text(repo.name)\n    }\n}\n",
    )
    assert len(v5_allow) == 0, v5_allow

    print("[PASS] verify_ui_perf_guardrails.py self-test (10 assertions)")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify iOS & Android UI performance guardrails.")
    parser.add_argument("--self-test", action="store_true", help="Run built-in unit self-tests.")
    parser.add_argument("--json", action="store_true", help="Emit JSON output.")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    violations = scan_repo(REPO_ROOT)
    if args.json:
        print(json.dumps({"ok": not violations, "violations": [asdict(v) for v in violations]}, indent=2))
    elif violations:
        print(f"[FAIL] UI performance guardrails found {len(violations)} violation(s):")
        for v in violations:
            print(f"  - [{v.rule_id}] {v.file}:{v.line} — {v.message}")
    else:
        print("[PASS] UI performance guardrails: 0 violations across iOS and Android.")
    return 1 if violations else 0


if __name__ == "__main__":
    raise SystemExit(main())
