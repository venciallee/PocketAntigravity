---
name: release-android
description: One-click Android Release build and publication for PocketIon (signed APK + SHA256SUMS to GitHub Releases and Google Play AAB with 16KB ELF check) with automatic Full E2E green gate. Use when the user asks to build and release Android, publish an Android APK/AAB, push a release-android-v* tag, or says "一键打包发布 Android" / "Android 发版".
---
# Release Android

Trigger an Android Release build (R8 APK + Google Play AAB + 16 KB ELF check) and publish to GitHub Releases via `android-release.yml`.

## Steps

1. **Pre-flight**: Check branch status and `VERSION` (`git status -s && cat VERSION`). Default to signed GitHub Release (`publish_github_release=true`); use `false` for unsigned dry-run.
2. **Trigger release**:
   ```bash
   # Workflow dispatch (default; auto-triggers or reuses batch-e2e.yml green gate)
   gh workflow run android-release.yml --ref main -f publish_github_release=true
   ```
   Optional flags: `-f version_name=X.Y.Z`, `-f version_code=N`, `-f release_tag=release-android-vX.Y.Z`, `-f skip_e2e_gate=true` (hotfix only).
   Or push a platform tag:
   ```bash
   git tag -a release-android-vX.Y.Z -m "Android Release vX.Y.Z" && git push origin release-android-vX.Y.Z
   ```
3. **Hand off**: Run `gh run list --workflow=android-release.yml --limit 3` and return the run URL.

## Notes

- Signed APK + `SHA256SUMS.txt` publish to GitHub Releases; signed `.aab` + R8 `mapping.txt` are uploaded as workflow artifacts for Google Play Console.
- Publishing requires `ANDROID_KEYSTORE_*` repository secrets; unsigned runs cannot publish.
