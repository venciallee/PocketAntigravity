import { useState } from 'react';
import { Bug, ChevronDown, ExternalLink, QrCode, Shield } from 'lucide-react';
import noticeRaw from '@repo/NOTICE?raw';
import { MarkdownView } from '../components/MarkdownView';
import { SITE_LINKS } from '../config/links';
import { SUPPORT_GUIDE_MD } from '../content/support';
import { DEFAULT_LOCALE, useI18n } from '../i18n';

interface SupportPageProps {
  onNavigate: (path: string) => void;
}

export function SupportPage({ onNavigate }: SupportPageProps) {
  const { locale, t } = useI18n();
  const [openFaq, setOpenFaq] = useState<number | null>(0);
  const localizedSupport = SUPPORT_GUIDE_MD[locale] ?? SUPPORT_GUIDE_MD[DEFAULT_LOCALE];
  const cardIcons = [QrCode, Bug, Shield];

  return (
    <div className="mx-auto max-w-4xl px-4 pt-12 sm:px-6 sm:pt-16">
      <div className="text-center">
        <span className="inline-flex items-center rounded-full border border-blue-500/30 bg-blue-500/10 px-3.5 py-1 text-xs font-medium text-blue-300">
          {t.support.pill}
        </span>
        <h1 className="mt-4 text-3xl font-bold tracking-tight text-white sm:text-4xl">
          {t.support.title}
        </h1>
        <p className="mt-2 text-sm text-slate-400">{t.support.subtitle}</p>
      </div>

      {/* 3 Quick-Link Cards */}
      <div className="mt-10 grid gap-4 sm:grid-cols-3">
        {t.support.quickCards.map((card, idx) => {
          const Icon = cardIcons[idx] ?? QrCode;
          const isExternal = Boolean(card.external);
          const resolvedHref =
            card.href === 'issues' ? SITE_LINKS.githubIssues : card.href;

          return (
            <div
              key={card.title}
              className="flex flex-col justify-between rounded-2xl border border-obsidian-700 bg-obsidian-850 p-5"
            >
              <div>
                <div className="flex items-center gap-2.5">
                  <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-blue-500/10 text-blue-400">
                    <Icon className="h-4 w-4" />
                  </div>
                  <div>
                    <h2 className="text-sm font-semibold text-white">{card.title}</h2>
                    <p className="text-[11px] text-slate-500">{card.subtitle}</p>
                  </div>
                </div>
                <p className="mt-3 text-xs leading-relaxed text-slate-400">
                  {card.description}
                </p>
              </div>

              <div className="mt-4">
                {isExternal ? (
                  <a
                    href={resolvedHref}
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-1 text-xs font-semibold text-blue-400 hover:text-blue-300"
                  >
                    <span>{card.cta}</span>
                    <ExternalLink className="h-3.5 w-3.5" />
                  </a>
                ) : resolvedHref.startsWith('#') ? (
                  <a
                    href={resolvedHref}
                    className="inline-flex items-center gap-1 text-xs font-semibold text-blue-400 hover:text-blue-300"
                  >
                    <span>{card.cta} →</span>
                  </a>
                ) : (
                  <button
                    type="button"
                    onClick={() => onNavigate(resolvedHref)}
                    className="inline-flex items-center gap-1 text-xs font-semibold text-blue-400 hover:text-blue-300"
                  >
                    <span>{card.cta} →</span>
                  </button>
                )}
              </div>
            </div>
          );
        })}
      </div>

      {/* Interactive FAQ Accordion */}
      <section className="mt-10">
        <h2 className="mb-4 font-mono text-xs font-semibold uppercase tracking-wider text-slate-400">
          {t.support.faqHeading}
        </h2>
        <div className="space-y-2.5">
          {t.support.faqs.map((faq, idx) => {
            const isOpen = openFaq === idx;
            return (
              <div
                key={faq.question}
                className={`overflow-hidden rounded-xl border transition-colors ${
                  isOpen
                    ? 'border-blue-500/50 bg-obsidian-800/80'
                    : 'border-obsidian-700 bg-obsidian-850'
                }`}
              >
                <button
                  type="button"
                  onClick={() => setOpenFaq(isOpen ? null : idx)}
                  className="flex w-full items-center justify-between gap-4 px-5 py-4 text-left text-sm font-medium text-white"
                >
                  <span>{faq.question}</span>
                  <ChevronDown
                    className={`h-4 w-4 shrink-0 text-slate-400 transition-transform ${
                      isOpen ? 'rotate-180 text-blue-400' : ''
                    }`}
                  />
                </button>
                {isOpen && (
                  <div className="border-t border-obsidian-700/70 px-5 py-3.5 text-xs leading-relaxed text-slate-300">
                    {faq.answer}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      </section>

      {/* Single-source SUPPORT.md guide */}
      <section
        id="guide"
        className="mt-10 rounded-2xl border border-obsidian-700 bg-obsidian-850/70 p-6 sm:p-8"
      >
        <p className="mb-4 font-mono text-xs font-semibold uppercase tracking-wider text-blue-400">
          {t.support.fullGuideHeading}
        </p>
        <MarkdownView content={localizedSupport} />
      </section>

      {/* Independent Client & Trademark Notice (from repository NOTICE) */}
      <section
        id="terms"
        className="mt-10 rounded-2xl border border-obsidian-700 bg-obsidian-850 p-6 sm:p-7"
      >
        <span className="inline-flex rounded-md border border-blue-500/30 bg-blue-500/10 px-2.5 py-0.5 font-mono text-[11px] font-medium text-blue-300">
          {t.support.noticeBadge}
        </span>
        <h2 className="mt-3 text-base font-semibold text-white">
          {t.support.noticeTitle}
        </h2>
        <pre className="mt-4 whitespace-pre-wrap rounded-xl border border-obsidian-700/80 bg-obsidian-900 p-4 font-mono text-xs leading-relaxed text-slate-300">
          {noticeRaw.trim()}
        </pre>
      </section>
    </div>
  );
}
