---
name: brand-identity
description: End-to-end guide and workflow for updating PocketIon brand identity — app icons, monochrome marks, color palettes, launch/splash screens, display name, bundle ID, deep-link schemes, in-app brand copy, store assets, and App Store 5.2.2 trademark compliance across iOS, Live Activity, Share Extension, Apple Watch, Android, and docs.
---

# Brand Identity & Visual Asset Update Skill

Use this skill whenever designing, updating, or auditing any PocketIon brand element — app icons, brand colors, launch/splash screens, display name, bundle/application IDs, deep-link schemes, copyright/trademark copy, or store/README visuals.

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

Current brand baseline: **Obsidian Dark** (`#090A0D` canvas, `#121621` card, `#8EB4FF` Ion Blue CTA) and **Ion Porcelain Light** (`#F3F5FA` canvas, `#FFFFFF` card, `#0B0E17` Obsidian Ink / active pill, `#255CE6` Ion Cobalt CTA).

1. **Token-only mobile theme updates (zero UE or Liquid Glass layout changes)**:
   - Update only the centralized semantic theme tokens in `apps/ios/SharedUI/DesignSystem/` (SwiftUI tokens + `UIKit Dynamic Bridge Helpers`), `apps/android/core-ui/` (`ObsidianDark`, `ObsidianLight`, and extended color defaults), and `apps/ios/Watch/Theme/` if Watch accents change.
   - Do **not** modify UE screen layouts or iOS 26 Liquid Glass modifiers when the user only requests a color/theme refresh — native sheets automatically inherit `surfaceSheet` / `surfaceSheetGroup` / `accentPeriwinkle` with preserved translucency.
   - Preserve invariants: lock semantic status hues (`running`, `waiting`, `done`, `merged`, `error`) even when Android Dynamic Color is active, keep WCAG AA contrast (`>= 4.5:1`), keep dark surface elevation strictly monotonic (`canvasObsidian < surfaceObsidian < surfaceCard < surfaceElevated < surfacePopover`), and sync the expected dark/light canvas & accent hex assertions in Android's design-system unit test (`apps/android/app/src/test/`).
2. **Synchronize official website & privacy page (`apps/web/` & `site/`)**:
   - Update the `:root` (Light) and `.dark` (Dark) CSS variables in `apps/web/src/index.css`, `<meta name="theme-color">` in `apps/web/index.html`, and `site/privacy.html`; all web components consume `brand-*` Tailwind tokens mapped to those CSS variables.
   - When the primary canvas/card palette changes substantially, refresh the paired dark/light simulator screenshots in `docs/images/screenshots/{ios,android}/` used by the interactive device showcase.
3. **Synchronize cold-start launch/splash surfaces**:
   - **iOS**: Align `apps/ios/App/Resources/LaunchScreen.storyboard` (`UILaunchStoryboardName: LaunchScreen` in `project.yml`), unpacked `1x`/`@2x`/`@3x` bundle PNGs in `apps/ios/App/Resources/LaunchArtwork/` (avoids the iOS `SplashBoard` `Assets.car` fresh-install white flash), and `LaunchBackground.colorset`.
   - **Android**: Align the dark launch drawable and `values*/themes.xml` in `apps/android/app/src/main/res/` with the dark canvas color.
   - **Icon SSOT**: If launcher/splash icon accents change, update `assets/brand/icon-spec.json` (`androidSplashIconBackground`, `vectorBadgeAccentColor`, canvas gradients) and run `python3 scripts/render-brand-icons.py`.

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
