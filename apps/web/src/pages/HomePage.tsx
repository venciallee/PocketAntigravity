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
import iosApprovalImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer.png';
import iosDiffImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review.png';
import iosIslandImg from '@repo/docs/images/screenshots/ios/ue13c-dynamic-island-expanded.png';
import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import watchApprovalImg from '@repo/docs/images/screenshots/watch/w08-approval-notification.png';
import watchSessionsImg from '@repo/docs/images/screenshots/watch/w01-sessions.png';
import { SITE_FLAGS, SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';

export function HomePage() {
  const { t } = useI18n();
  const [scene, setScene] = useState<'overview' | 'details'>('overview');
  const [downloadModal, setDownloadModal] = useState<'ios' | 'android' | null>(null);

  const stepIcons = [QrCode, Cloud, CheckCircle2];
  const featureIcons = [Cpu, ShieldCheck, Code2];

  return (
    <div className="bg-grid-subtle">
      {/* Hero Section */}
      <section className="mx-auto max-w-5xl px-4 pb-12 pt-14 text-center sm:px-6 sm:pt-20">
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

      {/* Real 3-Device Screenshot Showcase */}
      <section className="mx-auto max-w-6xl px-4 pb-16 sm:px-6">
        <div className="mb-6 flex justify-center">
          <div className="inline-flex rounded-xl border border-obsidian-700 bg-obsidian-850 p-1">
            <button
              type="button"
              onClick={() => setScene('overview')}
              className={`rounded-lg px-3.5 py-1.5 text-xs font-medium transition-colors ${
                scene === 'overview'
                  ? 'bg-obsidian-800 text-white shadow-sm'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {t.home.sceneTabs.overview}
            </button>
            <button
              type="button"
              onClick={() => setScene('details')}
              className={`rounded-lg px-3.5 py-1.5 text-xs font-medium transition-colors ${
                scene === 'details'
                  ? 'bg-obsidian-800 text-white shadow-sm'
                  : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {t.home.sceneTabs.details}
            </button>
          </div>
        </div>

        <div className="grid items-end justify-items-center gap-6 md:grid-cols-3">
          {/* Left Phone */}
          <figure className="flex flex-col items-center">
            <div className="overflow-hidden rounded-[2rem] border-2 border-obsidian-700 bg-black p-1.5 shadow-2xl shadow-black/60">
              <img
                src={scene === 'overview' ? iosApprovalImg : iosDiffImg}
                alt={
                  scene === 'overview'
                    ? t.home.deviceCaptions.iosApproval
                    : t.home.deviceCaptions.iosDiff
                }
                className="w-[235px] rounded-[1.6rem] sm:w-[250px]"
                loading="eager"
              />
            </div>
            <figcaption className="mt-3 text-xs font-medium text-slate-400">
              {scene === 'overview'
                ? t.home.deviceCaptions.iosApproval
                : t.home.deviceCaptions.iosDiff}
            </figcaption>
          </figure>

          {/* Center Phone */}
          <figure className="flex flex-col items-center">
            <div className="overflow-hidden rounded-[2rem] border-2 border-blue-500/30 bg-black p-1.5 shadow-2xl shadow-blue-950/30">
              <img
                src={scene === 'overview' ? androidHomeImg : iosIslandImg}
                alt={
                  scene === 'overview'
                    ? t.home.deviceCaptions.androidHome
                    : t.home.deviceCaptions.iosIsland
                }
                className="w-[235px] rounded-[1.6rem] sm:w-[250px]"
                loading="eager"
              />
            </div>
            <figcaption className="mt-3 text-xs font-medium text-slate-400">
              {scene === 'overview'
                ? t.home.deviceCaptions.androidHome
                : t.home.deviceCaptions.iosIsland}
            </figcaption>
          </figure>

          {/* Right Watch */}
          <figure className="flex flex-col items-center">
            <div className="overflow-hidden rounded-[2.25rem] border-2 border-obsidian-700 bg-black p-2 shadow-2xl shadow-black/60">
              <img
                src={scene === 'overview' ? watchApprovalImg : watchSessionsImg}
                alt={
                  scene === 'overview'
                    ? t.home.deviceCaptions.watchApproval
                    : t.home.deviceCaptions.watchSessions
                }
                className="w-[185px] rounded-[1.75rem] sm:w-[200px]"
                loading="eager"
              />
            </div>
            <figcaption className="mt-3 text-xs font-medium text-slate-400">
              {scene === 'overview'
                ? t.home.deviceCaptions.watchApproval
                : t.home.deviceCaptions.watchSessions}
            </figcaption>
          </figure>
        </div>
      </section>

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
