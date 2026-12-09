---
name: release-all
description: One-click build and release for both iOS and Android in PocketIon using unified versioning, automated CHANGELOG generation, and shared Full E2E green gate. Use when the user asks to release both iOS and Android, cut a unified dual-platform release, publish a new vX.Y.Z version, or says "一键打包发布 iOS + Android" / "双端发版".
---
# Release All (iOS + Android)

Trigger a unified dual-platform release (iOS TestFlight + Android GitHub Releases APK & Play AAB) sharing one Full E2E green gate.

## Steps

1. **Pre-flight**: Verify clean `main` and check `VERSION`:
   ```bash
   git status -s && cat VERSION && python3 scripts/release_version.py --check
   ```
2. **Trigger release** (default `bump=patch`, or `-f bump=custom -f custom_version=X.Y.Z`):
   ```bash
   gh workflow run release.yml --ref main -f bump=patch -f create_tag_and_release=true
   ```
   Or if `VERSION` is already updated, push a `v*` tag directly:
   ```bash
   git tag -a vX.Y.Z -m "Release vX.Y.Z" && git push origin vX.Y.Z
   ```
3. **Hand off**: Run `gh run list --limit 6` and share run URLs. Remind the user to approve the `ios-production` Environment gate once the shared `batch-e2e.yml` run passes.

## Notes

- Pushing `v*` starts `batch-e2e.yml`, `release.yml`, `ios-release.yml`, and `android-release.yml` together; both platforms reuse that single E2E green run.
- Only pass `-f skip_e2e_gate=true` when the user explicitly asks for an emergency hotfix bypass.
