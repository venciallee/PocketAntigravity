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
6. ios-menu-anchor-instability:
   Attaching dynamic `.id(...)` inside a SwiftUI `Menu` label or `.id(...)` / `.animation(...)`
   directly to a `Menu` container, which destroys or fights UIKit's `UIMenu` morph animation.
7. ios-menu-sync-heavy-selection:
   Calling heavy synchronous store selection mutations (`selectHostScope`, `selectHomeProject`,
   `updatePendingDraftProject`, `updatePendingDraftHost`) directly inside a `Menu` action
   instead of deferring past UIKit's `UIMenu` collapse morph.
8. ios-unisolated-drawer-syncing-flag:
   Reading `store.isDrawerSyncing` directly inside a heavy sidebar/list `View` (containing
   `LazyVStack` or `computeSidebarSnapshot`) without short-circuiting on an empty state,
   instead of isolating it in a leaf badge view.
9. ios-drawer-heavy-shadow:
   Applying a large-radius `.shadow(..., radius: >= 16)` on a sidebar drawer container or
   backdrop, causing an offscreen CoreAnimation Gaussian blur pass on Frame 0.
10. android-raw-collect-as-state:
    Using raw `.collectAsState(...)` instead of lifecycle-aware `.collectAsStateWithLifecycle(...)`
    in Android app UI screens, causing hidden/backgrounded screens to stay subscribed and recompose.
11. kmp-build-display-items-in-state-update:
    Calling `buildDisplayItems(...)` inside `_state.update { ... }` in `shared/core-domain`,
    which repeats O(N) timeline projection on every CAS retry.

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
ANDROID_RAW_COLLECT_AS_STATE_RE = re.compile(r"\.collectAsState\s*\(")
KMP_STATE_UPDATE_RE = re.compile(r"\b_state\.update\s*\{")
KMP_BUILD_DISPLAY_ITEMS_RE = re.compile(r"\bbuildDisplayItems\s*\(")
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
IOS_STORE_SENSORY_FEEDBACK_RE = re.compile(
    r"\.sensoryFeedback\s*\([^)]*\btrigger:\s*store\."
)
IOS_MENU_START_RE = re.compile(r"^\s*Menu\s*\{")
IOS_MENU_LABEL_START_RE = re.compile(r"\}\s*label:\s*\{")
IOS_DYNAMIC_ID_MODIFIER_RE = re.compile(r"\.id\s*\(")
IOS_ANIMATION_MODIFIER_RE = re.compile(r"\.animation\s*\(")
IOS_MENU_SYNC_HEAVY_SELECT_RE = re.compile(
    r"\bstore\.(?:selectHostScope|selectHomeProject|updatePendingDraftProject|updatePendingDraftHost)\s*\("
)
IOS_MENU_DEFER_WRAPPER_RE = re.compile(
    r"\b(?:performAfterMenuCollapse|AfterMenuCollapse|Task\.sleep)\b"
)
IOS_DRAWER_SYNCING_RE = re.compile(r"\bstore\.isDrawerSyncing\b")
IOS_EMPTY_SHORT_CIRCUIT_RE = re.compile(
    r"(?:!hasAnyVisible\w*|\.isEmpty)\b.*&&.*\bstore\.isDrawerSyncing\b"
)
IOS_TYPE_DECL_RE = re.compile(
    r"^\s*(?:(?:public|internal|private|fileprivate|final)\s+)*(?:struct|class)\s+([A-Za-z_][A-Za-z0-9_]*)\b"
)
IOS_SHADOW_START_RE = re.compile(r"\.shadow\s*\(")
IOS_SHADOW_RADIUS_RE = re.compile(r"\bradius:\s*(\d+(?:\.\d+)?)")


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


def _strip_line_comment(line: str) -> str:
    idx = line.find("//")
    return line if idx == -1 else line[:idx]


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


def _find_brace_block_end(
    lines: list[str],
    start_idx: int,
    max_lines: int = 400,
    start_char_offset: int = 0,
) -> int:
    """Return inclusive ending line index of the brace block opened at start_idx."""
    depth = 0
    seen_open = False
    end = min(len(lines), start_idx + max_lines)
    for i in range(start_idx, end):
        code = _strip_line_comment(lines[i])
        segment = code[start_char_offset:] if i == start_idx else code
        for ch in segment:
            if ch == "{":
                seen_open = True
                depth += 1
            elif ch == "}":
                depth -= 1
                if seen_open and depth <= 0:
                    return i
    return end - 1


def _paren_call_window(lines: list[str], start_idx: int, max_lines: int = 12) -> str:
    """Return text from start_idx until paren depth returns to 0 (bounded)."""
    depth = 0
    seen_open = False
    collected: list[str] = []
    end = min(len(lines), start_idx + max_lines)
    for i in range(start_idx, end):
        code = _strip_line_comment(lines[i])
        collected.append(code)
        opens = code.count("(")
        closes = code.count(")")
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

        if "/app/src/main/kotlin/" in rel_path and ANDROID_RAW_COLLECT_AS_STATE_RE.search(_strip_line_comment(line)):
            rule_id = "android-raw-collect-as-state"
            if not _is_allowed(lines, idx, rule_id):
                violations.append(
                    Violation(
                        rule_id=rule_id,
                        file=rel_path,
                        line=idx + 1,
                        message=(
                            "Use `.collectAsStateWithLifecycle(...)` instead of raw `.collectAsState(...)` "
                            "so backgrounded/hidden screens do not keep recomposing."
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

    # Pre-scan top-level struct/class spans to classify enclosing View types accurately.
    type_spans: list[tuple[int, int, str, bool]] = []
    for idx, line in enumerate(lines):
        m = IOS_TYPE_DECL_RE.match(line)
        if m and "{" in _strip_line_comment(line):
            end_idx = _find_brace_block_end(lines, idx, max_lines=2500)
            span_text = "\n".join(lines[idx : end_idx + 1])
            is_heavy_list_view = (
                "LazyVStack" in span_text or "computeSidebarSnapshot" in span_text
            )
            type_spans.append((idx, end_idx, m.group(1), is_heavy_list_view))

    def _enclosing_type(line_idx: int) -> tuple[str, bool]:
        best_name = ""
        best_heavy = False
        best_len = 10**9
        for start, end, name, is_heavy in type_spans:
            if start <= line_idx <= end and (end - start) < best_len:
                best_len = end - start
                best_name = name
                best_heavy = is_heavy
        return best_name, best_heavy

    for idx, line in enumerate(lines):
        code = _strip_line_comment(line)

        if IOS_ON_APPEAR_RE.search(code):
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

        if IOS_ON_CHANGE_RE.search(code):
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

        if IOS_EAGER_VSTACK_RE.search(code) and "LazyVStack" not in code:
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

        if IOS_STORE_SENSORY_FEEDBACK_RE.search(code):
            rule_id = "ios-sheet-body-store-sensory-feedback"
            if not _is_allowed(lines, idx, rule_id):
                violations.append(
                    Violation(
                        rule_id=rule_id,
                        file=rel_path,
                        line=idx + 1,
                        message=(
                            "Avoid `.sensoryFeedback(..., trigger: store.*)` on view bodies (broadens "
                            "@Observable invalidation); call `AntigravityHaptics.selection()` in the tap handler."
                        ),
                    )
                )

        # Rule 6 & 7: SwiftUI Menu anchor stability & post-collapse heavy selection deferral.
        if IOS_MENU_START_RE.search(code):
            menu_indent = len(line) - len(line.lstrip())
            content_end = _find_brace_block_end(lines, idx, max_lines=220)
            for scan_idx in range(idx + 1, content_end + 1):
                scan_code = _strip_line_comment(lines[scan_idx])
                if IOS_MENU_SYNC_HEAVY_SELECT_RE.search(scan_code):
                    recent_ctx = "\n".join(
                        _strip_line_comment(lines[j])
                        for j in range(max(idx + 1, scan_idx - 3), scan_idx + 1)
                    )
                    if IOS_MENU_DEFER_WRAPPER_RE.search(recent_ctx):
                        continue
                    rule_id = "ios-menu-sync-heavy-selection"
                    if not _is_allowed(lines, scan_idx, rule_id):
                        violations.append(
                            Violation(
                                rule_id=rule_id,
                                file=rel_path,
                                line=scan_idx + 1,
                                message=(
                                    "Defer heavy store selection mutations past UIKit's `UIMenu` collapse morph "
                                    "(e.g., via a `Task.sleep(for: .milliseconds(140))` helper outside the `Menu`)."
                                ),
                            )
                        )

            menu_end = content_end
            label_match = IOS_MENU_LABEL_START_RE.search(_strip_line_comment(lines[content_end]))
            if label_match:
                label_end = _find_brace_block_end(
                    lines,
                    content_end,
                    max_lines=120,
                    start_char_offset=label_match.start() + 1,
                )
                for lbl_idx in range(content_end + 1, label_end + 1):
                    lbl_code = _strip_line_comment(lines[lbl_idx])
                    if IOS_DYNAMIC_ID_MODIFIER_RE.search(lbl_code):
                        rule_id = "ios-menu-anchor-instability"
                        if not _is_allowed(lines, lbl_idx, rule_id):
                            violations.append(
                                Violation(
                                    rule_id=rule_id,
                                    file=rel_path,
                                    line=lbl_idx + 1,
                                    message=(
                                        "Avoid dynamic `.id(...)` inside a `Menu` label; recreating the anchor "
                                        "destroys UIKit's `UIMenu` expand/collapse morph."
                                    ),
                                )
                            )
                menu_end = label_end

            # Inspect modifiers chained directly onto the `Menu` closing brace.
            mod_idx = menu_end + 1
            while mod_idx < len(lines):
                mod_raw = lines[mod_idx]
                mod_stripped = _strip_line_comment(mod_raw).strip()
                if not mod_stripped:
                    mod_idx += 1
                    continue
                mod_indent = len(mod_raw) - len(mod_raw.lstrip())
                if mod_indent < menu_indent or not mod_stripped.startswith("."):
                    break
                if IOS_DYNAMIC_ID_MODIFIER_RE.search(mod_stripped) or IOS_ANIMATION_MODIFIER_RE.search(mod_stripped):
                    rule_id = "ios-menu-anchor-instability"
                    if not _is_allowed(lines, mod_idx, rule_id):
                        violations.append(
                            Violation(
                                rule_id=rule_id,
                                file=rel_path,
                                line=mod_idx + 1,
                                message=(
                                    "Avoid attaching `.id(...)` or `.animation(...)` directly to a `Menu` anchor; "
                                    "it destabilizes UIKit's native `UIMenu` expand/collapse animation."
                                ),
                            )
                        )
                if "(" in mod_stripped and mod_stripped.count("(") > mod_stripped.count(")"):
                    # Advance past multiline modifier arguments.
                    depth = mod_stripped.count("(") - mod_stripped.count(")")
                    while depth > 0 and mod_idx + 1 < len(lines):
                        mod_idx += 1
                        nxt = _strip_line_comment(lines[mod_idx])
                        depth += nxt.count("(") - nxt.count(")")
                mod_idx += 1

        # Rule 8: Transient `store.isDrawerSyncing` read directly inside heavy list views.
        if IOS_DRAWER_SYNCING_RE.search(code):
            _, is_heavy_list = _enclosing_type(idx)
            if is_heavy_list and not IOS_EMPTY_SHORT_CIRCUIT_RE.search(code):
                rule_id = "ios-unisolated-drawer-syncing-flag"
                if not _is_allowed(lines, idx, rule_id):
                    violations.append(
                        Violation(
                            rule_id=rule_id,
                            file=rel_path,
                            line=idx + 1,
                            message=(
                                "Isolate `store.isDrawerSyncing` inside a leaf badge view (e.g. `DrawerSyncingBadgeView`) "
                                "instead of observing it directly inside a heavy `LazyVStack` / sidebar body."
                            ),
                        )
                    )

        # Rule 9: Large-radius Gaussian blur `.shadow(...)` on sidebar drawer containers/backdrops.
        if IOS_SHADOW_START_RE.search(code):
            shadow_call = _paren_call_window(lines, idx, max_lines=10)
            radius_match = IOS_SHADOW_RADIUS_RE.search(shadow_call)
            if radius_match and float(radius_match.group(1)) >= 16.0:
                type_name, _ = _enclosing_type(idx)
                is_drawer_scope = (
                    "Drawer" in type_name
                    or "Sidebar" in type_name
                    or "drawerShadowOpacity" in shadow_call
                )
                if is_drawer_scope:
                    rule_id = "ios-drawer-heavy-shadow"
                    if not _is_allowed(lines, idx, rule_id):
                        violations.append(
                            Violation(
                                rule_id=rule_id,
                                file=rel_path,
                                line=idx + 1,
                                message=(
                                    "Avoid large-radius `.shadow(..., radius: >= 16)` on sidebar drawer backdrops; "
                                    "use a lightweight trailing `LinearGradient` strip to avoid Frame-0 Gaussian blur."
                                ),
                            )
                        )

    return violations


def check_kmp_domain_source(rel_path: str, text: str) -> list[Violation]:
    violations: list[Violation] = []
    lines = text.splitlines()
    for idx, line in enumerate(lines):
        code = _strip_line_comment(line)
        if KMP_STATE_UPDATE_RE.search(code):
            end_idx = _find_brace_block_end(lines, idx, max_lines=80)
            for scan_idx in range(idx, end_idx + 1):
                if KMP_BUILD_DISPLAY_ITEMS_RE.search(_strip_line_comment(lines[scan_idx])):
                    rule_id = "kmp-build-display-items-in-state-update"
                    if not _is_allowed(lines, scan_idx, rule_id):
                        violations.append(
                            Violation(
                                rule_id=rule_id,
                                file=rel_path,
                                line=scan_idx + 1,
                                message=(
                                    "Compute `buildDisplayItems(...)` outside `_state.update { ... }` "
                                    "so CAS retries never re-run O(N) timeline projection."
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

    kmp_domain_root = repo_root / "shared" / "core-domain" / "src" / "commonMain"
    if kmp_domain_root.exists():
        for path in sorted(kmp_domain_root.rglob("*.kt")):
            rel = path.relative_to(repo_root).as_posix()
            violations.extend(check_kmp_domain_source(rel, path.read_text(encoding="utf-8")))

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

    # 6. iOS Menu anchor instability: dynamic .id inside label or .animation on Menu.
    v6_id = check_ios_source(
        "apps/ios/App/Home.swift",
        "Menu {\n    Button(\"A\") {}\n} label: {\n    Text(title)\n        .id(title)\n}\n",
    )
    assert len(v6_id) == 1 and v6_id[0].rule_id == "ios-menu-anchor-instability", v6_id

    v6_anim = check_ios_source(
        "apps/ios/App/Home.swift",
        "Menu {\n    Button(\"A\") {}\n} label: {\n    Text(title)\n}\n.animation(.easeOut, value: title)\n",
    )
    assert len(v6_anim) == 1 and v6_anim[0].rule_id == "ios-menu-anchor-instability", v6_anim

    v6_ok = check_ios_source(
        "apps/ios/App/Home.swift",
        "Menu {\n    Button(\"A\") {}\n} label: {\n    Text(title)\n}\n.accessibilityIdentifier(\"menu-pill\")\n",
    )
    assert len(v6_ok) == 0, v6_ok

    # 7. iOS Menu synchronous heavy store selection vs deferred helper.
    v7 = check_ios_source(
        "apps/ios/App/Home.swift",
        "Menu {\n    Button {\n        store.selectHomeProject(proj.id, workspaceUri: proj.uri)\n    } label: {\n        Text(proj.name)\n    }\n} label: {\n    Text(\"Project\")\n}\n",
    )
    assert len(v7) == 1 and v7[0].rule_id == "ios-menu-sync-heavy-selection", v7

    v7_ok = check_ios_source(
        "apps/ios/App/Home.swift",
        "Menu {\n    Button {\n        selectHomeProjectAfterMenuCollapse(proj.id, workspaceUri: proj.uri)\n    } label: {\n        Text(proj.name)\n    }\n} label: {\n    Text(\"Project\")\n}\n",
    )
    assert len(v7_ok) == 0, v7_ok

    v7_deferred_closure = check_ios_source(
        "apps/ios/App/Chat.swift",
        "Menu {\n    Button {\n        performAfterMenuCollapse {\n            store.updatePendingDraftProject(proj.id)\n        }\n    } label: {\n        Text(proj.name)\n    }\n} label: {\n    Text(\"Project\")\n}\n",
    )
    assert len(v7_deferred_closure) == 0, v7_deferred_closure

    # 8. iOS unisolated store.isDrawerSyncing in heavy list view vs leaf badge / empty short-circuit.
    v8 = check_ios_source(
        "apps/ios/App/Drawer.swift",
        "struct AgentsSidebarDrawerPanelView: View {\n    var body: some View {\n        LazyVStack {\n            if store.isDrawerSyncing { ProgressView() }\n        }\n    }\n}\n",
    )
    assert len(v8) == 1 and v8[0].rule_id == "ios-unisolated-drawer-syncing-flag", v8

    v8_leaf = check_ios_source(
        "apps/ios/App/Drawer.swift",
        "struct DrawerSyncingBadgeView: View {\n    var body: some View {\n        if store.isDrawerSyncing { ProgressView() }\n    }\n}\n",
    )
    assert len(v8_leaf) == 0, v8_leaf

    v8_empty = check_ios_source(
        "apps/ios/App/Drawer.swift",
        "struct AgentsSidebarDrawerPanelView: View {\n    var body: some View {\n        LazyVStack {\n            if !hasAnyVisibleDrawerContent && store.isDrawerSyncing { ProgressView() }\n        }\n    }\n}\n",
    )
    assert len(v8_empty) == 0, v8_empty

    # 9. iOS heavy drawer shadow (>= 16pt) vs gradient strip / non-drawer pill.
    v9 = check_ios_source(
        "apps/ios/App/Shell.swift",
        "struct SidebarDrawerShadowBackdropView: View {\n    var body: some View {\n        Rectangle()\n            .shadow(color: .black, radius: 24, x: 6, y: 0)\n    }\n}\n",
    )
    assert len(v9) == 1 and v9[0].rule_id == "ios-drawer-heavy-shadow", v9

    v9_ok = check_ios_source(
        "apps/ios/App/Shell.swift",
        "struct AntigravityFloatingTabBar: View {\n    var body: some View {\n        Capsule()\n            .shadow(color: .black, radius: 18, x: 0, y: 8)\n    }\n}\n",
    )
    assert len(v9_ok) == 0, v9_ok

    # 10. Android raw collectAsState vs collectAsStateWithLifecycle.
    v10 = check_android_source(
        "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/chat/SomeSheet.kt",
        "val state by coordinator.settingsStore.state.collectAsState()\n",
    )
    assert len(v10) == 1 and v10[0].rule_id == "android-raw-collect-as-state", v10

    v10_ok = check_android_source(
        "apps/android/app/src/main/kotlin/dev/antigravity/android/ui/chat/SomeSheet.kt",
        "val state by coordinator.settingsStore.state.collectAsStateWithLifecycle()\n",
    )
    assert len(v10_ok) == 0, v10_ok

    # 11. KMP buildDisplayItems inside _state.update vs outside.
    v11 = check_kmp_domain_source(
        "shared/core-domain/src/commonMain/kotlin/Store.kt",
        "_state.update { s ->\n    val items = buildDisplayItems(steps)\n    s.copy(activeDisplayItems = items)\n}\n",
    )
    assert len(v11) == 1 and v11[0].rule_id == "kmp-build-display-items-in-state-update", v11

    v11_ok = check_kmp_domain_source(
        "shared/core-domain/src/commonMain/kotlin/Store.kt",
        "val items = buildDisplayItems(steps)\n_state.update { s -> s.copy(activeDisplayItems = items) }\n",
    )
    assert len(v11_ok) == 0, v11_ok

    # 12. iOS .sensoryFeedback(trigger: store.*) broadens body observation.
    v12 = check_ios_source(
        "apps/ios/App/Views/Composer/ModelAndModeSheetView.swift",
        "        .sensoryFeedback(.selection, trigger: store.selectedModelConfig.modelId)\n",
    )
    assert len(v12) == 1 and v12[0].rule_id == "ios-sheet-body-store-sensory-feedback", v12

    print("[PASS] verify_ui_perf_guardrails.py self-test (25 assertions)")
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
