import { useState } from 'react';
import {
  CheckCircle2,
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
import { InteractiveDeviceShowcase } from '../components/InteractiveDeviceShowcase';
import { SITE_FLAGS, SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';

export function HomePage() {
  const { t } = useI18n();
  const [downloadModal, setDownloadModal] = useState<'ios' | 'android' | null>(null);

  const stepIcons = [QrCode, Cloud, CheckCircle2];
  const featureIcons = [Cpu, ShieldCheck, Code2];

  return (
    <div className="bg-grid-subtle">
      {/* Hero Section */}
      <section className="mx-auto max-w-5xl px-4 pb-10 pt-14 text-center sm:px-6 sm:pt-20">
        <div className="inline-flex items-center rounded-full border border-blue-500/30 bg-blue-500/10 px-3.5 py-1 text-xs font-medium tracking-wide text-blue-300">
          {t.home.eyebrow}
        </div>

        <h1 className="mx-auto mt-6 max-w-3xl text-4xl font-bold tracking-tight text-white sm:text-5xl md:text-6xl">
          {t.home.headline}
        </h1>

        <p className="mx-auto mt-5 max-w-2xl text-base leading-relaxed text-slate-400 sm:text-lg">
          {t.home.subtitle}
        </p>

        {/* Download CTA Buttons */}
        <div className="mt-8 flex flex-wrap items-center justify-center gap-3">
          <button
            type="button"
            onClick={() => setDownloadModal('ios')}
            className="inline-flex items-center gap-2 rounded-xl bg-blue-500 px-5 py-3 text-sm font-semibold text-white shadow-lg shadow-blue-500/20 transition-all hover:bg-blue-400"
          >
            <Download className="h-4 w-4" />
            <span>{t.home.downloadIos}</span>
            {SITE_FLAGS.appsComingSoon && (
              <span className="rounded-md bg-white/20 px-1.5 py-0.5 text-[11px] font-medium text-white">
                {t.home.comingSoonBadge}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={() => setDownloadModal('android')}
            className="inline-flex items-center gap-2 rounded-xl border border-obsidian-700 bg-obsidian-850 px-5 py-3 text-sm font-semibold text-slate-100 transition-colors hover:border-slate-500 hover:bg-obsidian-800"
          >
            <Smartphone className="h-4 w-4 text-slate-300" />
            <span>{t.home.downloadAndroid}</span>
            {SITE_FLAGS.appsComingSoon && (
              <span className="rounded-md border border-obsidian-700 bg-obsidian-800 px-1.5 py-0.5 text-[11px] font-medium text-slate-400">
                {t.home.comingSoonBadge}
              </span>
            )}
          </button>
        </div>

        {SITE_FLAGS.appsComingSoon && (
          <p className="mt-3 text-xs font-medium text-amber-300/90">
            {t.home.platformsComingSoon}
          </p>
        )}

        <p className="mt-2.5 text-xs text-slate-500">{t.home.unofficialCaption}</p>
      </section>

      {/* Interactive 3-Device Real UE Showcase */}
      <InteractiveDeviceShowcase />

      {/* 3-Step How It Works Strip */}
      <section className="mx-auto max-w-5xl px-4 pb-10 sm:px-6">
        <div className="rounded-2xl border border-obsidian-700 bg-obsidian-850/90 p-6 sm:p-7">
          <p className="mb-5 font-mono text-xs font-semibold uppercase tracking-wider text-blue-400">
            {t.home.stepsTitle}
          </p>
          <div className="grid gap-6 md:grid-cols-3">
            {t.home.steps.map((step, idx) => {
              const Icon = stepIcons[idx] ?? CheckCircle2;
              return (
                <div key={step.number} className="flex items-start gap-3.5">
                  <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-obsidian-700 bg-obsidian-800 text-blue-400">
                    <Icon className="h-4 w-4" />
                  </div>
                  <div>
                    <h3 className="text-sm font-semibold text-white">
                      {step.number}. {step.title}
                    </h3>
                    <p className="mt-1 text-xs leading-relaxed text-slate-400">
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
      <section className="mx-auto max-w-5xl px-4 pb-6 sm:px-6">
        <div className="grid gap-4 md:grid-cols-3">
          {t.home.features.map((feature, idx) => {
            const Icon = featureIcons[idx] ?? ShieldCheck;
            return (
              <div
                key={feature.title}
                className="rounded-2xl border border-obsidian-700 bg-obsidian-850/80 p-6 transition-colors hover:border-slate-600"
              >
                <div className="mb-3 inline-flex h-9 w-9 items-center justify-center rounded-xl bg-blue-500/10 text-blue-400">
                  <Icon className="h-4 w-4" />
                </div>
                <h3 className="text-base font-semibold text-white">{feature.title}</h3>
                <p className="mt-2 text-xs leading-relaxed text-slate-400">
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
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-4 backdrop-blur-sm"
          onClick={() => setDownloadModal(null)}
        >
          <div
            className="w-full max-w-md rounded-2xl border border-obsidian-700 bg-obsidian-850 p-6 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-4">
              <h2 className="text-lg font-semibold text-white">
                {downloadModal === 'ios'
                  ? t.home.downloadModal.iosTitle
                  : t.home.downloadModal.androidTitle}
              </h2>
              <button
                type="button"
                onClick={() => setDownloadModal(null)}
                className="rounded-lg p-1 text-slate-400 hover:bg-obsidian-800 hover:text-white"
                aria-label={t.home.downloadModal.close}
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="mt-3 text-sm leading-relaxed text-slate-300">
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
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-blue-500 px-4 py-2.5 text-sm font-semibold text-white transition-colors hover:bg-blue-400"
              >
                <span>{t.home.downloadModal.openReleases}</span>
                <ExternalLink className="h-4 w-4" />
              </a>
              <a
                href={SITE_LINKS.githubRepo}
                target="_blank"
                rel="noreferrer"
                className="inline-flex items-center justify-center gap-2 rounded-xl border border-obsidian-700 bg-obsidian-800 px-4 py-2.5 text-sm font-medium text-slate-200 transition-colors hover:border-slate-500"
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
