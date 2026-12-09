---
name: release-ios
description: One-click iOS Release build, cloud signing via App Store Connect API, and TestFlight upload for PocketIon with automatic Full E2E green gate. Use when the user asks to build and release iOS, upload a new iOS TestFlight build, push a release-ios-v* tag, or says "一键打包发布 iOS" / "iOS 发版".
---
# Release iOS

Trigger an iOS Release archive, cloud signing (`ios-production` ASC API Key), and TestFlight upload via `ios-release.yml`.

## Steps

1. **Pre-flight**: Check branch status and `VERSION` (`git status -s && cat VERSION`). Default to signed TestFlight upload (`upload_testflight=true`); use `false` for unsigned dry-run.
2. **Trigger release**:
   ```bash
   # Workflow dispatch (default; auto-triggers or reuses batch-e2e.yml green gate)
   gh workflow run ios-release.yml --ref main -f upload_testflight=true
   ```
   Optional flags: `-f version_name=X.Y.Z`, `-f build_number=N`, `-f skip_e2e_gate=true` (hotfix only).
   Or push a platform tag:
   ```bash
   git tag -a release-ios-vX.Y.Z -m "iOS Release vX.Y.Z" && git push origin release-ios-vX.Y.Z
   ```
3. **Hand off**: Run `gh run list --workflow=ios-release.yml --limit 3`, return the run URL, and remind the user to approve the `ios-production` Environment gate once E2E passes.

## Notes

- Do not manually dispatch `batch-e2e.yml` beforehand; `ios-release.yml` reuses existing green runs or auto-dispatches `batch-e2e.yml` (`mode=release`).
- For Watch-focused releases with Watch manifest checks, use `release-ios-watch`. For App Review submission/rollout, use `ios-appstore-release`.
