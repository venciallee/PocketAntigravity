import type { LocaleCode } from '../i18n/types';

export const SUPPORT_GUIDE_MD: Record<LocaleCode, string> = {
  en: `## Quick Pairing Guide (3 Steps)

1. **Open Desktop Remote Control:** In Antigravity on your Mac or PC, open **Remote Control** to show your QR code.
2. **Scan with PocketIon:** Open PocketIon on your phone, tap **Pair via QR Code**, and sign in once with Google to connect over Wi-Fi or 5G.
3. **Check Progress & One-Tap Approval:** See live progress on your lock screen, review code changes, and approve commands with one tap on your phone or Apple Watch.

## Offline Demo Mode

Want to explore the interface before pairing? On the welcome screen, tap **Try Offline Demo** to experience the full native UI using local sample data with zero network activity.`,

  'zh-CN': `## 3 步快速上手

1. **打开电脑端二维码**：在电脑上的 Antigravity 中打开 **Remote Control（远程控制）** 显示配对二维码。
2. **手机扫码连接**：打开 iOS 或 Android 端 PocketIon，点击 **扫描二维码配对（Pair via QR Code）** 并完成一次 Google 登录，即可跨 Wi-Fi / 5G 连接。
3. **看进度与一键安全审批**：在锁屏查看任务进展，在手机或 Apple Watch 上一键允许或拒绝关键命令。

## 离线演示模式

在未配对电脑的情况下，点击欢迎页的 **Try Offline Demo（离线体验演示模式）**，即可使用本地示例数据完整体验原生界面，全程不产生任何网络请求。`,
};
