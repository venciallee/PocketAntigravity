---
name: brand-identity
description: End-to-end guide and workflow for updating Pocket AGY (PocketAntigravity) brand identity — app icons, monochrome marks, color palettes, launch/splash screens, display name, bundle ID, deep-link schemes, in-app brand copy, store assets, and App Store 5.2.2 trademark compliance across iOS, Live Activity, Share Extension, Apple Watch, Android, and docs.
---

# Brand Identity & Visual Asset Update Skill

Use this skill whenever designing, updating, or auditing any Pocket AGY brand element — app icons, brand colors, launch/splash screens, display name, bundle/application IDs, deep-link schemes, copyright/trademark copy, or store/README visuals.

## 1. Core Principles

1. **Make Things Simple and Safe (`AGENTS.md` Rule 0)**:
   - Favor clean geometry, calm tech contrast, WCAG AA legibility (`>= 4.5:1`) in Dark (Matte OLED Obsidian) and Light (Porcelain) modes, and crisp silhouettes down to 16pt Dynamic Island, 24dp Android status bars, and 40mm Apple Watch complications.
2. **Visual Proposals Before Major Redesigns**:
   - Before replacing the app icon direction, brand palette, or launch visual language, share 2–3 concrete visual mockups / side-by-side comparison previews for user sign-off before editing repository assets.
3. **Cross-Platform Parity & Zero Corporate Traces (`AGENTS.md` Rules 1 & 2)**:
   - Ship brand updates simultaneously across iOS, Live Activity, Share Extension, Apple Watch / Complications, Android (app, notifications, Glance widget), and store graphics in one PR, with zero employer/corporate traces anywhere.

## 2. Workflow A — App Icons & Monochrome Marks (SSOT)

`assets/brand/` is the **single source of truth** for all brand icons. **Never hand-edit derived outputs**: generated PNGs (`AppIcon*`, `LaunchLogo*`, `AntigravityAppIconPreview*`, Watch `AppIcon`, Android mipmaps, `ic_brand_badge`, `docs/store/google-play/ic_play_store_512.png`), Android launcher/status XML (`ic_launcher_*`, `ic_stat_brand`), or generated Swift brand mark in `apps/ios/SharedUI/Brand/`.

1. **Edit only master files in `assets/brand/`**:
   - `assets/brand/icon-spec.json`: canvas gradients (default & dark), glow/bloom, Android adaptive safe scale/halo, `androidSplashIconBackground`, `vectorBadgeAccentColor`, and `launchLogoRimColor`.
   - `assets/brand/app-icon.svg`: 1024×1024 full-color master (or drop optional raster/dark overrides `app-icon.png`, `app-icon-dark.svg`, `app-icon-dark.png` declared in `icon-spec.json`).
   - `assets/brand/app-icon-monochrome.svg`: 1024×1024 single-color silhouette driving iOS Tinted icons, Apple vector marks (Live Activity, Dynamic Island, Share, Watch, Complications), Android Monochrome themed icons, and 24dp status-bar/Live Update notification glyphs.
2. **Sync & verify**:
   - Full sync (all deterministic XML/Swift + all 20 raster PNGs): `python3 scripts/render-brand-icons.py` (macOS Swift renderer on Darwin; Chromium fallback on Linux).
   - Vector/code-only sync: `python3 scripts/render-brand-icons.py --vectors-only`.
   - Drift gate (enforced in CI by `verification/esdd_inspector.py`): `python3 scripts/render-brand-icons.py --check`.
3. **Visual QA & UI Reuse**:
   - Inspect rendered iOS Default/Dark/Tinted, `LaunchLogo@3x`, Watch `AppIcon`, and Google Play 512×512 PNGs for crisp edges, safe-zone centering, and opaque 1024×1024 sRGB compliance on launcher icons.
   - For any new brand surface, reuse the SSOT primitives in `apps/ios/SharedUI/Brand/` (compiled into all 5 Apple targets), `apps/android/core-ui/` (brand badge/glyph), and `apps/android/core-platform/` (`ic_stat_brand`) instead of ad-hoc icons.

## 3. Workflow B — Color Palette, Themes & Launch/Splash Surfaces

1. **Synchronize semantic color tokens**: Update iOS/Extensions (`apps/ios/SharedUI/DesignSystem/`), Apple Watch pure-OLED theme (`apps/ios/Watch/Theme/`), and Android M3/Material You theme (`apps/android/core-ui/`) together; keep semantic status hues (`running`, `waiting`, `done`, `error`) locked even when Android Dynamic Color is active.
2. **Synchronize cold-start launch/splash surfaces**: Align `apps/ios/App/Resources/Assets.xcassets/LaunchBackground.colorset/Contents.json` (`UILaunchScreen` in `project.yml`) and Android `values*/themes.xml` (`apps/android/app/src/main/res/`) with canvas colors; update `assets/brand/icon-spec.json` (`androidSplashIconBackground`, `vectorBadgeAccentColor`, canvas gradients) and re-run `python3 scripts/render-brand-icons.py`.

## 4. Workflow C — Name, Copy, Identifiers & Trademark Compliance

1. **App Store Guideline 5.2.2 & Trademark Guardrails (Non-Negotiable)**:
   - Keep artwork 100% original — never add official third-party logos, `.icns` extractors, or `*official*` files (blocked by `verification/esdd_inspector.py`).
   - Present the app as an independent, unofficial third-party companion (never impersonate Google LLC, never use bare `"Antigravity"` as display name, `dev.antigravity` as public bundle/application ID, or bare `antigravity://` / legacy `agpocket://` as primary deep-link scheme).
   - Keep nominative fair-use disclaimers intact across `NOTICE`, `project.yml` (`NSHumanReadableCopyright`), `README.md`, `PRIVACY.md`, and in-app `card-about-copyright` on both iOS and Android.
2. **Synchronize identifiers, copy & showcase**:
   - **Apple**: Update `project.yml` (`CFBundleDisplayName`, `CFBundleName`, `PRODUCT_NAME`, `NSHumanReadableCopyright`, `CFBundleURLSchemes`, `NSUserActivityTypes`, permission descriptions across all 5 targets) and `apps/ios/Config/LocalSigning.xcconfig` (`ANTIGRAVITY_BUNDLE_PREFIX`), then re-sync via `scripts/sync-xcode.sh`.
   - **Android**: Update `apps/android/app/build.gradle.kts` (`applicationId`), `apps/android/app/src/main/AndroidManifest.xml` (deep-link scheme), and localized `strings.xml` (`values/` & `values-zh-rCN/`).
   - **In-app, legal & store visuals**: Update brand strings across Welcome/Settings (`card-about-copyright`), Live Activity, Share Extension, Watch/Complications/Intents, Android Glance widget, `NOTICE`, `PRIVACY.md`, `README.md`, and `docs/ANDROID_PLAY_RELEASE.md`. After major visual or naming refreshes, run `.github/workflows/visual-showcase-release.yml` to refresh `README.md` screenshots.
   - **Aligned assertions**: If the user explicitly authorizes changing the display name, bundle prefix, or deep-link scheme, update matching checks in `verification/esdd_inspector.py`, `verification/verify_watch_esdd.py`, and UI/E2E tests in the same PR without weakening App Store 5.2.2 guardrails.

## 5. Verification Checklist

1. `python3 scripts/render-brand-icons.py --check` — zero SSOT drift and all 20 raster PNGs present.
2. `python3 verification/verify_doc_hygiene.py --auto-diff` — zero broken links, bloat, or doc-hygiene violations.
3. `./scripts/verify.py --auto` — validates `verification/esdd_inspector.py` (1024×1024 opaque RGB AppIcon & App Store 5.2.2 checks) plus impacted platform gates (and `verification/verify_watch_esdd.py` when Watch assets/theme change).
4. Complete the full PR & CI loop (`AGENTS.md` Rule 3) before merging.
