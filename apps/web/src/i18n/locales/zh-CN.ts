import type { TranslationSchema } from '../types';

export const zhCN: TranslationSchema = {
  meta: {
    siteTitle: 'PocketIon — Antigravity 原生移动客户端',
    siteDescription:
      '你的个人研发 Agent，支持连接 Google Antigravity。MIT 开源 iOS、Apple Watch 与 Android 原生客户端。',
    blogTitle: '博客 — PocketIon',
    blogDescription:
      '记录 PocketIon 的产品想法、技术取舍，以及把 AI 编程带到随身设备上的每一步。',
    changelogTitle: '更新日志 — PocketIon',
    changelogDescription:
      'PocketIon iOS、Apple Watch 与 Android 三端的版本发布记录、更新说明与实机截图。',
    privacyTitle: '隐私政策 — PocketIon',
    privacyDescription:
      'Make Things Simple and Safe：PocketIon 隐私政策，永无广告，凭据仅加密存于系统 Keychain 与 Android Keystore。',
    supportTitle: '帮助与免责声明 — PocketIon',
    supportDescription:
      'PocketIon 扫码连接指南、常见问题解答与独立开源客户端免责声明。',
  },
  nav: {
    home: '首页',
    blog: '博客',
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
      '离开工位，照样能鞭策 Agent。手机和手表随时看进度、扫一眼改动，点一下就够了，一步到位。',
    downloadIos: '下载 iOS 版',
    downloadAndroid: '下载 Android 版',
    comingSoonBadge: 'Coming soon',
    platformsComingSoon: 'iOS、Apple Watch 与 Android 即将正式上线（Coming soon）',
    unofficialCaption:
      '非官方独立开源客户端 · MIT 协议 · 与 Google LLC 无隶属关系',
    sceneTabs: {
      overview: '主页与审批',
      details: '代码改动与锁屏进度',
    },
    deviceCaptions: {
      iosApproval: 'iOS · 会话与审批',
      androidHome: 'Android · 首页',
      watchApproval: 'Apple Watch · 手表审批',
      iosDiff: 'iOS · 代码改动',
      iosIsland: 'iOS · 锁屏实时进度',
      watchSessions: 'Apple Watch · 会话列表',
    },
    stepsTitle: '3 步上手',
    steps: [
      {
        number: '1',
        title: '扫个码，马上认主',
        description: '打开电脑端 Antigravity 远程控制，手机对准二维码扫一下就配对完成。',
      },
      {
        number: '2',
        title: '出门喝杯咖啡也不掉线',
        description: 'Wi-Fi 切 5G 照常连着，不用折腾内网穿透，也不用电脑挂一堆脚本。',
      },
      {
        number: '3',
        title: '锁屏盯进度，一键放行',
        description: '再也不用回来发现 Agent 卡在弹窗干等半小时——手机和手表点一下 Allow 就继续跑。',
      },
    ],
    features: [
      {
        title: '纯原生，不糊弄',
        description:
          '实打实用 Swift 和 Kotlin 写的原生 App，绝不拿个网页壳子塞进手机敷衍你。',
      },
      {
        title: 'Make Things Simple & Safe',
        description:
          '一辈子不放广告，不搞乱七八糟的数据追踪，你的登录凭据老老实实加密留在自己设备里。',
      },
      {
        title: 'MIT 开源，不藏着掖着',
        description:
          '口说无凭，代码全在 GitHub 上。想审计隐私、魔改界面，还是自己编译装机，随便来。',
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
    subtitle: '面向 iOS 与 Android 用户的扫码连接指南、常见问题与官方反馈渠道。',
    quickCards: [
      {
        title: '扫码连接指南',
        subtitle: '3 步快速连接',
        description: '3 步跨 Wi-Fi / 5G 连接你的电脑端 Antigravity。',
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
        question: '扫码后无法连接电脑端怎么办？',
        answer:
          '请确认电脑端 Antigravity 正在运行且已开启远程控制，同时手机 Wi-Fi 或 5G 网络正常，随后在设置中重新扫描新二维码即可。',
      },
      {
        question: '远程连接是怎么工作的？',
        answer:
          'PocketIon 通过 Antigravity 官方云端中继服务直连你的会话，跨 Wi-Fi 与 5G 均可使用，无需在电脑上跑脚本或配置路由器。',
      },
      {
        question: 'Apple Watch 审批通知如何工作？',
        answer:
          '在 iPhone 的 Watch 应用中安装 PocketIon 手表端后，进行中的任务和待审批命令会自动同步到 Apple Watch，在手表上即可一键允许或拒绝。',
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
  blog: {
    pill: '产品与技术思考',
    title: 'PocketIon 博客',
    subtitle:
      '记录 PocketIon 的产品想法、技术取舍，以及把 AI 编程带到随身设备上的每一步。',
    readTime: '约 {min} 分钟阅读',
    readArticle: '阅读全文',
    backToBlog: '返回博客列表',
    moreComingDesc:
      '更多关于 PocketIon 产品设计、技术架构和 Personal Dev Agent 的文章正在路上，敬请期待。',
    moreComingTag: '+ More posts coming soon',
    notFoundTitle: '文章未找到',
    notFoundDesc: '你访问的博文不存在或已被移动。',
    closingTitle: 'PocketIon 完全开源（MIT）',
    closingDesc: '代码都在这里，欢迎逛逛、提 Issue，或者点个 Star 催更。',
    viewOnGithub: '前往 GitHub',
  },
  footer: {
    tagline: '© 2026 PocketIon · MIT 开源 · Make Things Simple and Safe',
    disclaimer:
      'PocketIon 为独立、非官方的开源第三方伴侣客户端，与 Google LLC 无任何隶属、合作、赞助或官方背书关系。“Google” 与 “Antigravity” 为 Google LLC 的商标。',
    blog: '博客',
    changelog: '更新日志',
    privacy: '隐私政策',
    support: '帮助支持',
    terms: '免责声明',
    github: 'GitHub',
  },
};
