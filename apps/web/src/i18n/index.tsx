import React, { createContext, useContext, useEffect, useMemo, useState } from 'react';
import { en } from './locales/en';
import { zhCN } from './locales/zh-CN';
import type { LocaleCode, LocaleMeta, TranslationSchema } from './types';

export const DEFAULT_LOCALE: LocaleCode = 'en';

export const SUPPORTED_LOCALES: LocaleMeta[] = [
  { code: 'en', label: 'English', shortLabel: 'EN' },
  { code: 'zh-CN', label: '简体中文', shortLabel: '中文' },
];

const LOCALE_DICTIONARIES: Record<LocaleCode, TranslationSchema> = {
  en,
  'zh-CN': zhCN,
};

const STORAGE_KEY = 'pocketion.locale';

function resolveInitialLocale(): LocaleCode {
  if (typeof window === 'undefined') return DEFAULT_LOCALE;
  const params = new URLSearchParams(window.location.search);
  const queryLang = params.get('lang');
  if (queryLang && queryLang in LOCALE_DICTIONARIES) {
    return queryLang as LocaleCode;
  }
  const saved = window.localStorage.getItem(STORAGE_KEY);
  if (saved && saved in LOCALE_DICTIONARIES) {
    return saved as LocaleCode;
  }
  return DEFAULT_LOCALE;
}

/**
 * Extracts a single language section from a multi-language repository Markdown
 * file delimited by `<!-- lang:en -->`, `<!-- lang:zh-CN -->`, etc.
 * Automatically falls back to English if the requested locale is not present.
 */
export function extractMarkdownLocale(raw: string, locale: LocaleCode): string {
  const markerRegex = /<!--\s*lang:([a-zA-Z0-9-]+)\s*-->/g;
  const matches = [...raw.matchAll(markerRegex)];
  if (matches.length > 0) {
    const sections = new Map<string, string>();
    for (let i = 0; i < matches.length; i += 1) {
      const code = matches[i][1];
      const start = (matches[i].index ?? 0) + matches[i][0].length;
      const end =
        i + 1 < matches.length ? (matches[i + 1].index ?? raw.length) : raw.length;
      sections.set(code, raw.slice(start, end).trim());
    }
    return sections.get(locale) ?? sections.get(DEFAULT_LOCALE) ?? raw.trim();
  }

  // Fallback for bilingual docs separated by a Chinese H1 heading (`# 隐私政策`)
  const zhHeadingIdx = raw.search(/^#\s+隐私政策/m);
  if (zhHeadingIdx > 0) {
    const enPart = raw.slice(0, zhHeadingIdx).replace(/\n---\s*$/, '').trim();
    const zhPart = raw.slice(zhHeadingIdx).trim();
    return locale === 'zh-CN' ? zhPart : enPart;
  }

  return raw.trim();
}

interface I18nContextValue {
  locale: LocaleCode;
  setLocale: (next: LocaleCode) => void;
  t: TranslationSchema;
}

const I18nContext = createContext<I18nContextValue | null>(null);

export function I18nProvider({ children }: { children: React.ReactNode }) {
  const [locale, setLocaleState] = useState<LocaleCode>(resolveInitialLocale);

  const setLocale = (next: LocaleCode) => {
    setLocaleState(next);
    if (typeof window !== 'undefined') {
      window.localStorage.setItem(STORAGE_KEY, next);
    }
  };

  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);

  const value = useMemo<I18nContextValue>(
    () => ({
      locale,
      setLocale,
      t: LOCALE_DICTIONARIES[locale] ?? LOCALE_DICTIONARIES[DEFAULT_LOCALE],
    }),
    [locale],
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18nContextValue {
  const ctx = useContext(I18nContext);
  if (!ctx) {
    throw new Error('useI18n must be used within I18nProvider');
  }
  return ctx;
}
