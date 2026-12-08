export type LocaleCode = 'en' | 'zh-CN';

export interface LocaleMeta {
  code: LocaleCode;
  label: string;
  shortLabel: string;
}

export interface TranslationSchema {
  meta: {
    siteTitle: string;
    siteDescription: string;
    blogTitle: string;
    blogDescription: string;
    changelogTitle: string;
    changelogDescription: string;
    privacyTitle: string;
    privacyDescription: string;
    supportTitle: string;
    supportDescription: string;
  };
  nav: {
    home: string;
    blog: string;
    changelog: string;
    privacy: string;
    support: string;
    github: string;
    languageLabel: string;
  };
  home: {
    eyebrow: string;
    headline: string;
    subtitle: string;
    downloadIos: string;
    downloadAndroid: string;
    comingSoonBadge: string;
    platformsComingSoon: string;
    unofficialCaption: string;
    sceneTabs: {
      overview: string;
      details: string;
    };
    deviceCaptions: {
      iosApproval: string;
      androidHome: string;
      watchApproval: string;
      iosDiff: string;
      iosIsland: string;
      watchSessions: string;
    };
    stepsTitle: string;
    steps: Array<{
      number: string;
      title: string;
      description: string;
    }>;
    features: Array<{
      title: string;
      description: string;
    }>;
    downloadModal: {
      iosTitle: string;
      androidTitle: string;
      iosDesc: string;
      androidDesc: string;
      openReleases: string;
      buildFromSource: string;
      close: string;
    };
  };
  blog: {
    pill: string;
    title: string;
    subtitle: string;
    readTime: string;
    readArticle: string;
    backToBlog: string;
    moreComingDesc: string;
    moreComingTag: string;
    notFoundTitle: string;
    notFoundDesc: string;
    closingTitle: string;
    closingDesc: string;
    viewOnGithub: string;
  };
  changelog: {
    pill: string;
    title: string;
    subtitle: string;
    comingSoonBadge: string;
    comingSoonTitle: string;
    comingSoonDesc: string;
    viewGithubReleases: string;
  };
  privacy: {
    pill: string;
    title: string;
    subtitle: string;
    cards: Array<{
      title: string;
      description: string;
    }>;
    sourceNote: string;
  };
  support: {
    pill: string;
    title: string;
    subtitle: string;
    quickCards: Array<{
      title: string;
      subtitle: string;
      description: string;
      cta: string;
      href: string;
      external?: boolean;
    }>;
    faqHeading: string;
    faqs: Array<{
      question: string;
      answer: string;
    }>;
    fullGuideHeading: string;
    noticeBadge: string;
    noticeTitle: string;
  };
  footer: {
    tagline: string;
    disclaimer: string;
    blog: string;
    changelog: string;
    privacy: string;
    support: string;
    terms: string;
    github: string;
  };
}
