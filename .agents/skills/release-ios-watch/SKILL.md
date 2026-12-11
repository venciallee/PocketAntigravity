---
name: release-ios-watch
description: One-click release build and TestFlight upload for PocketIon iOS + embedded Apple Watch App (PocketIonWatch + PocketIonWatchWidgets) with Watch manifest/embedding pre-flight checks and automatic Full E2E green gate. Use when the user asks to release iOS and Apple Watch app together, ship Watch app updates to TestFlight, or says "一键打包发布 iOS + Apple Watch" / "iOS 和手表发版".
---
# Release iOS + Apple Watch App

> **Current status: the watch app is NOT shipped.** `PocketIonWatch` is not embedded in the iOS app, so `ios-release.yml` uploads an iPhone-only build (3 targets) and its dry-run asserts there is no `Watch/` folder. To ship the watch app, re-add `- target: PocketIonWatch` / `embed: true` to the `PocketIon` dependencies in `project.yml`, restore the two `Watch/…/PrivacyInfo.xcprivacy` checks in `ios-release.yml`, and keep App Intent metadata free of the word "Apple" (ITMS-90626). The steps below apply once that is done.

Verify embedded watchOS targets (`PocketIonWatch` + `PocketIonWatchWidgets`) and trigger a unified iOS + Apple Watch TestFlight release via `ios-release.yml`.

## Steps

1. **Watch pre-flight**: Confirm `project.yml` embeds Watch targets with `SKIP_INSTALL: YES` and lint manifests:
   ```bash
   git status -s && cat VERSION
   grep -q "target: PocketIonWatch" project.yml && grep -q "target: PocketIonWatchWidgets" project.yml
   plutil -lint apps/ios/App/Resources/PrivacyInfo.xcprivacy apps/ios/Config/ExportOptions.plist
   ```
2. **Trigger release** (`ios-release.yml` archives all 5 targets including `PocketIonWatch.app` and `PocketIonWatchWidgets.appex`, and auto-runs `batch-e2e.yml` in `release` mode covering WatchOS Simulator E2E W01-W08):
   ```bash
   gh workflow run ios-release.yml --ref main -f upload_testflight=true
   ```
   Or push a tag:
   ```bash
   git tag -a release-ios-vX.Y.Z -m "iOS + Watch Release vX.Y.Z" && git push origin release-ios-vX.Y.Z
   ```
3. **Hand off**: Run `gh run list --workflow=ios-release.yml --limit 3`, return the run URL, and remind the user to approve the `ios-production` Environment gate once E2E passes.

## Notes

- Apple distributes Watch apps embedded inside the iOS `.ipa` (`Products/Applications/PocketIon.app/Watch/`); versions stay locked to `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION`.
- Use `-f upload_testflight=false` for an unsigned dry-run that still asserts all 5 embedded `PrivacyInfo.xcprivacy` files.
