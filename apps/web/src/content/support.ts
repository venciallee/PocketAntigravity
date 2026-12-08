import type { LocaleCode } from '../i18n/types';

export const SUPPORT_GUIDE_MD: Record<LocaleCode, string> = {
  en: `## Quick Pairing Guide (3 Steps)

1. **Open Desktop Remote Control:** In Antigravity on your Mac or PC, open **Remote Control** to display your pairing QR code.
2. **Scan with PocketIon:** Open PocketIon on your iPhone or Android phone, tap **Pair via QR Code**, and sign in once with your Google account to connect over **Official Cloud Relay** (works across Wi-Fi and 5G).
3. **Monitor & One-Tap Approval:** Track live progress on Dynamic Island or Android Live Updates, review code diffs, and approve commands with a single tap on your phone or Apple Watch.

## Offline Demo Mode

Want to explore the interface before pairing? On the welcome screen, tap **Try Offline Demo** to experience the full native UI using local sample data with zero network activity.`,

  'zh-CN': `## 3 步快速上手

1. **打开桌面端二维码**：在电脑上的 Antigravity 中打开 **Remote Control（远程控制）** 显示配对二维码。
2. **手机扫码连接**：打开 iOS 或 Android 端 PocketIon，点击 **扫描二维码配对（Pair via QR Code）** 并完成一次 Google 登录，即可通过 **Official Cloud Relay** 跨 Wi-Fi / 5G 连接。
3. **随时监控与一键安全审批**：通过灵动岛或 Android 实时进度通知查看任务进展，在手机或 Apple Watch 上一键审批关键命令。

## 离线演示模式

在未配对电脑的情况下，点击欢迎页的 **Try Offline Demo（离线体验演示模式）**，即可使用本地示例数据完整体验原生界面，全程不产生任何网络请求。`,
};
