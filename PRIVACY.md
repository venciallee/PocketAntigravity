# Privacy Policy — Pocket AGY (PocketAntigravity)

**Effective Date:** December 4, 2026  
**Applies to:** Pocket AGY for Android (`com.thousandtimes.pocketagy`) and Pocket AGY for iOS / watchOS (`com.thousandtimes.pocketagy`)  
**Project Repository:** https://github.com/venciallee/PocketAntigravity

---

## 1. Summary (Zero Developer Data Collection)

**Pocket AGY** is an independent, open-source third-party companion client for user-managed Antigravity Desktop and Cloud sessions.

- **No developer-operated servers:** The Pocket AGY maintainers do **not** operate any backend servers, proxy servers, telemetry pipelines, analytics services, crash-reporting SDKs, or advertising networks.
- **No personal data sold or shared:** We never collect, sell, rent, or transfer your personal data, prompts, code diffs, or credentials to third parties.
- **Direct user-controlled connections only:** All network requests go **directly** from your device to the endpoint you explicitly pair (your own Desktop host over LAN/Tailscale/Companion Bridge, or your authenticated Antigravity Cloud Relay session).

---

## 2. Data Stored Locally on Your Device

To maintain your session and preferences, Pocket AGY stores the following information **strictly on your device**:

| Data Type | Storage Mechanism | Purpose |
| :--- | :--- | :--- |
| Host pairing endpoints, CSRF tokens, TLS certificate fingerprints, and session cookies | **Android:** Android Keystore + Google Tink AEAD encryption (`android:allowBackup="false"`)<br>**iOS:** Apple Keychain (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`) | Authenticate directly to your paired Antigravity host or Cloud Relay without re-pairing on every launch. |
| Cached conversation summaries, workspace metadata, and UI preferences (theme, language, display options) | Local app sandbox preferences & projection cache | Fast cold-start rendering, offline read access, and remembering your display settings. |
| Pending offline outbox messages | Local app sandbox storage | Retry unsent user prompts when your network reconnects. |

None of this locally stored data is ever transmitted to the Pocket AGY maintainers.

---

## 3. Permissions We Request & Why

Every sensitive device permission is requested **just in time** and is optional (declining still allows manual pairing, typing, or Offline Demo Mode):

- **Camera (`CAMERA` / `NSCameraUsageDescription`)**: Used solely to scan Remote Control pairing QR codes on-device (using on-device barcode decoding). Camera frames are processed locally and are never saved, uploaded, or shared.
- **Microphone & Speech Recognition (`RECORD_AUDIO` / `NSMicrophoneUsageDescription` / `NSSpeechRecognitionUsageDescription`)**: Used solely when you actively tap the voice dictation control to transcribe spoken prompts into the composer. Pocket AGY never records audio in the background.
- **Biometrics (`USE_BIOMETRIC` / `NSFaceIDUsageDescription`)**: Used solely to confirm sensitive agent approval gates (such as terminal command execution or file permissions) using your device's native BiometricPrompt / Face ID hardware. Biometric templates never leave the system hardware enclave and are never accessible to Pocket AGY.
- **Notifications & Foreground Service (`POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`, `FOREGROUND_SERVICE_DATA_SYNC`)**: Used solely while a user-initiated agent run is active to display live progress updates and interactive approval prompts on the lock screen or notification shade (Android 16 Live Updates / iOS Live Activities).
- **Local Network (`NSLocalNetworkUsageDescription`)**: Used on iOS when connecting directly to your self-hosted Antigravity Desktop or Companion Bridge on your LAN or Tailscale network.

---

## 4. Third-Party Services You Choose to Connect

When you explicitly pair with **Google Cloud Relay (`antigravity.google.com`)** or sign in through the embedded sign-in flow, your device communicates directly with Google's infrastructure under [Google's Privacy Policy](https://policies.google.com/privacy). Pocket AGY strips non-authentication analytics/advertising cookies and retains only the minimal session authentication headers locally inside your device's encrypted Keystore/Keychain. When you choose to authorize offline Cloud Automations ("Connect an account"), Pocket AGY strictly validates and opens Google's official consent URL (`https://accounts.google.com/...`) directly in your device's system browser; the OAuth callback is handled exclusively by Google's backend and Pocket AGY never intercepts, receives, or stores that OAuth token.

When you use **Offline Demo Mode**, Pocket AGY loads deterministic local sample fixtures with **zero network activity**.

---

## 5. Data Retention & Deletion

You remain in complete control of all local data at all times:

1. **In-App Sign Out & Wipe:** Open **Settings → More → Sign out & disconnect host** (matching **Sign Out & Disconnect Host** on iOS) to immediately delete all saved host credentials, session cookies, CSRF tokens, TLS pins, and cached projections from your device.
2. **Full Removal:** Uninstalling Pocket AGY removes all remaining local app sandbox files and preferences. Because Pocket AGY operates no developer servers, no remote data remains to be deleted.

---

## 6. Children's Privacy

Pocket AGY is a software developer utility not directed to children under the age of 13 (or the applicable minimum digital consent age in your jurisdiction). We do not knowingly collect personal information from children.

---

## 7. Independent Client & Trademark Notice

Pocket AGY is an independent, unofficial open-source companion application and is **not affiliated with, endorsed by, or sponsored by Google LLC**. "Google" and "Antigravity" are trademarks of Google LLC, referenced strictly to describe protocol interoperability.

---

## 8. Contact & Policy Updates

If you have privacy questions, data-handling inquiries, or security reports, please reach out via:

- **GitHub Issues / Security Advisories:** https://github.com/venciallee/PocketAntigravity/issues

Material updates to this Privacy Policy will be committed directly to this document with an updated effective date.

---

# 隐私政策 — Pocket AGY（中文版）

**生效日期：** 2026 年 12 月 4 日  
**适用范围：** Pocket AGY Android 客户端（`com.thousandtimes.pocketagy`）及 iOS / watchOS 客户端

### 1. 核心承诺（开发者零收集）
- **无开发者后端服务器**：Pocket AGY 为独立开源第三方伴侣客户端，项目维护者不运营任何后端服务器，不接入任何第三方统计分析、广告或崩溃追踪 SDK。
- **不收集、不出售、不共享个人数据**：你的提示词、代码差异、会话记录和认证凭据均只在你的设备与你自己选择配对的主机（局域网 / Tailscale / Companion Bridge 或 Google Cloud Relay）之间直接传输。

### 2. 本地存储与加密
- 主机端点、CSRF 令牌、TLS 证书指纹及中继会话凭据均仅保存在本机硬件级加密存储中（Android 使用 Android Keystore + Tink AEAD 加密且关闭自动云备份 `allowBackup="false"`；iOS 使用系统 Keychain）。
- 授权云端离线自动化任务时，应用仅对官方授权地址（`https://accounts.google.com/...`）执行严格白名单校验并在系统浏览器中打开，OAuth 回调由 Google 服务端直接完成，本应用不拦截、接收或保存该 OAuth 令牌。
- 会话列表缓存、界面主题与语言偏好仅存于应用本地沙盒，不会上传至任何第三方服务器。

### 3. 权限用途说明
- **相机**：仅在用户主动扫码配对时于本机识别远程控制二维码，不保存或上传任何图像。
- **麦克风与语音识别**：仅在用户主动点击语音输入时用于将口述内容转写为提示词，绝不后台录音。
- **生物识别（指纹 / 面容）**：仅用于在本地确认高风险代理操作（如终端命令执行、文件权限审批），应用无法读取生物特征数据。
- **通知与前台服务（`FOREGROUND_SERVICE_DATA_SYNC` / 实时进度通知）**：仅在用户主动触发代理任务运行时，用于实时展示运行进度与审批门控提醒。

### 4. 离线演示模式
- 在未配对任何电脑的情况下选择 **「离线体验演示模式（Try Offline Demo）」** 时，应用完全加载本地内置示例数据，不产生任何网络请求。

### 5. 数据删除
- 你随时可在应用内 **设置 → 更多 → 退出登录并断开主机** 一键清空本机全部凭据、Cookie 与缓存；卸载应用即可彻底清除全部本地数据。

### 6. 独立第三方声明与联系方式
- Pocket AGY 为独立开源第三方伴侣应用，与 Google LLC 无隶属、合作或官方背书关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。
- 隐私与安全问题请通过 GitHub Issues 联系：https://github.com/venciallee/PocketAntigravity/issues
