import type { TranslationSchema } from '../types';

export const zhCN: TranslationSchema = {
  meta: {
    siteTitle: 'PocketIon — Antigravity 原生移动客户端',
    siteDescription:
      '你的个人研发 Agent，原生搭配 Google Antigravity 使用。MIT 开源 iOS、Apple Watch 与 Android 客户端，支持灵动岛进度、代码 Diff 评审与面容/指纹一键审批。',
    changelogTitle: '更新日志 — PocketIon',
    changelogDescription:
      'PocketIon iOS、Apple Watch 与 Android 三端的版本发布记录、更新说明与实机截图。',
    privacyTitle: '隐私政策 — PocketIon',
    privacyDescription:
      'PocketIon 零开发者数据收集隐私政策：无后端服务器、无广告追踪，凭据仅存于系统 Keychain 与 Android Keystore。',
    supportTitle: '帮助与免责声明 — PocketIon',
    supportDescription:
      'PocketIon 扫码配对指南、Official Cloud Relay 常见问题解答与独立开源客户端免责声明。',
  },
  nav: {
    home: '首页',
    changelog: '更新日志',
    privacy: '隐私政策',
    support: '帮助支持',
    github: 'GitHub',
    languageLabel: '语言',
  },
  home: {
    eyebrow: 'Your personal dev agent · works with Antigravity',
    headline: 'Native mobile app for Antigravity.',
    subtitle:
      '扫码直连桌面端或云端 Antigravity。在 iPhone、Android 与 Apple Watch 上实时追踪灵动岛进度、评审代码 Diff 并一键安全审批命令。',
    downloadIos: '下载 iOS 版',
    downloadAndroid: '下载 Android 版',
    comingSoonBadge: 'Coming soon',
    platformsComingSoon: 'iOS、Apple Watch 与 Android 即将正式上线（Coming soon）',
    unofficialCaption:
      '非官方独立开源客户端 · MIT 协议 · 与 Google LLC 无隶属关系',
    sceneTabs: {
      overview: '主页与审批',
      details: 'Diff 与灵动岛',
    },
    deviceCaptions: {
      iosApproval: 'iOS · 对话流与审批门控',
      androidHome: 'Android · Material 3 主页',
      watchApproval: 'Apple Watch · 抬手审批',
      iosDiff: 'iOS · 变更文件与 Diff',
      iosIsland: 'iOS · 灵动岛实时活动',
      watchSessions: 'Apple Watch · 活跃会话',
    },
    stepsTitle: '3 步快速上手',
    steps: [
      {
        number: '1',
        title: '扫描桌面端二维码',
        description: '在电脑端 Antigravity 中打开远程控制，展示配对二维码。',
      },
      {
        number: '2',
        title: 'Official Cloud Relay',
        description: '跨 Wi-Fi 与 5G 直连你的会话，无需配置端口或运行额外脚本。',
      },
      {
        number: '3',
        title: '一键安全审批',
        description: '锁屏随时查看任务进度，通过面容、指纹或手表一键允许或拒绝命令。',
      },
    ],
    features: [
      {
        title: '100% 原生打造',
        description:
          'Swift 6 与 Jetpack Compose 原生界面，底层 KMP 共享协议层，拒绝套壳 WebView。',
      },
      {
        title: 'Make Things Simple & Safe',
        description:
          '永无广告、尽可能零统计分析，凭据仅存于系统 Keychain 与 Android Keystore。',
      },
      {
        title: 'MIT 协议完全开源',
        description:
          '全部代码公开透明可审计，欢迎随时查验隐私实现或自行编译安装。',
      },
    ],
    downloadModal: {
      iosTitle: 'iOS 与 Apple Watch 版 — Coming Soon',
      androidTitle: 'Android 版 — Coming Soon',
      iosDesc:
        'PocketIon iOS 与 Apple Watch 版尚未正式上线，正在筹备 App Store 与 TestFlight 发布。你也可以先关注 GitHub Releases 或从 MIT 开源仓库自行编译。',
      androidDesc:
        'PocketIon Android 版尚未正式上线，正在筹备 Google Play 发布。你也可以先关注 GitHub Releases 或从源码构建。',
      openReleases: '查看 GitHub Releases',
      buildFromSource: '浏览 GitHub 源码',
      close: '关闭',
    },
  },
  changelog: {
    pill: '版本发布记录',
    title: '更新日志',
    subtitle: 'iOS、Apple Watch 与 Android 三端的版本号、变更说明与新功能截图。',
    comingSoonBadge: 'Coming Soon',
    comingSoonTitle: '正式版本即将发布',
    comingSoonDesc:
      'iOS、Apple Watch 与 Android 客户端尚未正式上线。发版后，自动化发布流程会将版本号、变更记录及新功能截图直接从仓库 CHANGELOG.md 同步展示在这里。',
    viewGithubReleases: '前往 GitHub 关注发布',
  },
  privacy: {
    pill: 'Make Things Simple and Safe',
    title: '隐私政策',
    subtitle: 'PocketIon（com.thousandtimes.pocketion）· iOS / watchOS & Android',
    cards: [
      {
        title: '永无广告',
        description: '绝不接入广告 SDK，绝不出售或变现任何个人数据。',
      },
      {
        title: '本机硬件级加密',
        description: '会话凭据仅存于 Apple Keychain 与 Android Keystore。',
      },
      {
        title: '尽可能零统计分析',
        description: '当前版本零第三方追踪 SDK，始终坚持最小数据原则。',
      },
    ],
    sourceNote: '本页直接同步渲染自 PocketIon 仓库根目录 PRIVACY.md。',
  },
  support: {
    pill: '帮助与故障排查',
    title: '帮助支持与免责声明',
    subtitle: '面向 iOS 与 Android 用户的扫码配对指南、常见问题与官方反馈渠道。',
    quickCards: [
      {
        title: '扫码配对指南',
        subtitle: 'QR 与 Official Cloud Relay',
        description: '3 步通过 Official Cloud Relay 跨 Wi-Fi / 5G 连接你的桌面端。',
        cta: '查看指南',
        href: '#guide',
      },
      {
        title: 'GitHub Issues',
        subtitle: '问题反馈与功能建议',
        description: '前往开源仓库提交 Bug 报告、排查连接问题或参与讨论。',
        cta: '前往 GitHub Issues',
        href: 'issues',
        external: true,
      },
      {
        title: '隐私与清除数据',
        subtitle: '本地加密与一键清空',
        description: '阅读完整隐私政策，或查看如何一键清除本机全部凭据与缓存。',
        cta: '查看隐私政策',
        href: '/privacy',
      },
    ],
    faqHeading: '常见问题',
    faqs: [
      {
        question: '扫码后无法连接桌面端怎么办？',
        answer:
          '请确认电脑端 Antigravity 正在运行且已开启远程控制，同时手机 Wi-Fi 或 5G 网络正常，随后在设置中重新扫描新二维码即可。',
      },
      {
        question: 'Official Cloud Relay 是怎么工作的？',
        answer:
          'PocketIon 直接使用原生 Connect-RPC 协议连接 Antigravity Official Cloud Relay，跨 Wi-Fi 与 5G 均可使用，无需桌面脚本或端口转发。',
      },
      {
        question: 'Apple Watch 审批通知如何工作？',
        answer:
          '在 iPhone 的 Watch 应用中安装 PocketIon 手表端后，进行中的任务和待审批命令会自动同步至手表，抬手即可一键允许或拒绝。',
      },
      {
        question: '如何删除本机保存的所有凭据和缓存？',
        answer:
          '在应用内进入「设置 → 退出登录并断开主机」即可立即清空全部本机凭据与缓存；卸载应用即可彻底清除。',
      },
    ],
    fullGuideHeading: '完整支持文档',
    noticeBadge: 'MIT 开源协议 · App Store 5.2.2 合规声明',
    noticeTitle: '独立第三方客户端与商标声明',
  },
  footer: {
    tagline: '© 2026 PocketIon · MIT 开源 · Make Things Simple and Safe',
    disclaimer:
      'PocketIon 为独立、非官方的开源第三方伴侣客户端，与 Google LLC 无任何隶属、合作、赞助或官方背书关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。',
    changelog: '更新日志',
    privacy: '隐私政策',
    support: '帮助支持',
    terms: '免责声明',
    github: 'GitHub',
  },
};
