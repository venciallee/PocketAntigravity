# Android Google Play Release & 14-Day Closed Testing Runbook

This guide covers end-to-end packaging, signing, and Google Play Console submission for **Pocket AGY** (`com.thousandtimes.pocketagy`).

---

## 1. Prerequisites (Pre-Verified in Repo)

| Requirement | Status in Repository |
| :--- | :--- |
| `compileSdk` / `targetSdk` >= 36 (Android 16) | `apps/android/app/build.gradle.kts` (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`) |
| 16 KB ELF Page Alignment (API 35+ 64-bit `.so`) | Verified automatically by `scripts/verify-android-16kb.py` in CI & Release workflows |
| Original Android Adaptive Icon + Monochrome Layer | `res/mipmap-anydpi-v26/`, `res/mipmap-anydpi-v33/`, `res/drawable/ic_launcher_*.xml`, `res/mipmap-*/ic_launcher*.png` |
| Google Play 512×512 Hi-Res Store Icon | `docs/store/google-play/ic_play_store_512.png` (opaque sRGB PNG) |
| R8 Minification & Resource Shrinking | `isMinifyEnabled = true`, `isShrinkResources = true`, `apps/android/app/proguard-rules.pro` |
| Offline Demo Mode (for Play Reviewers without PC) | Built-in **Try Offline Demo** entry on Welcome & Pairing screen with clean exit/pair flow |
| Privacy Policy (Bilingual EN/ZH) | Root `PRIVACY.md` (host via GitHub Pages or raw/blob URL) |

---

## 2. Generate Your Upload Keystore (One-Time Setup)

Keep your Upload Keystore safely backed up offline (never commit `.jks` or `keystore.properties` to Git):

```bash
keytool -genkeypair -v \
  -keystore apps/android/pocketagy-upload.jks \
  -alias pocketagy-upload \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

### Option A: Local Signed `.aab` Build

1. Copy the template:
   ```bash
   cp apps/android/keystore.properties.example apps/android/keystore.properties
   ```
2. Fill in `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
3. Build the signed Play Store `.aab` and verify 16 KB alignment:
   ```bash
   ./gradlew :apps:android:app:bundleRelease :apps:android:app:assembleRelease \
     -PPOCKETAGY_VERSION_CODE=1 \
     -PPOCKETAGY_VERSION_NAME=2.33.0 \
     --no-daemon
   python3 scripts/verify-android-16kb.py \
     apps/android/app/build/outputs/bundle/release/app-release.aab \
     apps/android/app/build/outputs/apk/release/app-release.apk
   ```
   Outputs:
   - Play Console bundle: `apps/android/app/build/outputs/bundle/release/app-release.aab`
   - Direct/GitHub APK: `apps/android/app/build/outputs/apk/release/app-release.apk`
   - R8 deobfuscation mapping (upload to Play Console for crash symbolication): `apps/android/app/build/outputs/mapping/release/mapping.txt`

### Option B: GitHub Actions Dual Release Workflow (`.github/workflows/android-release.yml`)

One release pipeline produces **both** your **GitHub Releases sideload APK** (Obtainium-compatible) and your **Google Play Console `.aab`** bundle + R8 `mapping.txt`:

1. Encode your `.jks` to Base64:
   ```bash
   base64 -i apps/android/pocketagy-upload.jks | pbcopy
   ```
2. Add four **Repository Secrets** in GitHub (`Settings → Secrets and variables → Actions`):
   - `ANDROID_KEYSTORE_BASE64` — Base64 string of `pocketagy-upload.jks`
   - `ANDROID_KEYSTORE_PASSWORD` — Keystore password
   - `ANDROID_KEY_ALIAS` — `pocketagy-upload`
   - `ANDROID_KEY_PASSWORD` — Key password
3. Trigger a release in either way:
   - **Tag Push (Recommended for GitHub Releases + Play):**
     ```bash
     git tag android-v2.33.0 && git push origin android-v2.33.0
     ```
     Automatically publishes `pocket-agy-android-v2.33.0-vc<N>-signed.apk` + `SHA256SUMS.txt` to **GitHub Releases**, and uploads the matching `.aab` + `mapping.txt` to the workflow artifacts for Play Console upload.
   - **Manual Run (`Actions → Android Release Packaging → Run workflow`):** Optionally toggle `publish_github_release = true` (or leave `false` for a Play-only / dry-run `.aab` build).

> **Seamless GitHub Releases ↔ Google Play Upgrade Tip (Play App Signing):**
> When enrolling in **Google Play App Signing** for the first time, if you want users who sideloaded from GitHub Releases to upgrade in-place from Google Play without uninstalling first, choose **"Export and upload a key from Java keystore"** (using Google's `pepk.jar`) to upload your existing keystore as the App Signing Key, or note in GitHub Releases that switching to Play Store requires a one-time reinstall. Also remember: once your Google Play Console personal account is verified, registering `com.thousandtimes.pocketagy` there covers Google's 2027 global Android Developer Verification requirement for sideloaded APKs too.

---

## 3. Publish Privacy Policy URL via GitHub Pages (Free HTTPS)

1. In GitHub repo **Settings → Pages**, set Source to **Deploy from a branch** → `main` / `/ (root)`.
2. Your HTTPS Privacy Policy URL becomes:
   - `https://venciallee.github.io/PocketAntigravity/PRIVACY` (or `https://github.com/venciallee/PocketAntigravity/blob/main/PRIVACY.md`).

---

## 4. Google Play Console Submission Checklist

### A. Store Listing (Trademark-Safe Naming)
- **App Name (≤30 chars):** `Pocket AGY` (or `Pocket AGY: Companion`)
- **Short Description (≤80 chars):** `Independent companion to monitor and approve Antigravity AI agents on mobile.`
- **Full Description Opening Disclaimer:** Clearly state that Pocket AGY is an independent, unofficial open-source companion app not affiliated with or endorsed by Google LLC.
- **Hi-Res Icon:** Upload `docs/store/google-play/ic_play_store_512.png`.
- **Feature Graphic:** Create a `1024×500 PNG` dark obsidian banner (`#090A0D` + `#8EB4FF` accent).
- **Phone Screenshots:** Capture 4–8 portrait screenshots from a physical Android device or from `apps/android/app/build/outputs/android_ue/` (UE01 Home, UE07 Chat, UE10 Structured Question, UE11 Plan Review, UE12 Diff Review, UE15 Settings).

### B. App Content Forms (Exact Answers)

1. **Privacy Policy:** Paste your `PRIVACY.md` HTTPS URL.
2. **App Access (Critical — Reviewers Have No Paired PC!):**
   - Select **"All or some functionality is restricted"** → Add instruction:
     > **Name:** Offline Interactive Demo Mode  
     > **Instructions:** Launch the app, tap **"Get Started"**, and choose **"Try Offline Demo"** in the Connect sheet. No desktop host, account, or credentials are required. You can browse sample projects and conversations, open the sidebar drawer, inspect live chat steps, submit structured question replies, review implementation plans and line-level code diffs, toggle Automations, and adjust theme/language settings. Tap **"Exit Demo"** in the top banner or Settings at any time to return to host pairing.
3. **Ads:** `No, my app does not contain ads`.
4. **Data Safety:**
   - Does your app collect or share any of the required user data types? → **No** (no developer-operated backend; all connections go strictly to the user's own paired endpoint; credentials stay on-device in encrypted Keystore/Tink).
5. **Foreground Service Permissions (`FOREGROUND_SERVICE_DATA_SYNC`):**
   - **Declared Service:** `AgentProgressForegroundService`
   - **Core Justification:** Keeps the user-initiated real-time agent stream synchronized and surfaces Android 16 Live Update / ongoing progress notifications with interactive Approve / Deny gates while the app is backgrounded. Deferring with `WorkManager` causes users to miss time-sensitive terminal execution approval prompts.
   - **Demo Video (Unlisted YouTube, ~30s):** Record screen showing: (1) Launch Pocket AGY → enter Demo Mode or paired session, (2) send a prompt / start agent run, (3) press Home to background the app, (4) pull down notification shade showing the active progress notification & quick actions, (5) tap notification to return to the active chat.

### C. Personal Account 14-Day Closed Testing Gate
1. Create a **Closed testing** track (e.g. `Closed Beta`), upload the signed `.aab` + `mapping.txt`, and select **Google Play App Signing**.
2. Invite **15–20 testers** via Email list or Google Group (Google requires **≥12 opted-in testers continuously for 14 consecutive days** — having a buffer prevents accidental drop-offs).
3. During the 14 days, publish at least 1–2 small feedback-driven updates and document fixes for the Production Access questionnaire.
4. After Day 14 clears, click **Apply for production** and submit your testing summary.
