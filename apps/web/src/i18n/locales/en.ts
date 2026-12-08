import type { TranslationSchema } from '../types';

export const en: TranslationSchema = {
  meta: {
    siteTitle: 'PocketIon — Native mobile app for Antigravity',
    siteDescription:
      'Your personal dev agent · works with Antigravity. Unofficial open-source native iOS, Apple Watch & Android app for Google Antigravity Remote Control.',
    changelogTitle: 'Changelog — PocketIon',
    changelogDescription:
      'Version history, release notes, and feature screenshots for PocketIon across iOS, Apple Watch, and Android.',
    privacyTitle: 'Privacy Policy — PocketIon',
    privacyDescription:
      'Zero developer data collection privacy policy for PocketIon on iOS, watchOS, and Android. Local Keychain and Keystore encryption only.',
    supportTitle: 'Support & Notice — PocketIon',
    supportDescription:
      '3-step QR pairing guide, Official Cloud Relay FAQs, troubleshooting, and MIT open-source trademark notice for PocketIon.',
  },
  nav: {
    home: 'Home',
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
      'Pair with Antigravity Desktop or Cloud in one scan. Track Live Activities, review code diffs, and approve commands from your phone or wrist.',
    downloadIos: 'Download for iOS',
    downloadAndroid: 'Download for Android',
    comingSoonBadge: 'Coming soon',
    platformsComingSoon: 'iOS, Apple Watch & Android — Coming soon',
    unofficialCaption:
      'Unofficial open-source app · MIT Licensed · Not affiliated with Google LLC',
    sceneTabs: {
      overview: 'Home & Approval',
      details: 'Diff & Live Activity',
    },
    deviceCaptions: {
      iosApproval: 'iOS · Cascade Chat & Approval',
      androidHome: 'Android · Material 3 Home',
      watchApproval: 'Apple Watch · Wrist Approval',
      iosDiff: 'iOS · Changed Files & Diff',
      iosIsland: 'iOS · Dynamic Island Live',
      watchSessions: 'Apple Watch · Active Sessions',
    },
    stepsTitle: 'How it works',
    steps: [
      {
        number: '1',
        title: 'Scan Desktop QR',
        description:
          'Open Remote Control in Antigravity Desktop to show your pairing QR code.',
      },
      {
        number: '2',
        title: 'Official Cloud Relay',
        description:
          'Connect directly across Wi-Fi and 5G with zero desktop scripts or port forwarding.',
      },
      {
        number: '3',
        title: 'One-Tap Approval',
        description:
          'Monitor progress on your lock screen and approve commands with Face ID, fingerprint, or Apple Watch.',
      },
    ],
    features: [
      {
        title: '100% Native',
        description:
          'Built with Swift 6 & Jetpack Compose backed by a shared KMP core — zero WebView bloat.',
      },
      {
        title: 'Make Things Simple & Safe',
        description:
          'No ads ever, minimal to zero analytics, and hardware-encrypted Keychain & Keystore storage.',
      },
      {
        title: 'MIT Open Source',
        description:
          'Every line is public and auditable. Verify our privacy claims or build directly from source.',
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
        subtitle: 'QR & Official Cloud Relay',
        description:
          'Step-by-step QR pairing over Official Cloud Relay across Wi-Fi and 5G.',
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
        question: 'How does Official Cloud Relay work?',
        answer:
          'PocketIon connects directly to Antigravity Official Cloud Relay using native Connect-RPC — working across Wi-Fi and 5G without desktop scripts or port forwarding.',
      },
      {
        question: 'How do Apple Watch approval notifications work?',
        answer:
          'Install the companion Watch app from the Apple Watch app on iPhone. Active runs and pending command approvals sync automatically to your wrist for one-tap Allow or Deny.',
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
  footer: {
    tagline: '© 2026 PocketIon · MIT Licensed · Make Things Simple and Safe',
    disclaimer:
      'PocketIon is an independent, unofficial open-source companion app and is not affiliated with, endorsed by, or sponsored by Google LLC. "Google" and "Antigravity" are trademarks of Google LLC.',
    changelog: 'Changelog',
    privacy: 'Privacy',
    support: 'Support',
    terms: 'Notice',
    github: 'GitHub',
  },
};
