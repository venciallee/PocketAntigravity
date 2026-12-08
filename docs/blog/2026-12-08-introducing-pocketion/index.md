---
slug: introducing-pocketion
date: 2026-12-08
readMinutes: 5
tags: Launch Story, Open Source · MIT
author: PocketIon
title: "Introducing PocketIon: Simple, Safe Antigravity in Your Pocket"
titleZh: "你好，PocketIon：把 Antigravity 装进口袋"
subtitle: "A native mobile app built specifically for Antigravity—and one small step toward my Personal Dev Agent with Antigravity."
subtitleZh: "专为 Antigravity 做的原生移动端 App，也是我心目中 Personal Dev Agent with Antigravity 的☝️小目标。"
---

<!-- lang:en -->
## It Started When I Stepped Away From My Desk

The first time I tried **Gemini Carbon**, its logic was so sharp I was instantly hooked. Worse—or better—Antigravity's token quota lasts so long that even when I'm out and about, I can't stop myself from wanting to cook up more AI slo... I mean, AI products.

The catch hit the moment I walked away from my desk: **Antigravity still had no mobile app**. Sitting on a train or grabbing coffee, I couldn't check if a long task had finished, skim a quick diff, or tap "Approve" when it paused on a terminal prompt—not without wrestling a cramped desktop web page on a tiny screen.

From day one, I wanted a mobile app so I could push Antigravity to keep working from anywhere. After 2–3 weeks of iterating and bug-hunting, **PocketIon** is finally here—and I've actually been using the iOS app for my own development over the past two weeks. BTW, nearly 99% of the code, UI, and workflows were built by **Gemini Neon** and **Carbon**.

Today, I'm officially introducing **PocketIon**—a fully open-source (MIT), third-party native mobile app for Antigravity (not affiliated with Google, just a pure passion project). Away from your computer, you can still track live progress, review diffs, and approve commands from your phone or watch. iOS is getting ready for App Review, and Android & Apple Watch still need a bit more testing, though they shouldn't be far behind.

## Make Things Simple & Safe

On iOS and Android, what really matters comes down to three things: **simple, easy to use, and safe to trust**. That's why my #1 rule for PocketIon is **Make Things Simple & Safe**.

Keeping things simple actually took a lot of steering. Anyone who builds UI with AI knows how much it loves to over-write and cram in extra controls—you only really know what works once you use it yourself on the go, so anything unnecessary got cut. Pairing follows the same rule: thanks to Antigravity's built-in Remote Control backend, one QR scan and you're in.

Trust is just as practical. You shouldn't have to take my word for where your code or credentials go. PocketIon is MIT open source, currently runs zero backend servers, and has no analytics tracking (and we intend to keep it that way—zero or as little telemetry as possible). Your credentials stay strictly in your device's Keychain or Keystore.

I want PocketIon to earn both my own trust and yours, so wherever possible I solve data and security right on the device (from PocketIon's side of things, haha). That same instinct is also why I've been digging into on-device agent architectures lately—to see how smooth and smart we can make the Personal Dev Agent experience.

## The Features I Actually Use Every Day

Over the past two weeks of building on the move, four things turned into daily habits:

**Live Activities & Dynamic Island** — No need to keep the app open. Glance at your Lock Screen or Dynamic Island to see where the agent is at, and get nudged the moment it needs a tap.

**Readable Mobile Diffs** — Changed files and code diffs laid out for a phone screen, so you can actually tell what changed with one thumb on the subway.

**Phone & Watch Approvals** — When an agent wants to run a terminal command, tap Allow or Deny right from your phone or Apple Watch so it never stalls waiting on you.

**Voice Dispatch & Offline Queue** — Dictate an idea while walking. Even if you step into an elevator and lose signal, your message queues locally and delivers automatically once you're back online.

::media-placeholder[PocketIon Product Demo Video (Coming Soon) | Still putting the final polish on our Obsidian Dark & Ion Porcelain brand palette—a full hands-on demo video and fresh screenshots will land right here once locked in. | 01 · Live Activity & Home | 02 · Code Diff Review | 03 · Watch Approval]

## Architecture: Client-Only & Native

Under the hood, the goal was restraint: **reuse Antigravity's Remote Control backend, stay 100% client-only, and keep the architecture as minimal as possible**.

PocketIon runs no proxy servers of its own. Your phone and watch connect straight to your computer or cloud workspace through Antigravity's official **Remote Control (Cloud Relay)**, so your code and credentials never pass through a third-party backend. Speaking the compact binary wire protocol directly—instead of loading a desktop web bundle—also cuts payload size by roughly 65%.

![FIG 01 · CONNECTION FLOW — Direct through Antigravity's official Remote Control relay: zero third-party servers, zero web-wrapper bloat.](./assets/fig01-connection-flow.svg)

On the client side, nothing beats truly native feel—instant launch, fluid scrolling, Live Activities, and wrist interactions. To maximize code reuse and keep behavior consistent across platforms without giving up that polish, PocketIon pairs **KMP + Swift + Jetpack Compose**: iOS and Android each use 100% native UI on top, while sharing one **KMP Core** underneath for networking, protocol sync, and offline queues (with Apple Watch staying lightweight in pure Swift).

![FIG 02 · CLIENT ARCHITECTURE — iOS and Android share one KMP core while Apple Watch stays ultra-light in pure Swift.](./assets/fig02-client-architecture.svg)

## What's Next?

Remote control is just the starting line. Looking ahead, I'm focused on three things:

First, **more devices**—finishing up testing on **Android** and **Apple Watch**, and building adaptive split-view layouts for **iPhone Duo**. Second, **speed and rock-solid connections**—faster cold starts, smoother long timelines, and invisible reconnects when jumping between Wi-Fi and 5G.

Third—and the part I'm most excited about—is evolving from a remote control into a true **Personal Dev Agent with Antigravity**. With a **device-cloud dual-agent architecture**, a lightweight on-device agent lives right on your phone: it keeps track of your context, turns noisy multi-file diffs into plain summaries, shapes quick voice ideas into clear tasks, and coordinates directly with **Antigravity** on your PC and in the cloud. Alongside it comes a major UX overhaul built around making your Personal Dev Agent genuinely useful.

![FIG 03 · VISION · DUAL-AGENT ARCHITECTURE — Your on-device agent keeps things clear and personal; Antigravity on Desktop and Cloud handles the heavy engineering.](./assets/fig03-dual-agent-vision.svg)

## See You Soon

I'm putting the finishing touches on PocketIon—my Apple Developer account was just approved after a bit of back-and-forth, and I'll be submitting it for App Review very soon. Once it's approved, it'll be in your hands.

If you'd love to drive **Gemini Carbon** and **Neon** right from your phone, follow along with PocketIon and drop a Star on GitHub. See you soon~

`Powered by Gemini Neon`

<!-- lang:zh-CN -->
## 一切都从“离开电脑就手痒”开始

第一次用 **Gemini Carbon** 写代码的时候，它那个清晰的逻辑直接把我用上头了。更要命的是，Antigravity 的 token 额度又特别耐用，搞得我连出门在外都忍不住手痒，总想着顺手再搓点 AI Slo... 咳，AI 产品。

结果一离开电脑就傻眼了：**Antigravity 一直没有移动端 App**。人在外面喝着咖啡或者坐地铁，心里惦记着电脑上那个任务跑完没有、代码改得靠不靠谱，或者它是不是又卡在某个确认弹窗那儿干等——拿手机浏览器硬抠桌面网页？试过一次就彻底劝退了。

既然从 Day One 就想要一个在哪都能 Push Antigravity 干活的移动端，干脆自己动手做一个。折腾了 2～3 周，拉着 **Gemini Carbon** 和 **Neon** 一路迭代修 Bug，居然真把 **PocketIon** 搓出来了。最近两周我自己也经常直接用 PocketIon iOS 版在开发。BTW，差不多 99% 的代码、UI 和工作流，都是 Neon 和 Carbon 搞出来的。

今天正式介绍 **PocketIon**——一个完全开源（MIT）的 Antigravity 第三方原生移动客户端（和 Google 没啥关系，纯为爱发电）。离开电脑的时候，你照样可以在手机和手表上看实时进度、审阅 Diff、顺手审批命令。iOS 准备提审了，Android 和 Apple Watch 还需要再测一测，不过估计也快了。

## Make Things Simple & Safe

在 iOS 和 Android 上用这种工具，无非就图三件事：**简单、易用、有安全感**。这也是我做 PocketIon 一直死守的第一原则——**Make Things Simple & Safe**。

先说“简单”。为了把交互压到足够简洁，这块花了我不少精力给 AI 纠偏——用过 AI 写界面的都懂，它确实太能写了，一不留神就给你塞满各种花里胡哨的按钮。但好不好使，自己出门真用几天就知道了，用不上的统统砍掉。配对也一样，多亏了 Antigravity 本来就支持的 Remote Control 后端能力，一键扫码就能直接用，省了一大堆折腾。

再说“安全感”。说白了，大家敢不敢把自己的代码和账号交到一个第三方 App 手里，靠的不是嘴上保证，而是代码透明、数据不乱跑。PocketIon 代码 MIT 完全开源，目前没有任何后端服务，也不做统计埋点（后面也会尽可能不上、少上报），登录凭据老老实实只存在本机的 Keychain / Keystore 里。

我希望 PocketIon 先赢得我自己、再赢得各位的信任，所以在尽可能的情况下，我都会选择用端侧的技术架构来解决数据安全等问题（当然，这是从 PocketIon 的视角哈哈）。也正因为这个想法，最近我一直在琢磨端侧的 Agent 架构，看看能不能把 Personal Dev Agent 的体验做得足够流畅、智能。

## 平时我最常用的几个功能

这两周出门在外全靠它续命，挑几个我每天用得最多的聊一下：

**锁屏和灵动岛盯进度**——不用一直开着 App 干等，手机揣兜里，抬眼看下灵动岛就知道跑到哪一步了；卡在确认步骤时会第一时间弹出来叫你。

**小屏也能看清的 Diff**——按手机屏幕重新排过版的变更列表和代码对比，改了哪些文件、加了什么删了什么，坐地铁单手滑两下就能看明白。

**手机和手表一键审批**——Agent 要跑终端命令或敏感操作时，手机上点一下，或者抬手在 Apple Watch 上轻点一下就能放行或拒绝，接着让它干活。

**语音派活，断网也不丢**——路上突然冒出个想法，直接开口说就行；就算刚好进电梯断了网，消息也会先存在本地，有信号自动补发。

::media-placeholder[PocketIon 实机演示视频（即将补上） | 最近还在微调品牌色（曜石黑 & 冷瓷冰川白），定稿后第一时间录个完整实机视频和高清截图放这里。 | 01 · Live Activity & Home | 02 · Code Diff Review | 03 · Watch Approval]

## 背后的架构：够轻，也够原生

架构上我的思路很克制：**复用 Antigravity 的 Remote Control 能力，保持纯客户端，能力和架构尽量最小化**。

先看连接方式。PocketIon 自己不搭任何中转服务器，手机和手表直接通过 Antigravity 官方的 **Remote Control（Cloud Relay）**连回你的电脑或云端，代码和账号全程不经过第三方。而且客户端直接走轻量二进制协议，不用套桌面网页壳，传输体积小了约 65%，出门用 5G 也省心。

![FIG 01 · CONNECTION FLOW — 走官方 Remote Control 通道直连，不经手任何第三方服务器，也省掉了网页壳的体积。](./assets/fig01-connection-flow.svg)

再说客户端本身。移动端想要用着顺手，启动速度、滚动手感、灵动岛和手表交互**还得是原生的香啊**。同时为了代码尽量复用、保证两端体验和逻辑一致，我选了 **KMP + Swift + Jetpack Compose** 的组合：iOS 和 Android 各自用原生写界面，网络、协议解析、离线队列这些底层核心全抽到一份 **KMP 内核**里共用；Apple Watch 则保持轻量的纯 Swift，不背多余的运行时包袱。

![FIG 02 · CLIENT ARCHITECTURE — iOS 和 Android 共用一套 KMP 内核，Apple Watch 保持纯 Swift 轻量实现。](./assets/fig02-client-architecture.svg)

## 接下来？

能随时 Push Antigravity 干活只是开始。后面我主要想把三件事做扎实：

第一是**把更多设备铺开**——先把 **Android** 和 **Apple Watch** 测稳上线，后面也会适配 **iPhone Duo** 的双屏体验。第二是**继续抠性能和连接稳定性**，把冷启动、长对话滚动，还有进出地铁、Wi-Fi 和 5G 切换时的无感重连再打磨一遍。

第三件事是我最近最兴奋的方向：**Personal Dev Agent with Antigravity**。现在的 PocketIon 还更像一个遥控器，你发消息、电脑干活；下一步我想引入**“端云”双 Agent 架构**——手机端常驻一个轻量的端侧 Agent，平时帮你盯着进度、把一堆文件改动总结成几句大白话，或者把你随口说的想法理清楚，再交给云端和 PC 端的 **Antigravity** 去干重活。配合这套架构，后面整个 UE 也会大改一版，重点优化 Personal Dev Agent 的产品能力和体验。

![FIG 03 · VISION · DUAL-AGENT ARCHITECTURE — 端侧 Agent 负责理解你的想法、总结改动和把关，云端和 PC 端的 Antigravity 负责写代码、跑构建和测试。](./assets/fig03-dual-agent-vision.svg)

## 很快见面

我正在抓紧打磨 PocketIon，最近把 Apple Developer 账号申请下来了，折腾了一会儿，尽快提审，审核通过后很快会和大家见面。

最后如果你也喜欢用移动端驱动 **Gemini Carbon** 和 **Neon** 写代码，欢迎关注 PocketIon，也欢迎大家先去 GitHub 一键点个 Star。See you soon~

`Powered by Gemini Neon`
