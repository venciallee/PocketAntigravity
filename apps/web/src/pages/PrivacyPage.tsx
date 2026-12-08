import { BarChart2, Lock, ShieldOff } from 'lucide-react';
import privacyRawMd from '@repo/PRIVACY.md?raw';
import { MarkdownView } from '../components/MarkdownView';
import { extractMarkdownLocale, useI18n } from '../i18n';

export function PrivacyPage() {
  const { locale, t } = useI18n();
  const localizedPrivacy = extractMarkdownLocale(privacyRawMd, locale);
  const icons = [ShieldOff, Lock, BarChart2];

  return (
    <div className="mx-auto max-w-4xl px-4 pt-12 sm:px-6 sm:pt-16">
      <div className="text-center">
        <span className="inline-flex items-center gap-2 rounded-full border border-emerald-500/30 bg-emerald-500/10 px-3.5 py-1 text-xs font-medium text-emerald-700 dark:text-emerald-300">
          <span className="h-1.5 w-1.5 rounded-full bg-emerald-500 dark:bg-emerald-400" />
          {t.privacy.pill}
        </span>

        <h1 className="mt-4 text-3xl font-bold tracking-tight text-brand-ink sm:text-4xl">
          {t.privacy.title}
        </h1>
        <p className="mt-2 text-sm text-brand-inkSec">{t.privacy.subtitle}</p>
      </div>

      {/* 3 Trust Summary Cards */}
      <div className="mt-10 grid gap-4 sm:grid-cols-3">
        {t.privacy.cards.map((card, idx) => {
          const Icon = icons[idx] ?? Lock;
          return (
            <div
              key={card.title}
              className="brand-card-shadow rounded-2xl border border-brand-border bg-brand-card p-5"
            >
              <Icon className="h-5 w-5 text-brand-accentText" />
              <h2 className="mt-3 text-sm font-semibold text-brand-ink">{card.title}</h2>
              <p className="mt-1.5 text-xs leading-relaxed text-brand-inkSec">
                {card.description}
              </p>
            </div>
          );
        })}
      </div>

      {/* Single-source PRIVACY.md content */}
      <article className="brand-card-shadow mt-10 rounded-2xl border border-brand-border bg-brand-card p-6 sm:p-8">
        <MarkdownView content={localizedPrivacy} />
        <p className="mt-8 border-t border-brand-border pt-4 font-mono text-xs text-brand-inkMuted">
          {t.privacy.sourceNote}
        </p>
      </article>
    </div>
  );
}
