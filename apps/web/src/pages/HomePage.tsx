import { useState } from 'react';
import {
  CheckCircle2,
  ChevronRight,
  Cloud,
  Code2,
  Cpu,
  Download,
  ExternalLink,
  QrCode,
  ShieldCheck,
  Smartphone,
  X,
} from 'lucide-react';
import { PocketIonBrandBadge } from '../components/BrandMark';
import { InteractiveDeviceShowcase } from '../components/InteractiveDeviceShowcase';
import { SITE_FLAGS, SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';

export function HomePage() {
  const { t } = useI18n();
  const [downloadModal, setDownloadModal] = useState<'ios' | 'android' | null>(null);

  const stepIcons = [QrCode, Cloud, CheckCircle2];
  const stepAccents = [
    'text-[#255CE6] dark:text-[#8EB4FF]',
    'text-[#198754] dark:text-[#6FD8A6]',
    'text-[#B86E00] dark:text-[#F2B866]',
  ];
  const featureIcons = [Cpu, ShieldCheck, Code2];
  const featureAccents = [
    'text-[#255CE6] dark:text-[#8EB4FF]',
    'text-[#198754] dark:text-[#6FD8A6]',
    'text-[#8250DF] dark:text-[#A371F7]',
  ];

  return (
    <div>
      {/* Linear-Inspired Editorial Hero */}
      <section className="mx-auto max-w-5xl px-4 pb-10 pt-14 text-center sm:px-6 sm:pt-20">
        <div className="inline-flex items-center gap-2 rounded-full border border-brand-border bg-brand-card/80 px-3 py-1 text-xs font-medium text-brand-inkSec backdrop-blur-sm">
          <PocketIonBrandBadge className="h-3.5 w-3.5" />
          <span>{t.home.eyebrow}</span>
        </div>

        <h1 className="linear-headline mx-auto mt-6 max-w-3xl text-4xl font-semibold tracking-[-0.03em] sm:text-5xl md:text-[56px] md:leading-[1.08]">
          {t.home.headline}
        </h1>

        <p className="mx-auto mt-5 max-w-2xl text-base leading-relaxed text-brand-inkSec sm:text-[17px]">
          {t.home.subtitle}
        </p>

        {/* Linear-Style High-Contrast Primary CTA + Clean Ghost Link */}
        <div className="mt-8 flex flex-wrap items-center justify-center gap-3">
          <button
            type="button"
            onClick={() => setDownloadModal('ios')}
            className="linear-cta inline-flex items-center gap-2 rounded-xl px-5 py-2.5 text-sm font-semibold transition-all"
          >
            <Download className="h-4 w-4" />
            <span>{t.home.downloadIos}</span>
            {SITE_FLAGS.appsComingSoon && (
              <span className="rounded-md bg-current/10 px-1.5 py-0.5 text-[11px] font-medium opacity-80">
                {t.home.comingSoonBadge}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={() => setDownloadModal('android')}
            className="inline-flex items-center gap-1.5 rounded-xl border border-brand-border bg-transparent px-4 py-2.5 text-sm font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:bg-brand-elevated/60 hover:text-brand-ink"
          >
            <Smartphone className="h-4 w-4" />
            <span>{t.home.downloadAndroid}</span>
            {SITE_FLAGS.appsComingSoon && (
              <span className="rounded-md border border-brand-border px-1.5 py-0.5 text-[11px] font-medium text-brand-inkMuted">
                {t.home.comingSoonBadge}
              </span>
            )}
            <ChevronRight className="h-3.5 w-3.5 text-brand-inkMuted" />
          </button>
        </div>

        {SITE_FLAGS.appsComingSoon && (
          <p className="mt-3.5 text-xs font-medium text-amber-600/90 dark:text-amber-300/80">
            {t.home.platformsComingSoon}
          </p>
        )}

        <p className="mt-2 text-xs text-brand-inkMuted">{t.home.unofficialCaption}</p>
      </section>

      {/* Interactive 3-Device Real UE Showcase */}
      <InteractiveDeviceShowcase />

      {/* 3-Step How It Works Strip */}
      <section className="mx-auto max-w-5xl px-4 pb-8 sm:px-6">
        <div className="brand-card-shadow rounded-2xl border border-brand-border bg-brand-card p-6 sm:p-7">
          <div className="mb-5 flex items-center gap-2">
            <span className="h-1.5 w-1.5 rounded-full bg-[#255CE6] dark:bg-[#8EB4FF]" />
            <p className="font-mono text-[11px] font-semibold uppercase tracking-[0.14em] text-brand-inkSec">
              {t.home.stepsTitle}
            </p>
          </div>
          <div className="grid gap-6 md:grid-cols-3">
            {t.home.steps.map((step, idx) => {
              const Icon = stepIcons[idx] ?? CheckCircle2;
              const accentClass = stepAccents[idx] ?? 'text-brand-accentText';
              return (
                <div key={step.number} className="flex items-start gap-3.5">
                  <div
                    className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-brand-border bg-brand-elevated ${accentClass}`}
                  >
                    <Icon className="h-4 w-4" />
                  </div>
                  <div>
                    <h3 className="text-sm font-semibold text-brand-ink">
                      <span className="mr-1 font-mono text-xs text-brand-inkMuted">
                        0{step.number}
                      </span>
                      {step.title}
                    </h3>
                    <p className="mt-1 text-xs leading-relaxed text-brand-inkSec">
                      {step.description}
                    </p>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </section>

      {/* 3 Core Feature Cards */}
      <section className="mx-auto max-w-5xl px-4 pb-8 sm:px-6">
        <div className="grid gap-4 md:grid-cols-3">
          {t.home.features.map((feature, idx) => {
            const Icon = featureIcons[idx] ?? ShieldCheck;
            const accentClass = featureAccents[idx] ?? 'text-brand-accentText';
            return (
              <div
                key={feature.title}
                className="brand-card-shadow rounded-2xl border border-brand-border bg-brand-card p-6 transition-colors hover:border-brand-borderStrong"
              >
                <div
                  className={`mb-3.5 inline-flex h-9 w-9 items-center justify-center rounded-xl border border-brand-border bg-brand-elevated ${accentClass}`}
                >
                  <Icon className="h-4 w-4" />
                </div>
                <h3 className="text-[15px] font-semibold tracking-tight text-brand-ink">
                  {feature.title}
                </h3>
                <p className="mt-2 text-xs leading-relaxed text-brand-inkSec">
                  {feature.description}
                </p>
              </div>
            );
          })}
        </div>
      </section>

      {/* Download Modal */}
      {downloadModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 px-4 backdrop-blur-sm"
          onClick={() => setDownloadModal(null)}
        >
          <div
            className="brand-card-shadow w-full max-w-md rounded-2xl border border-brand-border bg-brand-card p-6"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-4">
              <h2 className="text-lg font-semibold text-brand-ink">
                {downloadModal === 'ios'
                  ? t.home.downloadModal.iosTitle
                  : t.home.downloadModal.androidTitle}
              </h2>
              <button
                type="button"
                onClick={() => setDownloadModal(null)}
                className="rounded-lg p-1 text-brand-inkSec hover:bg-brand-elevated hover:text-brand-ink"
                aria-label={t.home.downloadModal.close}
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="mt-3 text-sm leading-relaxed text-brand-inkSec">
              {downloadModal === 'ios'
                ? t.home.downloadModal.iosDesc
                : t.home.downloadModal.androidDesc}
            </p>

            <div className="mt-6 flex flex-col gap-2.5">
              <a
                href={
                  downloadModal === 'ios'
                    ? SITE_LINKS.iosDownload
                    : SITE_LINKS.androidDownload
                }
                target="_blank"
                rel="noreferrer"
                className="linear-cta inline-flex items-center justify-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold transition-all"
              >
                <span>{t.home.downloadModal.openReleases}</span>
                <ExternalLink className="h-4 w-4" />
              </a>
              <a
                href={SITE_LINKS.githubRepo}
                target="_blank"
                rel="noreferrer"
                className="inline-flex items-center justify-center gap-2 rounded-xl border border-brand-border bg-brand-elevated px-4 py-2.5 text-sm font-medium text-brand-ink transition-colors hover:border-brand-borderStrong"
              >
                <span>{t.home.downloadModal.buildFromSource}</span>
                <ExternalLink className="h-4 w-4" />
              </a>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
