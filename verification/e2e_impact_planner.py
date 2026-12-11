#!/usr/bin/env python3
"""Impact-Scoped E2E Verification Planner & Release Full-E2E Enforcer (`e2e_impact_planner.py`).

Evaluates the exact change set (git diff / PR / push / local working tree) and outputs a
deterministic verification plan:
  - Normal PRs / commits: runs ONLY the gates, Swift tests, XCUITest cases, Simulator UE screens,
    and ESDD interactive test cases impacted by the changed files (skipping unaffected cases).
  - Releases (发版): ALWAYS enforces 100% FULL E2E across all gates (Gate 0..5, all 6 XCUITests,
    Live App Connect-RPC handshake, all 13 Simulator screens, full 16-case / 13-screen ESDD, and
    full KMP verification).
  - Conservative safety fallback: core shared/architecture files, build config, CI runner scripts,
    or unmapped Swift/iOS source files automatically escalate to FULL verification so regressions
    never slip through.
"""
from __future__ import annotations

import argparse
import fnmatch
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from typing import Any


ALL_XCUITESTS: list[str] = [
    "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
    "testSidebarProjectCollapseAndConversationNavigationBack",
    "testSidebarPinnedSectionDefaultsExpandedAndSupportsCollapse",
    "testOfflineHostRecoveryAndSettingsAttribution",
    "testAutomationsCreateWithPromptDraftFlow",
    "testComposeFABStartCascadeAndStreamedReply",
    "testAppearanceModeSwitchingLightAndDarkInSettingsAndChat",
    "testDisplayOptionsPopoverDismissAndStoreSync",
    "testComposerSlashAndMentionEndToEndOnHomeAndChat",
    "testWelcomeSheetDismissAndPairingTransitionKeepsHomeInteractive",
    "testSingleTapBlankAreaDismissesKeyboardOnHomeAndChat",
    "testLiveAddContextWebParityEndToEnd",
]

ALL_UE_STATES: list[str] = [
    "UE01_AGENTS_HOME",
    "UE02_DISPLAY_OPTIONS",
    "UE03_CONTEXT_MENU_PIN",
    "UE05_CREATE_PROJECT",
    "UE06_AUTOMATIONS",
    "UE07_CHAT_AND_COMPOSER",
    "UE08_ADD_CONTEXT",
    "UE09_MODEL_AND_MODE",
    "UE10_STRUCTURED_QUESTION",
    "UE11_PLAN_REVIEW",
    "UE12_TURN_DIFF_REVIEW",
    "UE13_LIVE_ACTIVITY_SPEC",
]

ALL_ESDD_TCS: list[str] = [f"TC-{i:02d}" for i in range(1, 17) if i != 4]

RELEASE_LABELS = {"release", "full-e2e", "full-verification"}
VERSION_BUMP_KEYS = (
    "MARKETING_VERSION",
    "CURRENT_PROJECT_VERSION",
    "CFBundleShortVersionString",
    "CFBundleVersion",
)

# Files with app-wide blast radius that automatically escalate to FULL verification.
GLOBAL_FULL_ESCALATION_PATTERNS: list[tuple[str, str]] = [
    ("project.yml", "Xcode project/target/entitlements configuration changed"),
    ("apps/ios/Config/*", "Xcode project xcconfig / local signing include configuration changed"),
    ("apps/ios/Packages/AntigravityData/Package.swift", "SwiftPM manifest changed"),
    ("apps/ios/App/Application/AntigravityApp.swift", "App root entry point changed"),
    ("apps/ios/App/Application/DebugSceneFactory.swift", "All 13 --ui-verify scene fixtures registry changed"),
    ("apps/ios/App/Navigation/AntigravityShellController.swift", "Root navigation shell, tab capsule, FAB & sheet router changed"),
    ("apps/ios/SharedUI/DesignSystem/*", "Shared Design System tokens/glass/icons affect all 13 screens"),
    ("apps/ios/SharedUI/Brand/*", "Shared Brand icon primitives affect iOS App, Live Activity, Share Extension & Watch"),
    ("apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/AntigravitySessionStore.swift", "Central session store root state changed"),
    ("apps/ios/Packages/AntigravityData/Sources/AntigravityData/Fixtures/ESDDVerificationFixtures.swift", "Shared ESDD fixtures changed"),
    ("verification/ios-simulator-runner.py", "iOS Simulator E2E runner changed"),
    ("scripts/select-xcode.sh", "CI Xcode / iOS SDK toolchain selection changed"),
]


def _empty_impact(domain: str, reason: str) -> dict[str, Any]:
    return {
        "domain": domain,
        "reason": reason,
        "escalate_full": False,
        "gate1_swift_data_tests": False,
        "gate2_live_rpc": False,
        "gate2_v233": False,
        "gate3_ios_build": False,
        "xcuitests": [],
        "run_live_app_rpc": False,
        "simulator_screens": [],
        "esdd_stages": [1],
        "esdd_tcs": [],
        "esdd_screens": [],
        "esdd_full": False,
        "watchos_sim": False,
        "android_unit_and_roborazzi": False,
        "android_emulator_e2e": False,
    }


def classify_file(path: str) -> dict[str, Any]:
    """Maps a repository-relative file path to its conservative E2E blast radius."""
    norm = path.strip().replace("\\", "/")
    if norm.startswith("./"):
        norm = norm[2:]

    # 1. Global core / iOS Simulator runner infrastructure -> auto-escalate to full verification
    for pattern, reason in GLOBAL_FULL_ESCALATION_PATTERNS:
        if fnmatch.fnmatch(norm, pattern):
            res = _empty_impact("core-global", reason)
            res["escalate_full"] = True
            return res

    # 2. Pure documentation / public web site / legal / repo metadata (zero mobile runtime impact)
    if (
        norm in {"README.md", "AGENTS.md", "NOTICE", "LICENSE", ".gitignore", ".editorconfig", ".github/workflows/pages.yml"}
        or norm.startswith(("docs/", "apps/web/", "site/"))
        or (norm.endswith(".md") and not norm.startswith("specs/"))
    ):
        return _empty_impact("docs-meta", "Documentation or repository metadata only")

    # 3a. Android specs -> ESDD Stage 1 + Android JVM/Roborazzi only (zero macOS/iOS impact)
    if norm.startswith("specs/android/"):
        res = _empty_impact("android-specs", "Android ESDD / product specification changed (zero macOS/iOS impact)")
        res["esdd_stages"] = [1]
        res["android_unit_and_roborazzi"] = True
        return res

    # 3b. Apple Watch specs & reference mockups -> Watch Simulator visual comparison
    if norm.startswith("specs/watch/"):
        res = _empty_impact("watchos-specs", "Apple Watch reference specification/mockups changed")
        res["esdd_stages"] = [1]
        res["gate3_ios_build"] = True
        res["watchos_sim"] = True
        return res

    # 3. Specs -> ESDD Stage 1 Spec-DAG & selector parity only
    if norm.startswith("specs/"):
        res = _empty_impact("specs", "ESDD / product specification changed")
        res["esdd_stages"] = [1]
        return res

    if norm in {"verification/watchos-simulator-runner.py", "verification/verify_watch_esdd.py"}:
        res = _empty_impact("watchos-runner", "Apple Watch Simulator or ESDD verification runner changed")
        res["gate3_ios_build"] = True
        res["watchos_sim"] = True
        return res

    # 4. Doc-sync automation & workflow
    if norm in {
        "scripts/sync-antigravity-docs.py",
        "scripts/run-doc-sync-agent.py",
        ".github/workflows/antigravity-doc-sync.yml",
    }:
        res = _empty_impact("doc-sync", "Doc-sync automation script/workflow changed")
        res["gate2_v233"] = True
        return res

    # 4b. CI workflow YAML & impact planner -> Ubuntu fast gates + Stage 1 (zero macOS/Chrome unless Swift/UI changed or [full-e2e])
    if norm in {
        "verification/e2e_impact_planner.py",
        "verification/adaptive_batch_gatekeeper.py",
        "scripts/audit-release-e2e-gaps.py",
        ".github/workflows/macos-xcode-verify.yml",
        ".github/workflows/batch-e2e.yml",
        ".github/workflows/ios-duo-e2e.yml",
        ".github/workflows/history-guard.yml",
        ".github/workflows/ios-appstore-ops.yml",
        ".github/workflows/ios-release.yml",
        ".github/workflows/release.yml",
    }:
        res = _empty_impact("ci-planner-workflow", "CI impact planner, batch gatekeeper, E2E gap auditor, or workflow orchestration changed (verified via Ubuntu fast gates & self-tests)")
        res["esdd_stages"] = [1]
        return res

    # 4b-android. Android CI/release workflows & verification harnesses -> Android JVM/Roborazzi/Emulator only (zero macOS/iOS impact)
    if norm in {
        ".github/workflows/android-verify.yml",
        ".github/workflows/android-release.yml",
        "scripts/verify-android-16kb.py",
        "verification/android_visual_compare.py",
        "verification/android-emulator-screenshots.py",
    }:
        res = _empty_impact("android-ci-visual", "Android CI workflow or emulator/visual comparison harness changed (zero macOS/iOS impact)")
        res["android_unit_and_roborazzi"] = True
        if norm == "verification/android-emulator-screenshots.py":
            res["android_emulator_e2e"] = True
        return res

    # 4c. Client + Security/Compliance CR Agent (run-gemini-cli), AI Doc Hygiene & CI workflow security audit
    if (
        norm in {
            "scripts/prepare-cr-context.py",
            "scripts/ai_doc_review.py",
            ".github/review-context.toml",
            ".github/zizmor.yml",
            ".github/workflows/cr-agent.yml",
            ".github/workflows/doc-hygiene.yml",
            ".github/workflows/zizmor.yml",
        }
        or norm.startswith(".gemini/commands/")
        or norm.startswith(".github/cr-rules/")
    ):
        return _empty_impact("cr-agent", "Client & Security CR Agent rulebook, Gemini command, or security workflow changed")

    # 5. Companion Bridge / Mock Server / Live RPC & Compat Matrix verifiers (Python backend & protocol harness)
    if norm in {
        "scripts/mac-companion-bridge.py",
        "verification/mock_language_server.py",
        "verification/verify-live-rpc-flow.py",
        "verification/verify-v233-capabilities.py",
        "verification/verify_compat_guardrails.py",
        "verification/verify-compat-matrix.py",
    }:
        res = _empty_impact("python-rpc-bridge", "Connect-RPC companion bridge or protocol mock/verifier changed")
        res["gate2_live_rpc"] = True
        res["gate2_v233"] = True
        res["esdd_stages"] = [1, 2, 3]
        res["esdd_tcs"] = ["TC-15"]
        if norm in {"verification/mock_language_server.py", "verification/verify_compat_guardrails.py"}:
            res["android_unit_and_roborazzi"] = True
        return res

    # 6. ESDD static Stage 1 inspector, advisory & doc hygiene (Spec-DAG, secret/doc hygiene — zero Chrome / zero macOS)
    if norm in {
        "verification/esdd_inspector.py",
        "verification/verify_advisory_hygiene.py",
        "verification/verify_doc_hygiene.py",
    }:
        res = _empty_impact("esdd-stage1-inspector", "ESDD Stage 1 static contract or hygiene script changed")
        res["esdd_stages"] = [1]
        return res

    # 6b. Local ESDD visual/headless verification harness (Ubuntu headless only — zero macOS)
    if norm in {
        "verification/esdd-verify.py",
        "verification/ui_renderer.py",
    }:
        res = _empty_impact("esdd-harness", "ESDD headless verification harness changed")
        res["esdd_stages"] = [1, 2, 3, 4]
        res["esdd_tcs"] = list(ALL_ESDD_TCS)
        res["esdd_screens"] = list(ALL_UE_STATES)
        res["esdd_full"] = True
        return res

    # 7. Generated verification outputs / non-iOS helper scripts
    if norm.startswith("verification/output/"):
        return _empty_impact("verification-output", "Verification output artifacts only")

    if (
        norm in {
            "scripts/install-on-iphone.sh",
            "scripts/mac-real-env-verify.sh",
            "scripts/sync-xcode.sh",
            "scripts/render-brand-icons.py",
            "scripts/update-visual-showcase.py",
            "scripts/verify.py",
            ".github/workflows/visual-showcase-release.yml",
        }
        or norm.startswith("assets/brand/")
        or norm.startswith("scripts/assets/")
        or norm.startswith(".githooks/")
    ):
        return _empty_impact("helper-scripts", "Developer/local helper script, git hook, or source SVG asset changed")

    # 8. KMP shared modules & Gradle build (verified by kmp-verify.yml & Android JVM/Roborazzi)
    if norm.startswith("shared/umbrella/"):
        res = _empty_impact("kmp-umbrella-facade", "KMP Swift-facing umbrella facade changed (build-only iOS compile + Android JVM/Roborazzi)")
        res["gate3_ios_build"] = True
        res["android_unit_and_roborazzi"] = True
        return res

    if norm == ".github/workflows/kmp-verify.yml":
        return _empty_impact("kmp-shared", "KMP verification workflow changed (verified by kmp-verify.yml)")

    if (
        norm.startswith("shared/")
        or norm.startswith("gradle/")
        or norm in {
            "settings.gradle.kts",
            "build.gradle.kts",
            "gradle.properties",
            "gradlew",
            "gradlew.bat",
        }
    ):
        res = _empty_impact("kmp-shared", "KMP shared Kotlin/Gradle module (verified by kmp-verify.yml & Android JVM/Roborazzi)")
        res["android_unit_and_roborazzi"] = True
        return res

    # 8b. Android app modules (non-iOS; never requires macOS Xcode Simulator)
    if norm.startswith("apps/android/"):
        res = _empty_impact("android-app", "Android client module changed (zero macOS/iOS impact)")
        res["android_unit_and_roborazzi"] = True
        res["android_emulator_e2e"] = True
        return res

    # 9. Swift unit tests only (App target does not compile SPM test target)
    if norm.startswith("apps/ios/Packages/AntigravityData/Tests/"):
        res = _empty_impact("swift-data-tests", "AntigravityData XCTest unit tests changed")
        res["gate1_swift_data_tests"] = True
        return res

    # 10. apps/ios/Packages/AntigravityData/Sources (pure Swift 6 data/protocol/store layer)
    data_prefix = "apps/ios/Packages/AntigravityData/Sources/AntigravityData/"
    if norm.startswith(data_prefix):
        rel = norm[len(data_prefix):]

        if rel.startswith("Protocol/"):
            res = _empty_impact("data-protocol", "Connect-RPC / Cloud Relay / Protobuf / Capability protocol changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testOfflineHostRecoveryAndSettingsAttribution",
                "testComposeFABStartCascadeAndStreamedReply",
                "testComposerSlashAndMentionEndToEndOnHomeAndChat",
            ]
            res["run_live_app_rpc"] = True
            res["esdd_stages"] = [1, 2, 3]
            res["esdd_tcs"] = ["TC-08", "TC-15"]
            return res

        if rel == "Models/AntigravityMarkdownParser.swift":
            res = _empty_impact("data-markdown", "Markdown parser changed (verified via swift test + iOS build)")
            res["gate1_swift_data_tests"] = True
            res["gate3_ios_build"] = True
            return res

        if rel == "Models/AutomationAndContextModels.swift":
            res = _empty_impact("data-automations-models", "Automation/context data models changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = ["testAutomationsCreateWithPromptDraftFlow"]
            res["esdd_stages"] = [1, 3]
            res["esdd_tcs"] = ["TC-06", "TC-09"]
            return res

        if rel == "Models/WorkspaceModels.swift":
            res = _empty_impact("data-workspace-models", "Workspace/project/host models changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testSidebarProjectCollapseAndConversationNavigationBack",
                "testOfflineHostRecoveryAndSettingsAttribution",
            ]
            res["run_live_app_rpc"] = True
            res["esdd_stages"] = [1, 3]
            res["esdd_tcs"] = ["TC-01", "TC-05"]
            return res

        if rel in {"Models/CascadeModels.swift", "Models/InteractionModels.swift"}:
            res = _empty_impact("data-cascade-models", "Cascade step/interaction models changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testComposeFABStartCascadeAndStreamedReply",
            ]
            res["run_live_app_rpc"] = True
            res["esdd_stages"] = [1, 3]
            res["esdd_tcs"] = ["TC-07", "TC-08", "TC-11", "TC-15"]
            return res

        if rel in {
            "Models/WatchCompanionModels.swift",
            "Fixtures/WatchVerificationFixtures.swift",
        }:
            res = _empty_impact("watchos-data", "Apple Watch companion data models or fixtures changed")
            res["gate1_swift_data_tests"] = True
            res["gate3_ios_build"] = True
            res["watchos_sim"] = True
            return res

        if rel in {
            "Models/ArtifactModels.swift",
            "Models/ResilientCodable.swift",
            "Models/V233FeatureModels.swift",
            "Models/SemanticIcon.swift",
            "Platform/PlatformPorts.swift",
        }:
            res = _empty_impact("data-models-pure", "Data models/ports changed (verified via swift test + iOS compile)")
            res["gate1_swift_data_tests"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            return res

        if rel in {
            "Store/AntigravitySessionStore+Connection.swift",
            "Store/ConnectionLifecyclePolicy.swift",
            "Store/KeychainStore.swift",
        }:
            res = _empty_impact("store-connection", "Host connection, lifecycle backoff or keychain changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = ["testOfflineHostRecoveryAndSettingsAttribution"]
            res["run_live_app_rpc"] = True
            res["esdd_stages"] = [1, 2]
            return res

        if rel in {"Store/AntigravitySessionStore+Sync.swift", "Store/LocalProjectionStore.swift"}:
            res = _empty_impact("store-sync", "Live trajectory sync or local projection store changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testOfflineHostRecoveryAndSettingsAttribution",
            ]
            res["run_live_app_rpc"] = True
            res["esdd_stages"] = [1, 2, 3]
            res["esdd_tcs"] = ["TC-01", "TC-02"]
            return res

        if rel == "Store/AntigravitySessionStore+NavigationAndHome.swift":
            res = _empty_impact("store-home-nav", "Agents home filtering/sorting/navigation store changed")
            res["gate1_swift_data_tests"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testSidebarProjectCollapseAndConversationNavigationBack",
            ]
            res["simulator_screens"] = ["UE01_AGENTS_HOME", "UE02_DISPLAY_OPTIONS", "UE03_CONTEXT_MENU_PIN"]
            res["esdd_stages"] = [1, 3, 4]
            res["esdd_tcs"] = ["TC-01", "TC-02", "TC-03"]
            res["esdd_screens"] = ["UE01_AGENTS_HOME", "UE02_DISPLAY_OPTIONS", "UE03_CONTEXT_MENU_PIN"]
            return res

        if rel == "Store/AntigravitySessionStore+ProjectsAndAutomations.swift":
            res = _empty_impact("store-projects-automations", "Projects & Automations store logic changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testSidebarProjectCollapseAndConversationNavigationBack",
                "testAutomationsCreateWithPromptDraftFlow",
            ]
            res["simulator_screens"] = ["UE05_CREATE_PROJECT", "UE06_AUTOMATIONS"]
            res["esdd_stages"] = [1, 2, 3, 4]
            res["esdd_tcs"] = ["TC-05", "TC-06"]
            res["esdd_screens"] = ["UE05_CREATE_PROJECT", "UE06_AUTOMATIONS"]
            return res

        if rel == "Store/AntigravitySessionStore+ChatAndInteractions.swift":
            res = _empty_impact("store-chat-interactions", "Chat composer & approval interaction store changed")
            res["gate1_swift_data_tests"] = True
            res["gate2_live_rpc"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
                "testComposeFABStartCascadeAndStreamedReply",
            ]
            res["simulator_screens"] = [
                "UE07_CHAT_AND_COMPOSER",
                "UE08_ADD_CONTEXT",
                "UE09_MODEL_AND_MODE",
                "UE10_STRUCTURED_QUESTION",
            ]
            res["esdd_stages"] = [1, 2, 3, 4]
            res["esdd_tcs"] = ["TC-07", "TC-08", "TC-09", "TC-10", "TC-11"]
            res["esdd_screens"] = [
                "UE07_CHAT_AND_COMPOSER",
                "UE08_ADD_CONTEXT",
                "UE09_MODEL_AND_MODE",
                "UE10_STRUCTURED_QUESTION",
            ]
            return res

        if rel == "Store/AntigravitySessionStore+ReviewAndSettings.swift":
            res = _empty_impact("store-review-settings", "Plan/Diff review & Settings store changed")
            res["gate1_swift_data_tests"] = True
            res["gate3_ios_build"] = True
            res["xcuitests"] = [
                "testOfflineHostRecoveryAndSettingsAttribution",
                "testAppearanceModeSwitchingLightAndDarkInSettingsAndChat",
                "testDisplayOptionsPopoverDismissAndStoreSync",
            ]
            res["simulator_screens"] = ["UE11_PLAN_REVIEW", "UE12_TURN_DIFF_REVIEW"]
            res["esdd_stages"] = [1, 3, 4]
            res["esdd_tcs"] = ["TC-12", "TC-13"]
            res["esdd_screens"] = ["UE11_PLAN_REVIEW", "UE12_TURN_DIFF_REVIEW"]
            return res

        if rel == "Store/SharedAppGroupBridge.swift":
            res = _empty_impact("store-app-group", "App Group Live Activity / Share bridge changed")
            res["gate1_swift_data_tests"] = True
            res["gate3_ios_build"] = True
            res["simulator_screens"] = ["UE13_LIVE_ACTIVITY_SPEC"]
            res["esdd_stages"] = [1, 3, 4]
            res["esdd_tcs"] = ["TC-14"]
            res["esdd_screens"] = ["UE13_LIVE_ACTIVITY_SPEC"]
            return res

        if rel.startswith("Models/"):
            res = _empty_impact("data-models-pure", "Data models changed (verified via swift test + iOS compile)")
            res["gate1_swift_data_tests"] = True
            res["gate2_v233"] = True
            res["gate3_ios_build"] = True
            return res

        # Unmapped Swift file under AntigravityData -> conservative escalation
        res = _empty_impact("data-unmapped", f"Unmapped AntigravityData source '{norm}' — escalating to full")
        res["escalate_full"] = True
        return res

    # 11. iOS UI ViewControllers, Views, Services & Bridge
    if norm == "apps/ios/App/ViewControllers/Home/AgentsHomeViewController.swift":
        res = _empty_impact("ui-home", "Agents Home (UE01) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
            "testSidebarProjectCollapseAndConversationNavigationBack",
            "testSidebarPinnedSectionDefaultsExpandedAndSupportsCollapse",
        ]
        res["simulator_screens"] = ["UE01_AGENTS_HOME"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-01"]
        res["esdd_screens"] = ["UE01_AGENTS_HOME"]
        return res

    if norm == "apps/ios/App/ViewControllers/Home/DisplayOptionsSheetView.swift":
        res = _empty_impact("ui-display-options", "Display Options sheet (UE02) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = ["testDisplayOptionsPopoverDismissAndStoreSync"]
        res["simulator_screens"] = ["UE02_DISPLAY_OPTIONS"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-02"]
        res["esdd_screens"] = ["UE02_DISPLAY_OPTIONS"]
        return res

    if norm == "apps/ios/App/ViewControllers/Home/ConversationContextPreviewMenu.swift":
        res = _empty_impact("ui-context-menu", "Conversation Context Menu (UE03) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE03_CONTEXT_MENU_PIN"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-03"]
        res["esdd_screens"] = ["UE03_CONTEXT_MENU_PIN"]
        return res

    if norm.startswith("apps/ios/App/ViewControllers/Home/"):
        res = _empty_impact("ui-home", "Agents Home / Sidebar view (UE01) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
            "testSidebarProjectCollapseAndConversationNavigationBack",
        ]
        res["simulator_screens"] = ["UE01_AGENTS_HOME"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-01"]
        res["esdd_screens"] = ["UE01_AGENTS_HOME"]
        return res

    if norm.startswith("apps/ios/App/ViewControllers/Projects/"):
        res = _empty_impact("ui-create-project", "Create Project sheet (UE05) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE05_CREATE_PROJECT"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-05"]
        res["esdd_screens"] = ["UE05_CREATE_PROJECT"]
        return res

    if norm.startswith("apps/ios/App/ViewControllers/Automations/"):
        res = _empty_impact("ui-automations", "Automations view (UE06) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = ["testAutomationsCreateWithPromptDraftFlow"]
        res["simulator_screens"] = ["UE06_AUTOMATIONS"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-06"]
        res["esdd_screens"] = ["UE06_AUTOMATIONS"]
        return res

    if norm == "apps/ios/App/ViewControllers/Cascade/StructuredQuestionCardView.swift":
        res = _empty_impact("ui-structured-question", "Structured Question card (UE10) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE10_STRUCTURED_QUESTION"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-11"]
        res["esdd_screens"] = ["UE10_STRUCTURED_QUESTION"]
        return res

    if (
        norm.startswith("apps/ios/App/ViewControllers/Cascade/")
        or norm.startswith("apps/ios/App/Views/Cascade/")
        or norm == "apps/ios/App/Services/VoiceInputManager.swift"
    ):
        res = _empty_impact("ui-cascade-chat", "Cascade Chat stream, step cards or interaction gate (UE07) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
            "testComposeFABStartCascadeAndStreamedReply",
            "testComposerSlashAndMentionEndToEndOnHomeAndChat",
            "testSingleTapBlankAreaDismissesKeyboardOnHomeAndChat",
        ]
        res["simulator_screens"] = ["UE07_CHAT_AND_COMPOSER"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-07", "TC-08"]
        res["esdd_screens"] = ["UE07_CHAT_AND_COMPOSER"]
        return res

    if norm == "apps/ios/App/Views/Composer/AddContextSheetView.swift":
        res = _empty_impact("ui-add-context", "Add Context sheet (UE08) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testComposeFABStartCascadeAndStreamedReply",
            "testLiveAddContextWebParityEndToEnd",
        ]
        res["simulator_screens"] = ["UE08_ADD_CONTEXT"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-09"]
        res["esdd_screens"] = ["UE08_ADD_CONTEXT"]
        return res

    if norm == "apps/ios/App/Views/Composer/ModelAndModeSheetView.swift":
        res = _empty_impact("ui-model-mode", "Model & Mode sheet (UE09) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = ["testComposeFABStartCascadeAndStreamedReply"]
        res["simulator_screens"] = ["UE09_MODEL_AND_MODE"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-10"]
        res["esdd_screens"] = ["UE09_MODEL_AND_MODE"]
        return res

    if norm.startswith("apps/ios/App/Views/Composer/"):
        res = _empty_impact("ui-composer", "Chat Composer or Composer sheet/toolbar (UE07) changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testComposeFABStartCascadeAndStreamedReply",
            "testAutomationsCreateWithPromptDraftFlow",
            "testComposerSlashAndMentionEndToEndOnHomeAndChat",
            "testSingleTapBlankAreaDismissesKeyboardOnHomeAndChat",
            "testLiveAddContextWebParityEndToEnd",
        ]
        res["simulator_screens"] = ["UE07_CHAT_AND_COMPOSER"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-07", "TC-08"]
        res["esdd_screens"] = ["UE07_CHAT_AND_COMPOSER"]
        return res

    if norm == "apps/ios/App/ViewControllers/Inspector/TurnDiffReviewViewController.swift":
        res = _empty_impact("ui-diff-review", "Turn Diff Review (UE12) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE12_TURN_DIFF_REVIEW"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-13"]
        res["esdd_screens"] = ["UE12_TURN_DIFF_REVIEW"]
        return res

    if norm.startswith("apps/ios/App/ViewControllers/Inspector/"):
        res = _empty_impact("ui-plan-review", "Implementation Plan & Artifact Review (UE11) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE11_PLAN_REVIEW"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-12"]
        res["esdd_screens"] = ["UE11_PLAN_REVIEW"]
        return res

    if norm.startswith("apps/ios/App/ViewControllers/Pairing/"):
        res = _empty_impact("ui-pairing-settings", "Pairing, Cloud Relay sign-in & Settings views changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testOfflineHostRecoveryAndSettingsAttribution",
            "testAppearanceModeSwitchingLightAndDarkInSettingsAndChat",
            "testWelcomeSheetDismissAndPairingTransitionKeepsHomeInteractive",
        ]
        res["run_live_app_rpc"] = True
        return res

    if norm.startswith("apps/ios/App/Bridge/"):
        res = _empty_impact("ios-kmp-bridge", "Native iOS <-> KMP shared core bridge changed")
        res["gate1_swift_data_tests"] = True
        res["gate2_live_rpc"] = True
        res["gate3_ios_build"] = True
        res["xcuitests"] = [
            "testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate",
            "testOfflineHostRecoveryAndSettingsAttribution",
            "testComposeFABStartCascadeAndStreamedReply",
        ]
        res["run_live_app_rpc"] = True
        res["esdd_stages"] = [1, 2]
        return res

    if norm.startswith("apps/ios/App/Resources/"):
        res = _empty_impact("ios-resources", "App icons or Asset Catalog changed")
        res["gate3_ios_build"] = True
        res["xcuitests"] = ["testOfflineHostRecoveryAndSettingsAttribution"]
        res["simulator_screens"] = ["UE01_AGENTS_HOME"]
        res["esdd_stages"] = [1, 4]
        res["esdd_screens"] = ["UE01_AGENTS_HOME"]
        return res

    # 12. Extensions & Live Activity
    if (
        norm.startswith("apps/ios/Extensions/LiveActivity/")
        or norm.startswith("apps/ios/SharedUI/LiveActivity/")
        or norm in {"apps/ios/App/Services/LiveActivityCoordinator.swift", "apps/ios/App/Services/NotificationCoordinator.swift"}
    ):
        res = _empty_impact("live-activity", "Live Activity / Dynamic Island / Notification (UE13) changed")
        res["gate3_ios_build"] = True
        res["simulator_screens"] = ["UE13_LIVE_ACTIVITY_SPEC"]
        res["esdd_stages"] = [1, 3, 4]
        res["esdd_tcs"] = ["TC-14"]
        res["esdd_screens"] = ["UE13_LIVE_ACTIVITY_SPEC"]
        return res

    if norm in {
        "apps/ios/App/Services/WatchConnectivityBridge.swift",
        "apps/ios/App/Services/WatchVoiceTranscriptionService.swift",
    }:
        res = _empty_impact("watchos-bridge", "iPhone <-> Apple Watch WatchConnectivity bridge or Path A STT changed")
        res["gate3_ios_build"] = True
        res["watchos_sim"] = True
        return res

    if norm.startswith(("apps/ios/Watch/", "apps/ios/WatchWidgets/")):
        res = _empty_impact("watchos-app", "Native watchOS companion app or Watch complications changed")
        res["gate3_ios_build"] = True
        res["watchos_sim"] = True
        return res

    if norm.startswith("apps/ios/Extensions/Share/"):
        res = _empty_impact("share-extension", "Share Extension changed (verified via iOS scheme compile)")
        res["gate3_ios_build"] = True
        return res

    # 13. UI Tests harness itself -> run all XCUITests (static 13-screen screenshots unaffected)
    if norm.startswith("tests/watchos-ui/"):
        res = _empty_impact("watchos-uitests", "Apple Watch XCUITest suite changed")
        res["gate3_ios_build"] = True
        res["watchos_sim"] = True
        return res

    if norm.startswith("tests/ios-ui/"):
        res = _empty_impact("ios-uitests", "XCUITest suite changed (running all XCUITest cases)")
        res["gate3_ios_build"] = True
        res["xcuitests"] = list(ALL_XCUITESTS)
        return res

    # 14. Conservative fallback for any unmapped file
    res = _empty_impact("unmapped-fallback", f"Unmapped file '{norm}' — escalating to full verification for safety")
    res["escalate_full"] = True
    return res


def detect_release_triggers(
    *,
    force_mode: str = "auto",
    event_name: str = "",
    ref: str = "",
    head_ref: str = "",
    base_ref: str = "",
    labels: list[str] | None = None,
    title_or_commit: str = "",
    version_bump_detected: bool = False,
) -> tuple[bool, list[str]]:
    """Returns (is_release, reasons) indicating whether mandatory FULL Release E2E must run."""
    reasons: list[str] = []
    fm = (force_mode or "auto").strip().lower()
    if fm == "release":
        reasons.append("Explicit release mode requested (`--release` / `verification_mode=release`)")

    ev = (event_name or "").strip().lower()
    if ev == "release":
        reasons.append("GitHub `release` event triggered")

    ref_s = (ref or "").strip()
    if ref_s.startswith("refs/tags/v") or ref_s.startswith("refs/tags/release-") or ref_s.startswith("refs/tags/release/"):
        reasons.append(f"Release Git tag detected (`{ref_s}`)")

    for label_name, rval in (("ref", ref_s), ("head_ref", (head_ref or "").strip()), ("base_ref", (base_ref or "").strip())):
        if rval.startswith("release/") or rval.startswith("refs/heads/release/"):
            reasons.append(f"Release branch detected ({label_name}=`{rval}`)")

    lower_labels = {lbl.strip().lower() for lbl in (labels or []) if lbl.strip()}
    matched_labels = sorted(lower_labels & RELEASE_LABELS)
    if matched_labels:
        reasons.append(f"Release/Full-E2E PR label detected ({', '.join(matched_labels)})")

    text = (title_or_commit or "").strip()
    lower_text = text.lower()
    if (
        "[release]" in lower_text
        or "[full-e2e]" in lower_text
        or re.match(r"^(release|chore\(release\))(\(.+\))?:", lower_text)
    ):
        reasons.append(f"Release/Full-E2E marker in PR title or commit message (`{text[:80]}`)")

    if version_bump_detected:
        reasons.append("App version bump (`MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`) detected in diff")

    return (len(reasons) > 0), reasons


def detect_version_bump_in_git_diff(
    repo_root: Path,
    base_ref: str | None,
    head_ref: str | None,
    include_working_tree: bool = False,
) -> bool:
    """Checks whether `project.yml` or any `Info.plist` changed a version key in the diff."""
    cmds: list[list[str]] = []
    if base_ref:
        target = f"{base_ref}...{head_ref or 'HEAD'}"
        cmds.append(["git", "diff", "-U0", target, "--", "project.yml", ":(glob)**/Info.plist"])
    if include_working_tree:
        cmds.append(["git", "diff", "-U0", "--", "project.yml", ":(glob)**/Info.plist"])
        cmds.append(["git", "diff", "--cached", "-U0", "--", "project.yml", ":(glob)**/Info.plist"])

    for cmd in cmds:
        try:
            diff_text = subprocess.check_output(
                cmd,
                cwd=repo_root,
                stderr=subprocess.DEVNULL,
                text=True,
            )
        except Exception:
            continue
        for line in diff_text.splitlines():
            if line.startswith(("+", "-")) and not line.startswith(("+++", "---")):
                stripped = line[1:].strip()
                if stripped in {
                    'CFBundleShortVersionString: "$(MARKETING_VERSION)"',
                    'CFBundleVersion: "$(CURRENT_PROJECT_VERSION)"',
                    'CFBundleShortVersionString: $(MARKETING_VERSION)',
                    'CFBundleVersion: $(CURRENT_PROJECT_VERSION)',
                }:
                    continue
                if any(key in line for key in VERSION_BUMP_KEYS):
                    return True
    return False


def build_verification_plan(
    *,
    changed_files: list[str],
    force_mode: str = "auto",
    pr_fast: bool = False,
    event_name: str = "",
    ref: str = "",
    head_ref: str = "",
    base_ref: str = "",
    labels: list[str] | None = None,
    title_or_commit: str = "",
    version_bump_detected: bool = False,
    diff_unavailable: bool = False,
) -> dict[str, Any]:
    """Computes the complete, auditable E2E verification plan."""
    clean_files = sorted({f.strip().replace("\\", "/") for f in changed_files if f and f.strip()})
    fm = (force_mode or "auto").strip().lower()

    is_release, release_reasons = detect_release_triggers(
        force_mode=fm,
        event_name=event_name,
        ref=ref,
        head_ref=head_ref,
        base_ref=base_ref,
        labels=labels,
        title_or_commit=title_or_commit,
        version_bump_detected=version_bump_detected,
    )

    escalation_reasons: list[str] = list(release_reasons)
    mode = "scoped"

    if is_release:
        mode = "release"
    elif fm == "full":
        mode = "full"
        escalation_reasons.append("Explicit full mode requested (`--full` / `verification_mode=full`)")
    elif diff_unavailable:
        mode = "full"
        escalation_reasons.append("Unable to compute git diff base — escalating to full verification for safety")

    file_impacts: list[dict[str, Any]] = []
    domains: set[str] = set()
    gate0_compat_guardrails = False
    gate1 = False
    gate2_live_rpc = False
    gate2_v233 = False
    gate3_ios_build = False
    xcuitests: set[str] = set()
    run_live_app_rpc = False
    simulator_screens: set[str] = set()
    esdd_stages: set[int] = {1}
    esdd_tcs: set[str] = set()
    esdd_screens: set[str] = set()
    esdd_full = False
    run_watchos_sim = False
    android_unit_and_roborazzi = False
    android_emulator_e2e = False

    def _impacts_compat_guardrails(norm_path: str) -> bool:
        data_prefixes = (
            "apps/ios/Packages/AntigravityData/Sources/AntigravityData/",
            "Packages/AntigravityData/Sources/AntigravityData/",
        )
        for prefix in data_prefixes:
            if (
                norm_path.startswith(f"{prefix}Protocol/")
                or norm_path.startswith(f"{prefix}Models/")
                or norm_path.startswith(f"{prefix}Store/")
            ):
                return True
        return norm_path in {
            "scripts/mac-companion-bridge.py",
            "verification/verify_compat_guardrails.py",
            "verification/verify-compat-matrix.py",
            "verification/esdd_inspector.py",
        }

    for fpath in clean_files:
        imp = classify_file(fpath)
        file_impacts.append({"file": fpath, "domain": imp["domain"], "reason": imp["reason"], "escalateFull": imp["escalate_full"]})
        domains.add(imp["domain"])
        if imp["escalate_full"]:
            escalation_reasons.append(f"{fpath}: {imp['reason']}")
            if mode == "scoped":
                mode = "full"
        if _impacts_compat_guardrails(fpath):
            gate0_compat_guardrails = True
        gate1 = gate1 or imp["gate1_swift_data_tests"]
        gate2_live_rpc = gate2_live_rpc or imp["gate2_live_rpc"]
        gate2_v233 = gate2_v233 or imp["gate2_v233"]
        gate3_ios_build = gate3_ios_build or imp["gate3_ios_build"]
        xcuitests.update(imp["xcuitests"])
        run_live_app_rpc = run_live_app_rpc or imp["run_live_app_rpc"]
        simulator_screens.update(imp["simulator_screens"])
        esdd_stages.update(imp["esdd_stages"])
        esdd_tcs.update(imp["esdd_tcs"])
        esdd_screens.update(imp["esdd_screens"])
        esdd_full = esdd_full or imp["esdd_full"]
        run_watchos_sim = run_watchos_sim or imp["watchos_sim"]
        android_unit_and_roborazzi = android_unit_and_roborazzi or imp["android_unit_and_roborazzi"]
        android_emulator_e2e = android_emulator_e2e or imp["android_emulator_e2e"]

    if mode in ("release", "full"):
        gate0_compat_guardrails = True
        gate1 = True
        gate2_live_rpc = True
        gate2_v233 = True
        gate3_ios_build = True
        run_watchos_sim = True
        ordered_xcuitests = list(ALL_XCUITESTS)
        run_live_app_rpc = True
        ordered_sim_screens = list(ALL_UE_STATES)
        ordered_esdd_stages = [1, 2, 3, 4]
        ordered_esdd_tcs = list(ALL_ESDD_TCS)
        ordered_esdd_screens = list(ALL_UE_STATES)
        esdd_full = True
    else:
        ordered_xcuitests = [t for t in ALL_XCUITESTS if t in xcuitests]
        ordered_sim_screens = [s for s in ALL_UE_STATES if s in simulator_screens]
        ordered_esdd_stages = sorted(esdd_stages)
        ordered_esdd_tcs = [tc for tc in ALL_ESDD_TCS if tc in esdd_tcs]
        ordered_esdd_screens = [s for s in ALL_UE_STATES if s in esdd_screens]
        if ordered_esdd_tcs and 3 not in ordered_esdd_stages:
            ordered_esdd_stages = sorted(set(ordered_esdd_stages) | {3})
        if ordered_esdd_screens and 4 not in ordered_esdd_stages:
            ordered_esdd_stages = sorted(set(ordered_esdd_stages) | {4})

    if is_release or fm == "full" or diff_unavailable:
        android_unit_and_roborazzi = True
        android_emulator_e2e = True

    run_ios_device_build = gate3_ios_build
    android_release_and_visual = android_unit_and_roborazzi
    run_kmp_ios_xcframework = is_release or fm == "full"

    # PR Fast Lane: compile + unit/JVM-Compose tests + static guardrails only.
    # Heavy Simulator XCUITests, KVM Emulator E2E, R8 Release/Roborazzi, WatchOS Sim,
    # iphoneos secondary build, and Chrome ESDD are consolidated into adaptive Batch E2E
    # and mandatory Release Full E2E unless explicitly opted in via release/full-e2e markers.
    effective_pr_fast = bool(pr_fast and not is_release and fm not in ("full", "release"))
    if effective_pr_fast:
        mode = "pr-fast"
        if gate3_ios_build or run_watchos_sim:
            # Ensure every iOS/Watch PR runs both Swift 6 AntigravityData XCTests and pure xcodebuild compile
            gate1 = True
        ordered_xcuitests = []
        run_live_app_rpc = False
        ordered_sim_screens = []
        run_watchos_sim = False
        run_ios_device_build = False
        ordered_esdd_stages = [1]
        ordered_esdd_tcs = []
        ordered_esdd_screens = []
        esdd_full = False
        android_release_and_visual = False
        android_emulator_e2e = False
        run_kmp_ios_xcframework = False

    if not gate3_ios_build:
        ios_simulator_mode = "skip"
    elif effective_pr_fast:
        ios_simulator_mode = "build-only"
    elif mode in ("release", "full"):
        ios_simulator_mode = "full"
    elif not ordered_xcuitests and not run_live_app_rpc and not ordered_sim_screens:
        ios_simulator_mode = "build-only"
    else:
        ios_simulator_mode = "scoped"

    needs_macos = bool(gate1 or gate3_ios_build or run_watchos_sim)
    needs_android = bool(android_unit_and_roborazzi or android_emulator_e2e)
    skipped_xcuitests = [t for t in ALL_XCUITESTS if t not in ordered_xcuitests]
    skipped_sim_screens = [s for s in ALL_UE_STATES if s not in ordered_sim_screens]

    return {
        "mode": mode,
        "isRelease": is_release,
        "prFast": effective_pr_fast,
        "escalationReasons": escalation_reasons,
        "changedFiles": clean_files,
        "impactedDomains": sorted(domains),
        "fileImpacts": file_impacts,
        "gates": {
            "gate0DocSync": True,
            "gate0CompatGuardrails": gate0_compat_guardrails,
            "gate1SwiftDataTests": gate1,
            "gate2LiveRPC": gate2_live_rpc,
            "gate2V233Capabilities": gate2_v233,
            "gate3IOSBuild": gate3_ios_build,
            "runIOSDeviceBuild": run_ios_device_build,
            "iosSimulatorMode": ios_simulator_mode,
            "runWatchOSSim": run_watchos_sim,
            "runLiveAppRPC": run_live_app_rpc,
            "needsMacOS": needs_macos,
            "needsAndroid": needs_android,
            "androidUnitAndRoborazzi": android_unit_and_roborazzi,
            "androidReleaseAndVisual": android_release_and_visual,
            "androidEmulatorE2E": android_emulator_e2e,
            "runKmpIosXcframework": run_kmp_ios_xcframework,
            "runKmpFullRelease": is_release,
        },
        "xcuitests": ordered_xcuitests,
        "skippedXcuitests": skipped_xcuitests,
        "simulatorScreens": ordered_sim_screens,
        "skippedSimulatorScreens": skipped_sim_screens,
        "esdd": {
            "full": esdd_full,
            "stages": ordered_esdd_stages,
            "testCases": ordered_esdd_tcs,
            "screens": ordered_esdd_screens,
        },
        "android": {
            "needs_android": needs_android,
            "android_unit_and_roborazzi": android_unit_and_roborazzi,
            "android_release_and_visual": android_release_and_visual,
            "android_emulator_e2e": android_emulator_e2e,
        },
    }


def render_markdown_summary(plan: dict[str, Any]) -> str:
    mode = plan["mode"]
    is_release = plan["isRelease"]
    gates = plan["gates"]

    if is_release:
        badge = "🚀 FULL RELEASE E2E (Mandatory 100% Verification)"
    elif mode == "pr-fast":
        badge = "⚡ PR FAST GATE (Compile + Unit/JVM Tests + Static Guardrails; Heavy E2E Batched)"
    elif mode == "full":
        badge = "🛡️ FULL E2E (Core/Global Blast Radius Escalation)"
    else:
        badge = "🎯 IMPACT-SCOPED E2E (Unaffected Cases Skipped)"

    lines = [
        f"## E2E Verification Plan — {badge}",
        "",
        f"- **Mode**: `{mode}` (`isRelease={is_release}`)",
        f"- **Changed Files**: `{len(plan['changedFiles'])}`",
        f"- **Impacted Domains**: `{', '.join(plan['impactedDomains']) or 'none'}`",
        f"- **macOS Runner Required**: `{'YES' if gates['needsMacOS'] else 'NO (fast Ubuntu-only verification)'}`",
        f"- **Android Runner Required**: `{'YES' if gates['needsAndroid'] else 'NO (Android unaffected)'}`",
        f"- **iOS Simulator Mode**: `{gates['iosSimulatorMode']}`",
        f"- **watchOS Simulator Verification**: `{'YES (8 screens W01..W08)' if gates.get('runWatchOSSim') else 'SKIP'}`",
    ]
    if plan["escalationReasons"]:
        lines.append("- **Full/Release Escalation Reasons**:")
        for r in plan["escalationReasons"]:
            lines.append(f"  - {r}")

    lines.extend(
        [
            "",
            "### Gate Execution Matrix",
            "",
            "| Gate | Action | Detail |",
            "| :--- | :--- | :--- |",
            f"| `[Gate 0]` Script Syntax & Doc-Sync Self-Test | ✅ RUN | Always runs (~1s on Ubuntu) |",
            f"| `[Gate 0c]` Static Compatibility Guardrails | {'✅ RUN' if gates.get('gate0CompatGuardrails') else '⏭️ SKIP'} | {'Protocol/Models/Store/Bridge impacted or full' if gates.get('gate0CompatGuardrails') else 'Protocol/Models/Store/Bridge untouched'} |",
            f"| `[Gate 1]` Swift 6 `AntigravityData` XCTests | {'✅ RUN' if gates['gate1SwiftDataTests'] else '⏭️ SKIP'} | {'apps/ios/Packages/AntigravityData impacted or full' if gates['gate1SwiftDataTests'] else 'apps/ios/Packages/AntigravityData untouched'} |",
            f"| `[Gate 2]` Live Connect-RPC + v2.33 Capabilities + Compat Matrix | {'✅ RUN' if (gates['gate2LiveRPC'] or gates['gate2V233Capabilities']) else '⏭️ SKIP'} | LiveRPC/Matrix=`{gates['gate2LiveRPC']}`, v2.33=`{gates['gate2V233Capabilities']}` |",
            f"| `[Gate 3]` Xcode iOS Build (`PocketIon.app`) | {'✅ RUN' if gates['gate3IOSBuild'] else '⏭️ SKIP'} | Mode=`{gates['iosSimulatorMode']}` |",
            f"| `[Gate 3d]` iOS Device Build (`iphoneos arm64`) | {'✅ RUN' if gates.get('runIOSDeviceBuild') else '⏭️ SKIP'} | {'Full/Release/Scoped iOS check' if gates.get('runIOSDeviceBuild') else 'Deferred to Adaptive Batch E2E / Release'} |",
            f"| `[Gate 3c]` Apple Watch Simulator (`PocketIonWatch.app`, W01–W08) | {'✅ RUN' if gates.get('runWatchOSSim') else '⏭️ SKIP'} | {'Watch app/bridge/specs impacted or full' if gates.get('runWatchOSSim') else 'Deferred to Batch E2E / unaffected'} |",
            f"| `[Gate 3b]` Real Simulator XCUITests | {'✅ RUN (' + str(len(plan['xcuitests'])) + '/' + str(len(ALL_XCUITESTS)) + ')' if plan['xcuitests'] else '⏭️ SKIP (0/' + str(len(ALL_XCUITESTS)) + ')'} | {', '.join(f'`{t}`' for t in plan['xcuitests']) or ('Deferred to Adaptive Batch E2E / Release' if plan.get('prFast') else 'None impacted')} |",
            f"| `[Gate 4]` Live Simulator App Connect-RPC Handshake | {'✅ RUN' if gates['runLiveAppRPC'] else '⏭️ SKIP'} | {'Connection/RPC impacted or full' if gates['runLiveAppRPC'] else ('Deferred to Adaptive Batch E2E / Release' if plan.get('prFast') else 'Unaffected')} |",
            f"| `[Gate 5]` Native Simulator UE Screenshots | {'✅ RUN (' + str(len(plan['simulatorScreens'])) + '/13)' if plan['simulatorScreens'] else '⏭️ SKIP (0/13)'} | {', '.join(f'`{s}`' for s in plan['simulatorScreens']) or ('Deferred to Adaptive Batch E2E / Release' if plan.get('prFast') else 'None impacted')} |",
            f"| `[Android A1]` Debug Build + Lint + JVM Unit & Compose E2E | {'✅ RUN' if gates['androidUnitAndRoborazzi'] else '⏭️ SKIP'} | {'apps/android, specs/android, shared/KMP impacted or release' if gates['androidUnitAndRoborazzi'] else 'Android unaffected'} |",
            f"| `[Android A1b]` R8 Release APK/AAB + 16KB + Roborazzi Visual Compare | {'✅ RUN' if gates.get('androidReleaseAndVisual') else '⏭️ SKIP'} | {'Full/Release/Batch E2E' if gates.get('androidReleaseAndVisual') else 'Deferred to Adaptive Batch E2E / Release'} |",
            f"| `[Android A2]` KVM Emulator Instrumented E2E (`connectedDebugAndroidTest`) | {'✅ RUN' if gates['androidEmulatorE2E'] else '⏭️ SKIP'} | {'Full/Release/Batch E2E' if gates['androidEmulatorE2E'] else 'Deferred to Adaptive Batch E2E / Release'} |",
            f"| `[KMP iOS]` KMP iOS Simulator Tests + XCFramework | {'✅ RUN' if (gates.get('runKmpIosXcframework') or gates['runKmpFullRelease']) else '⏭️ SKIP'} | {'Release/Full E2E' if (gates.get('runKmpIosXcframework') or gates['runKmpFullRelease']) else 'JVM runs on PR; iOS Simulator tests consolidated in Batch E2E'} |",
            "",
        ]
    )

    if plan["fileImpacts"]:
        lines.extend(
            [
                "### Changed File → Impact Mapping",
                "",
                "| File | Domain | Rationale |",
                "| :--- | :--- | :--- |",
            ]
        )
        for item in plan["fileImpacts"][:40]:
            lines.append(f"| `{item['file']}` | `{item['domain']}` | {item['reason']} |")
        if len(plan["fileImpacts"]) > 40:
            lines.append(f"| *...and {len(plan['fileImpacts']) - 40} more files* | — | — |")
        lines.append("")

    return "\n".join(lines)


def _git_diff_files(repo_root: Path, base_ref: str, head_ref: str) -> list[str] | None:
    try:
        out = subprocess.check_output(
            ["git", "diff", "--name-only", f"{base_ref}...{head_ref}"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            text=True,
        )
        return [line.strip() for line in out.splitlines() if line.strip()]
    except Exception:
        try:
            out = subprocess.check_output(
                ["git", "diff", "--name-only", base_ref, head_ref],
                cwd=repo_root,
                stderr=subprocess.DEVNULL,
                text=True,
            )
            return [line.strip() for line in out.splitlines() if line.strip()]
        except Exception:
            return None


def _git_working_tree_files(repo_root: Path) -> list[str]:
    files: set[str] = set()
    for cmd in (
        ["git", "diff", "--name-only"],
        ["git", "diff", "--cached", "--name-only"],
        ["git", "ls-files", "--others", "--exclude-standard"],
    ):
        try:
            out = subprocess.check_output(cmd, cwd=repo_root, stderr=subprocess.DEVNULL, text=True)
            for line in out.splitlines():
                if line.strip():
                    files.add(line.strip())
        except Exception:
            pass
    return sorted(files)


def _read_github_context(repo_root: Path) -> dict[str, Any]:
    event_name = os.environ.get("GITHUB_EVENT_NAME", "")
    ref = os.environ.get("GITHUB_REF", "")
    head_ref = os.environ.get("GITHUB_HEAD_REF", "")
    base_ref = os.environ.get("GITHUB_BASE_REF", "")
    sha = os.environ.get("GITHUB_SHA", "HEAD")
    event_path = os.environ.get("GITHUB_EVENT_PATH", "")

    labels: list[str] = []
    title_or_commit = ""
    diff_base: str | None = None
    diff_head: str = sha or "HEAD"

    payload: dict[str, Any] = {}
    if event_path and Path(event_path).exists():
        try:
            payload = json.loads(Path(event_path).read_text(encoding="utf-8"))
        except Exception:
            payload = {}

    if event_name == "pull_request" and "pull_request" in payload:
        pr = payload["pull_request"]
        labels = [l.get("name", "") for l in pr.get("labels", []) if isinstance(l, dict)]
        title_or_commit = pr.get("title", "") or ""
        pr_base_sha = (pr.get("base") or {}).get("sha")
        pr_head_sha = (pr.get("head") or {}).get("sha")
        if pr_base_sha:
            diff_base = pr_base_sha
        elif base_ref:
            diff_base = f"origin/{base_ref}"
        if pr_head_sha:
            # Use the PR's actual head commit rather than the synthetic merge commit (`GITHUB_SHA`)
            # so concurrent merges to `main` never pollute this PR's changed-file impact list.
            diff_head = pr_head_sha
    elif event_name == "push":
        before = payload.get("before", "")
        if before and before != "0" * 40:
            diff_base = before
        else:
            diff_base = "HEAD~1"
        head_commit = payload.get("head_commit") or {}
        title_or_commit = (head_commit.get("message") or "").splitlines()[0] if head_commit.get("message") else ""
    elif event_name == "workflow_dispatch":
        inputs = payload.get("inputs") or {}
        title_or_commit = f"workflow_dispatch({inputs.get('verification_mode', 'full')})"
        diff_base = "HEAD~1"

    if not title_or_commit:
        try:
            title_or_commit = subprocess.check_output(
                ["git", "log", "-1", "--pretty=%s"],
                cwd=repo_root,
                stderr=subprocess.DEVNULL,
                text=True,
            ).strip()
        except Exception:
            title_or_commit = ""

    return {
        "event_name": event_name,
        "ref": ref,
        "head_ref": head_ref,
        "base_ref": base_ref,
        "labels": labels,
        "title_or_commit": title_or_commit,
        "diff_base": diff_base,
        "diff_head": diff_head,
    }


def write_github_outputs(github_output_path: Path, plan: dict[str, Any]) -> None:
    gates = plan["gates"]
    esdd = plan["esdd"]
    browser_tcs = [tc for tc in esdd.get("testCases", []) if tc not in ("TC-15", "TC-16")]
    esdd_needs_browser = bool(esdd.get("full") or browser_tcs or esdd.get("screens"))
    kv = {
        "mode": plan["mode"],
        "is_release": "true" if plan["isRelease"] else "false",
        "pr_fast": "true" if plan.get("prFast", False) else "false",
        "needs_macos": "true" if gates["needsMacOS"] else "false",
        "needs_android": "true" if gates["needsAndroid"] else "false",
        "android_unit_and_roborazzi": "true" if gates["androidUnitAndRoborazzi"] else "false",
        "android_release_and_visual": "true" if gates.get("androidReleaseAndVisual", False) else "false",
        "android_emulator_e2e": "true" if gates["androidEmulatorE2E"] else "false",
        "run_gate0": "true" if gates["gate0DocSync"] else "false",
        "run_compat_guardrails": "true" if gates.get("gate0CompatGuardrails", False) else "false",
        "run_gate1": "true" if gates["gate1SwiftDataTests"] else "false",
        "run_gate2_live_rpc": "true" if gates["gate2LiveRPC"] else "false",
        "run_gate2_v233": "true" if gates["gate2V233Capabilities"] else "false",
        "run_gate3_ios_build": "true" if gates["gate3IOSBuild"] else "false",
        "run_ios_device_build": "true" if gates.get("runIOSDeviceBuild", False) else "false",
        "ios_simulator_mode": gates["iosSimulatorMode"],
        "run_watchos_sim": "true" if gates.get("runWatchOSSim", False) else "false",
        "run_live_app_rpc": "true" if gates["runLiveAppRPC"] else "false",
        "run_kmp_ios_xcframework": "true" if gates.get("runKmpIosXcframework", False) else "false",
        "run_kmp_full_release": "true" if gates["runKmpFullRelease"] else "false",
        "esdd_full": "true" if esdd["full"] else "false",
        "esdd_needs_browser": "true" if esdd_needs_browser else "false",
        "xcuitests_csv": ",".join(plan["xcuitests"]),
        "simulator_screens_csv": ",".join(plan["simulatorScreens"]),
        "changed_file_count": str(len(plan["changedFiles"])),
    }
    with github_output_path.open("a", encoding="utf-8") as fp:
        for k, v in kv.items():
            fp.write(f"{k}={v}\n")


def run_self_tests() -> None:
    """Comprehensive deterministic self-test verifying scoped impact mapping and release enforcement."""
    # 1. Docs-only -> fast Ubuntu only, zero macOS runner, zero Android runner, compat guardrails skipped
    p1 = build_verification_plan(changed_files=["AGENTS.md", "README.md", "docs/images/architecture-dark.svg"])
    assert p1["mode"] == "scoped" and not p1["isRelease"]
    assert p1["gates"]["needsMacOS"] is False
    assert p1["gates"]["needsAndroid"] is False
    assert p1["gates"]["androidUnitAndRoborazzi"] is False
    assert p1["gates"]["androidEmulatorE2E"] is False
    assert p1["gates"]["gate0CompatGuardrails"] is False
    assert p1["gates"]["gate1SwiftDataTests"] is False
    assert p1["gates"]["gate2LiveRPC"] is False
    assert p1["gates"]["iosSimulatorMode"] == "skip"

    # 2. Companion Bridge / Mock Server only -> Gate 0 + Compat Guardrails + Gate 2 only, no macOS
    p2 = build_verification_plan(changed_files=["scripts/mac-companion-bridge.py"])
    assert p2["mode"] == "scoped"
    assert p2["gates"]["needsMacOS"] is False
    assert p2["gates"]["needsAndroid"] is False
    assert p2["gates"]["gate0CompatGuardrails"] is True
    assert p2["gates"]["gate2LiveRPC"] is True and p2["gates"]["gate2V233Capabilities"] is True
    assert p2["gates"]["iosSimulatorMode"] == "skip"

    # 3. Swift XCTests only -> Gate 1 only, skip Xcode/Simulator and compat static guardrails
    p3 = build_verification_plan(changed_files=["apps/ios/Packages/AntigravityData/Tests/AntigravityDataTests/AntigravityProtocolTests.swift"])
    assert p3["mode"] == "scoped"
    assert p3["gates"]["needsMacOS"] is True
    assert p3["gates"]["needsAndroid"] is False
    assert p3["gates"]["gate0CompatGuardrails"] is False
    assert p3["gates"]["gate1SwiftDataTests"] is True
    assert p3["gates"]["gate3IOSBuild"] is False
    assert p3["gates"]["iosSimulatorMode"] == "skip"

    # 4. Pure Markdown parser / ResilientCodable -> Gate 0 compat guardrails + Gate 1 + build-only (zero simulator boot!)
    p4 = build_verification_plan(changed_files=["apps/ios/Packages/AntigravityData/Sources/AntigravityData/Models/AntigravityMarkdownParser.swift"])
    assert p4["mode"] == "scoped"
    assert p4["gates"]["gate0CompatGuardrails"] is True
    assert p4["gates"]["gate1SwiftDataTests"] is True
    assert p4["gates"]["iosSimulatorMode"] == "build-only"
    assert p4["xcuitests"] == [] and p4["simulatorScreens"] == []

    p4b = build_verification_plan(changed_files=["apps/ios/Packages/AntigravityData/Sources/AntigravityData/Models/ResilientCodable.swift"])
    assert p4b["mode"] == "scoped"
    assert p4b["gates"]["gate0CompatGuardrails"] is True
    assert p4b["gates"]["gate1SwiftDataTests"] is True
    assert p4b["gates"]["iosSimulatorMode"] == "build-only"

    # 5. Single UI screen (Automations) -> ONLY Automations XCUITest + UE06 screen, compat guardrails skipped!
    p5 = build_verification_plan(changed_files=["apps/ios/App/ViewControllers/Automations/AutomationsViewController.swift"])
    assert p5["mode"] == "scoped"
    assert p5["gates"]["gate0CompatGuardrails"] is False
    assert p5["gates"]["gate1SwiftDataTests"] is False
    assert p5["gates"]["gate2LiveRPC"] is False
    assert p5["gates"]["iosSimulatorMode"] == "scoped"
    assert p5["xcuitests"] == ["testAutomationsCreateWithPromptDraftFlow"]
    assert p5["simulatorScreens"] == ["UE06_AUTOMATIONS"]
    assert p5["gates"]["runLiveAppRPC"] is False
    assert p5["esdd"]["testCases"] == ["TC-06"]
    assert p5["esdd"]["screens"] == ["UE06_AUTOMATIONS"]

    # 6. TurnDiffReview only -> build + UE12 screenshot only, zero XCUITests!
    p6 = build_verification_plan(changed_files=["apps/ios/App/ViewControllers/Inspector/TurnDiffReviewViewController.swift"])
    assert p6["mode"] == "scoped"
    assert p6["gates"]["gate0CompatGuardrails"] is False
    assert p6["gates"]["iosSimulatorMode"] == "scoped"
    assert p6["xcuitests"] == []
    assert p6["simulatorScreens"] == ["UE12_TURN_DIFF_REVIEW"]

    # 7. Live Activity widget only -> build + UE13 screenshot only
    p7 = build_verification_plan(changed_files=["apps/ios/Extensions/LiveActivity/AntigravityLiveActivityWidget.swift"])
    assert p7["mode"] == "scoped"
    assert p7["gates"]["gate0CompatGuardrails"] is False
    assert p7["xcuitests"] == []
    assert p7["simulatorScreens"] == ["UE13_LIVE_ACTIVITY_SPEC"]

    # 8. Share extension only -> build-only, zero simulator boot
    p8 = build_verification_plan(changed_files=["apps/ios/Extensions/Share/AntigravityShareViewController.swift"])
    assert p8["mode"] == "scoped"
    assert p8["gates"]["iosSimulatorMode"] == "build-only"

    # 9. KMP shared / Android only -> skipped by macOS workflow; triggers Android lane; umbrella facade -> build-only + Android
    p9 = build_verification_plan(changed_files=["shared/core-model/src/commonMain/kotlin/dev/antigravity/shared/model/CascadeModels.kt"])
    assert p9["mode"] == "scoped"
    assert p9["gates"]["needsMacOS"] is False
    assert p9["gates"]["needsAndroid"] is True
    assert p9["gates"]["androidUnitAndRoborazzi"] is True
    assert p9["gates"]["androidEmulatorE2E"] is False
    assert p9["android"]["needs_android"] is True
    assert p9["gates"]["gate0CompatGuardrails"] is False

    p9a = build_verification_plan(changed_files=["apps/android/app/src/main/kotlin/MainActivity.kt"])
    assert p9a["mode"] == "scoped"
    assert p9a["gates"]["needsMacOS"] is False
    assert p9a["gates"]["needsAndroid"] is True
    assert p9a["gates"]["androidUnitAndRoborazzi"] is True
    assert p9a["gates"]["androidEmulatorE2E"] is True
    assert p9a["android"] == {
        "needs_android": True,
        "android_unit_and_roborazzi": True,
        "android_release_and_visual": True,
        "android_emulator_e2e": True,
    }
    assert p9a["gates"]["gate0CompatGuardrails"] is False

    p9b = build_verification_plan(changed_files=["shared/umbrella/src/commonMain/kotlin/dev/antigravity/shared/AntigravitySharedFacade.kt"])
    assert p9b["mode"] == "scoped"
    assert p9b["gates"]["iosSimulatorMode"] == "build-only"
    assert p9b["gates"]["needsAndroid"] is True
    assert p9b["gates"]["androidUnitAndRoborazzi"] is True

    p9c = build_verification_plan(changed_files=["specs/android/esdd-android-ir.json"])
    assert p9c["mode"] == "scoped"
    assert p9c["gates"]["needsMacOS"] is False
    assert p9c["gates"]["needsAndroid"] is True
    assert p9c["gates"]["androidUnitAndRoborazzi"] is True
    assert p9c["gates"]["androidEmulatorE2E"] is False

    p9d = build_verification_plan(changed_files=["README.md"])
    assert p9d["mode"] == "scoped"
    assert p9d["gates"]["needsMacOS"] is False
    assert p9d["gates"]["needsAndroid"] is False

    p9e = build_verification_plan(
        changed_files=[
            ".github/workflows/android-verify.yml",
            "verification/android_visual_compare.py",
        ]
    )
    assert p9e["mode"] == "scoped"
    assert p9e["gates"]["needsMacOS"] is False
    assert p9e["gates"]["needsAndroid"] is True
    assert p9e["gates"]["androidUnitAndRoborazzi"] is True
    assert p9e["gates"]["androidEmulatorE2E"] is False

    # 10. Multi-file union (Automations + Create Project)
    p10 = build_verification_plan(
        changed_files=[
            "apps/ios/App/ViewControllers/Automations/AutomationsViewController.swift",
            "apps/ios/App/ViewControllers/Projects/CreateProjectSheetView.swift",
        ]
    )
    assert p10["mode"] == "scoped"
    assert p10["xcuitests"] == [
        "testAutomationsCreateWithPromptDraftFlow",
    ]
    assert p10["simulatorScreens"] == ["UE05_CREATE_PROJECT", "UE06_AUTOMATIONS"]

    # 11. Core global file -> auto-escalated to full
    p11 = build_verification_plan(changed_files=["apps/ios/SharedUI/DesignSystem/AntigravityTheme.swift"])
    assert p11["mode"] == "full" and not p11["isRelease"]
    assert p11["gates"]["gate0CompatGuardrails"] is True
    assert p11["xcuitests"] == ALL_XCUITESTS
    assert p11["simulatorScreens"] == ALL_UE_STATES

    # 12. Unmapped new Swift file -> conservative escalation to full
    p12 = build_verification_plan(changed_files=["apps/ios/App/NewExperimental/FutureFeature.swift"])
    assert p12["mode"] == "full"
    assert p12["xcuitests"] == ALL_XCUITESTS

    # 13. Release triggers (tag, release branch, GitHub release event, label, commit marker, version bump)
    release_cases = [
        {"changed_files": ["README.md"], "ref": "refs/tags/v2.1.0"},
        {"changed_files": ["README.md"], "ref": "refs/heads/release/2.1.0"},
        {"changed_files": ["README.md"], "event_name": "release"},
        {"changed_files": ["README.md"], "labels": ["release"]},
        {"changed_files": ["README.md"], "title_or_commit": "chore(release): cut v2.1.0"},
        {"changed_files": ["README.md"], "title_or_commit": "fix(ui): polish [full-e2e]"},
        {"changed_files": ["README.md"], "version_bump_detected": True},
        {"changed_files": ["README.md"], "force_mode": "release"},
    ]
    for idx, kwargs in enumerate(release_cases, start=1):
        pr = build_verification_plan(**kwargs)
        assert pr["mode"] == "release" and pr["isRelease"] is True, f"Release case #{idx} failed: {pr}"
        assert pr["gates"]["needsMacOS"] is True
        assert pr["gates"]["needsAndroid"] is True
        assert pr["gates"]["androidUnitAndRoborazzi"] is True
        assert pr["gates"]["androidEmulatorE2E"] is True
        assert pr["android"] == {
            "needs_android": True,
            "android_unit_and_roborazzi": True,
            "android_release_and_visual": True,
            "android_emulator_e2e": True,
        }
        assert pr["gates"]["gate0CompatGuardrails"] is True
        assert pr["gates"]["gate1SwiftDataTests"] is True
        assert pr["gates"]["gate2LiveRPC"] is True
        assert pr["gates"]["gate2V233Capabilities"] is True
        assert pr["gates"]["iosSimulatorMode"] == "full"
        assert pr["gates"]["runLiveAppRPC"] is True
        assert pr["gates"]["runKmpFullRelease"] is True
        assert pr["xcuitests"] == ALL_XCUITESTS
        assert pr["simulatorScreens"] == ALL_UE_STATES
        assert pr["esdd"]["full"] is True
        assert pr["esdd"]["testCases"] == ALL_ESDD_TCS
        assert pr["esdd"]["screens"] == ALL_UE_STATES

    # 14. Verify ALL_XCUITESTS matches AntigravityInteractiveUITests.swift method names 1:1
    repo_root = Path(__file__).resolve().parents[1]
    uitest_swift = repo_root / "tests" / "ios-ui" / "AntigravityInteractiveUITests.swift"
    if uitest_swift.exists():
        swift_methods = re.findall(r"func\s+(test\w+)\s*\(\)", uitest_swift.read_text(encoding="utf-8"))
        assert swift_methods == ALL_XCUITESTS, (
            f"ALL_XCUITESTS drift detected!\n  Swift:   {swift_methods}\n  Planner: {ALL_XCUITESTS}"
        )

    # 15. CI planner, workflow YAML, and ESDD Stage 1 inspector -> fast Ubuntu only (zero macOS, zero Chrome)
    p15 = build_verification_plan(
        changed_files=[
            "verification/e2e_impact_planner.py",
            ".github/workflows/macos-xcode-verify.yml",
            "verification/esdd_inspector.py",
            "AGENTS.md",
        ]
    )
    assert p15["mode"] == "scoped" and not p15["isRelease"]
    assert p15["gates"]["needsMacOS"] is False
    assert p15["gates"]["needsAndroid"] is False
    assert p15["gates"]["iosSimulatorMode"] == "skip"
    assert p15["gates"]["gate0CompatGuardrails"] is True
    assert p15["esdd"]["full"] is False
    assert p15["esdd"]["stages"] == [1]
    assert p15["esdd"]["testCases"] == [] and p15["esdd"]["screens"] == []

    # 16. Settings / Customizations UI & ReviewAndSettings store -> include Appearance Mode XCUITest
    p16 = build_verification_plan(
        changed_files=[
            "apps/ios/App/ViewControllers/Pairing/RemotePairingViewController.swift",
            "apps/ios/App/ViewControllers/Pairing/CustomizationsSettingsView.swift",
        ]
    )
    assert p16["mode"] == "scoped" and not p16["isRelease"]
    assert p16["gates"]["iosSimulatorMode"] == "scoped"
    assert p16["xcuitests"] == [
        "testOfflineHostRecoveryAndSettingsAttribution",
        "testAppearanceModeSwitchingLightAndDarkInSettingsAndChat",
        "testWelcomeSheetDismissAndPairingTransitionKeepsHomeInteractive",
    ]

    p16b = build_verification_plan(
        changed_files=[
            "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/AntigravitySessionStore+ReviewAndSettings.swift",
        ]
    )
    assert p16b["mode"] == "scoped"
    assert "testAppearanceModeSwitchingLightAndDarkInSettingsAndChat" in p16b["xcuitests"]
    assert "testDisplayOptionsPopoverDismissAndStoreSync" in p16b["xcuitests"]

    # 17. Display Options sheet (UE02) -> scoped Display Options XCUITest + UE02 screen
    p17 = build_verification_plan(
        changed_files=["apps/ios/App/ViewControllers/Home/DisplayOptionsSheetView.swift"]
    )
    assert p17["mode"] == "scoped" and not p17["isRelease"]
    assert p17["gates"]["iosSimulatorMode"] == "scoped"
    assert p17["xcuitests"] == ["testDisplayOptionsPopoverDismissAndStoreSync"]
    assert p17["simulatorScreens"] == ["UE02_DISPLAY_OPTIONS"]

    # 18. Apple Watch app only -> macOS Watch Simulator verification (iOS build-only, zero iOS XCUITests, zero Android)
    p18 = build_verification_plan(
        changed_files=["apps/ios/Watch/Views/WatchSessionsListView.swift"]
    )
    assert p18["mode"] == "scoped" and not p18["isRelease"]
    assert p18["gates"]["needsMacOS"] is True
    assert p18["gates"]["needsAndroid"] is False
    assert p18["gates"]["runWatchOSSim"] is True
    assert p18["gates"]["iosSimulatorMode"] == "build-only"

    # 19. PR Fast Lane: iOS + Android + shared change -> Swift tests + pure iOS compile (build-only) + Android debug/unit, ZERO simulator/emulator/R8/Chrome
    p19 = build_verification_plan(
        changed_files=[
            "apps/ios/App/Navigation/AntigravityShellController.swift",
            "apps/android/app/src/main/kotlin/MainActivity.kt",
            "shared/core-domain/src/commonMain/kotlin/Store.kt",
        ],
        pr_fast=True,
    )
    assert p19["mode"] == "pr-fast" and p19["prFast"] is True and not p19["isRelease"]
    assert p19["gates"]["needsMacOS"] is True
    assert p19["gates"]["gate1SwiftDataTests"] is True
    assert p19["gates"]["gate3IOSBuild"] is True
    assert p19["gates"]["iosSimulatorMode"] == "build-only"
    assert p19["gates"]["runIOSDeviceBuild"] is False
    assert p19["gates"]["runWatchOSSim"] is False
    assert p19["gates"]["runLiveAppRPC"] is False
    assert p19["xcuitests"] == [] and p19["simulatorScreens"] == []
    assert p19["gates"]["needsAndroid"] is True
    assert p19["gates"]["androidUnitAndRoborazzi"] is True
    assert p19["gates"]["androidReleaseAndVisual"] is False
    assert p19["gates"]["androidEmulatorE2E"] is False
    assert p19["gates"]["runKmpIosXcframework"] is False
    assert p19["esdd"]["stages"] == [1] and p19["esdd"]["testCases"] == [] and p19["esdd"]["screens"] == []

    # 20. PR Fast Lane MUST automatically yield to full-e2e / release label or release branch
    p20 = build_verification_plan(
        changed_files=["apps/ios/App/Views/Composer/VoiceRecordingToolbarView.swift"],
        pr_fast=True,
        labels=["full-e2e"],
    )
    assert p20["mode"] == "release" and p20["isRelease"] is True and p20["prFast"] is False
    assert p20["gates"]["iosSimulatorMode"] == "full"
    assert p20["gates"]["runIOSDeviceBuild"] is True
    assert p20["gates"]["androidReleaseAndVisual"] is True
    assert p20["gates"]["androidEmulatorE2E"] is True
    assert p20["gates"]["runKmpIosXcframework"] is True

    # 21. Directory prefix rules prevent newly added UI/model files from triggering full escalation
    p21 = build_verification_plan(
        changed_files=[
            "apps/ios/App/Views/Composer/VoiceRecordingToolbarView.swift",
            "apps/ios/App/ViewControllers/Automations/AutomationDetailAndEditView.swift",
        ]
    )
    assert p21["mode"] == "scoped" and not p21["isRelease"]
    assert p21["gates"]["iosSimulatorMode"] == "scoped"

    # 22. Dedicated iPhone Duo / release / history-guard workflow YAML edits never hijack macOS runner slots
    p22 = build_verification_plan(
        changed_files=[
            ".github/workflows/ios-duo-e2e.yml",
            ".github/workflows/history-guard.yml",
            ".github/workflows/ios-release.yml",
            ".github/workflows/ios-appstore-ops.yml",
            ".github/workflows/release.yml",
        ],
        pr_fast=True,
    )
    assert not p22["gates"]["needsMacOS"]
    assert p22["gates"]["iosSimulatorMode"] == "skip"

    # 23. A CI Xcode toolchain switch must prove the app still compiles (PR fast: Swift tests + build-only)
    p23 = build_verification_plan(changed_files=["scripts/select-xcode.sh"], pr_fast=True)
    assert p23["gates"]["needsMacOS"]
    assert p23["gates"]["gate1SwiftDataTests"]
    assert p23["gates"]["iosSimulatorMode"] == "build-only"

    print("✓ e2e_impact_planner self-test PASSED (23/23 scenarios + PR-fast lane + Watch/Android scoping + 8/8 release triggers + compat-guardrails scoping + XCUITest parity verified)")


def main() -> int:
    parser = argparse.ArgumentParser(description="Impact-Scoped E2E Planner & Release Full-E2E Enforcer")
    parser.add_argument("--self-test", action="store_true", help="Run built-in unit self-tests")
    parser.add_argument("--mode", choices=["auto", "full", "release"], default=os.environ.get("ANTIGRAVITY_E2E_MODE", "auto"))
    parser.add_argument("--release", action="store_true", help="Shorthand for --mode release")
    parser.add_argument("--full", action="store_true", help="Shorthand for --mode full")
    parser.add_argument(
        "--pr-fast",
        action="store_true",
        default=os.environ.get("ANTIGRAVITY_PR_FAST", "").strip().lower() in ("1", "true", "yes"),
        help="PR Fast Lane: compile + unit/JVM tests + static guardrails only (defers heavy simulators/R8/Chrome E2E unless release/full-e2e triggered)",
    )
    parser.add_argument("--base", default=None, help="Git base ref/SHA for diff")
    parser.add_argument("--head", default=None, help="Git head ref/SHA for diff")
    parser.add_argument("--include-working-tree", action="store_true", help="Include uncommitted local changes")
    parser.add_argument("--changed-files", nargs="*", default=None, help="Explicit list of changed files (overrides git diff)")
    parser.add_argument("--plan-out", default=None, help="Write JSON verification plan to path")
    parser.add_argument("--markdown-out", default=None, help="Write Markdown summary to path")
    parser.add_argument("--github-output", default=None, help="Append key=value outputs to GITHUB_OUTPUT")
    parser.add_argument("--github-step-summary", default=None, help="Append Markdown summary to GITHUB_STEP_SUMMARY")
    parser.add_argument("--quiet", action="store_true", help="Do not print plan JSON to stdout")
    args = parser.parse_args()

    if args.self_test:
        run_self_tests()
        return 0

    repo_root = Path(__file__).resolve().parents[1]
    force_mode = "release" if args.release else ("full" if args.full else args.mode)
    gh = _read_github_context(repo_root)

    # On manual workflow_dispatch, respect verification_mode input if provided via env
    wf_input_mode = os.environ.get("VERIFICATION_MODE_INPUT", "").strip().lower()
    if wf_input_mode in ("auto", "full", "release") and force_mode == "auto":
        force_mode = wf_input_mode

    diff_base = args.base or gh["diff_base"]
    diff_head = args.head or gh["diff_head"]
    diff_unavailable = False
    version_bump = False

    if args.changed_files is not None:
        changed_files = list(args.changed_files)
    else:
        if not diff_base:
            # Local invocation fallback: diff against origin/main if present, else HEAD~1
            for candidate in ("origin/main", "main", "HEAD~1"):
                try:
                    subprocess.check_output(["git", "rev-parse", "--verify", candidate], cwd=repo_root, stderr=subprocess.DEVNULL)
                    diff_base = candidate
                    break
                except Exception:
                    continue
        if diff_base:
            diff_files = _git_diff_files(repo_root, diff_base, diff_head)
            if diff_files is None:
                diff_unavailable = True
                changed_files = []
            else:
                changed_files = diff_files
                version_bump = detect_version_bump_in_git_diff(
                    repo_root,
                    diff_base,
                    diff_head,
                    include_working_tree=args.include_working_tree,
                )
        else:
            diff_unavailable = True
            changed_files = []

        if args.include_working_tree:
            changed_files = sorted(set(changed_files) | set(_git_working_tree_files(repo_root)))

    plan = build_verification_plan(
        changed_files=changed_files,
        force_mode=force_mode,
        pr_fast=args.pr_fast,
        event_name=gh["event_name"],
        ref=gh["ref"],
        head_ref=gh["head_ref"],
        base_ref=gh["base_ref"],
        labels=gh["labels"],
        title_or_commit=gh["title_or_commit"],
        version_bump_detected=version_bump,
        diff_unavailable=diff_unavailable and force_mode == "auto" and not changed_files,
    )

    md = render_markdown_summary(plan)

    if args.plan_out:
        out_p = Path(args.plan_out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(json.dumps(plan, indent=2) + "\n", encoding="utf-8")

    if args.markdown_out:
        md_p = Path(args.markdown_out)
        md_p.parent.mkdir(parents=True, exist_ok=True)
        md_p.write_text(md + "\n", encoding="utf-8")

    if args.github_output:
        write_github_outputs(Path(args.github_output), plan)

    if args.github_step_summary:
        with Path(args.github_step_summary).open("a", encoding="utf-8") as fp:
            fp.write(md + "\n")

    if not args.quiet:
        print(md)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
