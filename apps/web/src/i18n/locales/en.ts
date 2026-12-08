import type { TranslationSchema } from '../types';

export const en: TranslationSchema = {
  meta: {
    siteTitle: 'PocketIon — Native mobile app for Antigravity',
    siteDescription:
      'Your personal dev agent · works with Antigravity. Unofficial open-source native iOS, Apple Watch & Android app for Google Antigravity Remote Control.',
    blogTitle: 'Blog — PocketIon',
    blogDescription:
      'Product stories, architecture notes, and technical deep-dives behind PocketIon for Antigravity.',
    changelogTitle: 'Changelog — PocketIon',
    changelogDescription:
      'Version history, release notes, and feature screenshots for PocketIon across iOS, Apple Watch, and Android.',
    privacyTitle: 'Privacy Policy — PocketIon',
    privacyDescription:
      'Make Things Simple and Safe: PocketIon privacy policy for iOS, watchOS, and Android. No ads ever and local Keychain & Keystore encryption.',
    supportTitle: 'Support & Notice — PocketIon',
    supportDescription:
      '3-step QR pairing guide, FAQs, troubleshooting, and MIT open-source trademark notice for PocketIon.',
  },
  nav: {
    home: 'Home',
    blog: 'Blog',
    changelog: 'Changelog',
    privacy: 'Privacy',
    support: 'Support',
    github: 'GitHub',
    languageLabel: 'Language',
  },
  home: {
    eyebrow: 'Your personal dev agent · works with Antigravity',
    headline: 'Native mobile app for Antigravity.',
    subtitle:
      'Grab coffee without babysitting your terminal. Keep your agents moving, glance at the changes, and tap Allow from your phone or watch.',
    downloadIos: 'Download for iOS',
    downloadAndroid: 'Download for Android',
    comingSoonBadge: 'Coming soon',
    platformsComingSoon: 'iOS, Apple Watch & Android — Coming soon',
    unofficialCaption:
      'Unofficial open-source app · MIT Licensed · Not affiliated with Google LLC',
    sceneTabs: {
      overview: 'Home & Approval',
      details: 'Changes & Live Status',
    },
    deviceCaptions: {
      iosApproval: 'iOS · Chat & Approval',
      androidHome: 'Android · Home',
      watchApproval: 'Apple Watch · Approval',
      iosDiff: 'iOS · Code Changes',
      iosIsland: 'iOS · Lock Screen Progress',
      watchSessions: 'Apple Watch · Sessions',
    },
    stepsTitle: 'How it works',
    steps: [
      {
        number: '1',
        title: "Scan once, you're in",
        description:
          'Open Remote Control on your computer and point your phone at the QR code. Done.',
      },
      {
        number: '2',
        title: 'Leave Wi-Fi behind',
        description:
          'Switch to 5G and keep going — no port forwarding, no extra scripts, no weekend networking project.',
      },
      {
        number: '3',
        title: 'No more stalled runs',
        description:
          'Stop coming back to an agent stuck waiting for a y/n prompt. Check your lock screen and tap Allow.',
      },
    ],
    features: [
      {
        title: '100% Native',
        description:
          'Actual Swift and Kotlin apps for iOS, Android, and Apple Watch — never a web page stuffed into a mobile shell.',
      },
      {
        title: 'Make Things Simple & Safe',
        description:
          'Zero ads, zero creepy trackers, and your login stays encrypted on your own device.',
      },
      {
        title: 'MIT Open Source',
        description:
          "Don't take our word for it. Read every line on GitHub, tweak it, or build it yourself.",
      },
    ],
    downloadModal: {
      iosTitle: 'iOS & Apple Watch — Coming Soon',
      androidTitle: 'Android — Coming Soon',
      iosDesc:
        'PocketIon for iOS & Apple Watch is preparing for App Store & TestFlight launch. In the meantime, you can follow releases or compile directly from our MIT open-source repository.',
      androidDesc:
        'PocketIon for Android is preparing for Google Play launch. In the meantime, you can follow GitHub Releases or build directly from source.',
      openReleases: 'View GitHub Releases',
      buildFromSource: 'Browse Source on GitHub',
      close: 'Close',
    },
  },
  changelog: {
    pill: 'Release History',
    title: 'Changelog',
    subtitle:
      'Version history, release notes, and feature screenshots across iOS, Apple Watch, and Android.',
    comingSoonBadge: 'Coming Soon',
    comingSoonTitle: 'Public releases are on the way',
    comingSoonDesc:
      'iOS, Apple Watch, and Android apps have not launched publicly yet. Once v1.0 ships, every automated release will sync version notes and feature screenshots here directly from CHANGELOG.md.',
    viewGithubReleases: 'Follow Releases on GitHub',
  },
  privacy: {
    pill: 'Make Things Simple and Safe',
    title: 'Privacy Policy',
    subtitle: 'PocketIon (com.thousandtimes.pocketion) · iOS, watchOS & Android',
    cards: [
      {
        title: 'No Ads, Ever',
        description:
          'No advertising SDKs, data brokers, or monetized personal data.',
      },
      {
        title: 'Keychain & Keystore Only',
        description:
          'Credentials are encrypted locally with Apple Keychain and Android Keystore.',
      },
      {
        title: 'Minimal to Zero Analytics',
        description:
          'Zero third-party trackers in the current release; strict minimal-data principle.',
      },
    ],
    sourceNote: 'Synced directly from PRIVACY.md in the PocketIon repository.',
  },
  support: {
    pill: 'Support & Troubleshooting',
    title: 'Support & Legal Notice',
    subtitle:
      'Quick pairing help, FAQs, and official contact channels for iOS & Android users.',
    quickCards: [
      {
        title: 'Pairing Guide',
        subtitle: '3-step QR setup',
        description:
          'Step-by-step QR pairing across Wi-Fi and 5G.',
        cta: 'Jump to Guide',
        href: '#guide',
      },
      {
        title: 'GitHub Issues',
        subtitle: 'Bugs & feature requests',
        description:
          'Open-source issue tracker for bug reports, troubleshooting, and ideas.',
        cta: 'Open GitHub Issues',
        href: 'issues',
        external: true,
      },
      {
        title: 'Privacy & Data Wipe',
        subtitle: 'Local storage & reset',
        description:
          'Review our privacy policy or learn how to clear all saved credentials.',
        cta: 'Read Privacy Policy',
        href: '/privacy',
      },
    ],
    faqHeading: 'Frequently Asked Questions',
    faqs: [
      {
        question: 'Cannot connect after scanning the Desktop QR code?',
        answer:
          'Ensure Antigravity Desktop is running with Remote Control enabled and your phone has an active Wi-Fi or 5G connection, then scan a fresh QR code in Settings.',
      },
      {
        question: 'How does remote connection work?',
        answer:
          'PocketIon connects directly through Antigravity Official Cloud Relay over Wi-Fi and 5G — no extra scripts or router setup needed.',
      },
      {
        question: 'How do Apple Watch approval notifications work?',
        answer:
          'Install the companion Watch app from the Apple Watch app on iPhone. Active tasks and command approvals sync automatically to your Apple Watch for one-tap Allow or Deny.',
      },
      {
        question: 'How do I delete all local credentials and caches?',
        answer:
          'Open Settings → Sign Out & Disconnect Host in PocketIon to immediately wipe all saved credentials, session cookies, and cached conversations.',
      },
    ],
    fullGuideHeading: 'Full Support Documentation',
    noticeBadge: 'MIT License · App Store 5.2.2 Notice',
    noticeTitle: 'Independent Client & Trademark Notice',
  },
  blog: {
    pill: 'Product & Engineering Notes',
    title: 'PocketIon Blog',
    subtitle:
      'Notes on product design, engineering trade-offs, and bringing AI coding naturally to your phone and wrist.',
    readTime: '{min} min read',
    readArticle: 'Read article',
    backToBlog: 'Back to all posts',
    moreComingDesc:
      "More deep-dives on PocketIon's product design, architecture, and Personal Dev Agent are on the way. Stay tuned.",
    moreComingTag: '+ More posts coming soon',
    notFoundTitle: 'Post not found',
    notFoundDesc: 'The article you are looking for does not exist or has moved.',
    closingTitle: 'PocketIon is 100% Open Source (MIT)',
    closingDesc: 'Inspect every line of code, share feedback, or follow along for launch day.',
    viewOnGithub: 'View on GitHub',
  },
  footer: {
    tagline: '© 2026 PocketIon · MIT Licensed · Make Things Simple and Safe',
    disclaimer:
      'PocketIon is an independent, unofficial open-source companion app and is not affiliated with, endorsed by, or sponsored by Google LLC. "Google" and "Antigravity" are trademarks of Google LLC.',
    blog: 'Blog',
    changelog: 'Changelog',
    privacy: 'Privacy',
    support: 'Support',
    terms: 'Notice',
    github: 'GitHub',
  },
};
