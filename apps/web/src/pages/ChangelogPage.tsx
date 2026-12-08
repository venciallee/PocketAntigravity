import { Clock, ExternalLink, Sparkles } from 'lucide-react';
import changelogRawMd from '@repo/CHANGELOG.md?raw';
import { MarkdownView } from '../components/MarkdownView';
import { SITE_FLAGS, SITE_LINKS } from '../config/links';
import { CHANGELOG_MEDIA } from '../data/changelogMedia';
import { useI18n } from '../i18n';

interface ParsedRelease {
  version: string;
  date: string;
  body: string;
}

function parseChangelogReleases(raw: string): ParsedRelease[] {
  const cleaned = raw
    .replace(/<!--\s*RELEASE_NOTES:START\s*-->/g, '')
    .replace(/<!--\s*RELEASE_NOTES:END\s*-->/g, '')
    .replace(/\r\n/g, '\n');

  const headingRegex = /^##\s+(v[^\s(]+)(?:\s*\(([^)]+)\))?\s*$/gm;
  const matches = [...cleaned.matchAll(headingRegex)];

  return matches.map((match, idx) => {
    const start = (match.index ?? 0) + match[0].length;
    const end =
      idx + 1 < matches.length ? (matches[idx + 1].index ?? cleaned.length) : cleaned.length;
    return {
      version: match[1].trim(),
      date: (match[2] ?? '').trim(),
      body: cleaned.slice(start, end).trim(),
    };
  });
}

export function ChangelogPage() {
  const { t } = useI18n();
  const releases = parseChangelogReleases(changelogRawMd);

  return (
    <div className="mx-auto max-w-4xl px-4 pt-12 sm:px-6 sm:pt-16">
      <div className="text-center">
        <span className="inline-flex items-center gap-1.5 rounded-full border border-brand-accentBorder bg-brand-accentSoft px-3.5 py-1 text-xs font-medium text-brand-accentText">
          <Sparkles className="h-3.5 w-3.5" />
          {t.changelog.pill}
        </span>

        <h1 className="mt-4 text-3xl font-bold tracking-tight text-brand-ink sm:text-4xl">
          {t.changelog.title}
        </h1>
        <p className="mt-2 text-sm text-brand-inkSec">{t.changelog.subtitle}</p>
      </div>

      {SITE_FLAGS.changelogComingSoon ? (
        <section className="brand-card-shadow mt-10 rounded-2xl border border-brand-border bg-brand-card p-8 text-center sm:p-12">
          <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl border border-brand-accentBorder bg-brand-accentSoft text-brand-accentText">
            <Clock className="h-6 w-6" />
          </div>
          <span className="mt-5 inline-flex rounded-full border border-amber-500/30 bg-amber-500/10 px-3 py-0.5 font-mono text-xs font-medium text-amber-600 dark:text-amber-300">
            {t.changelog.comingSoonBadge}
          </span>
          <h2 className="mt-3 text-xl font-semibold text-brand-ink">
            {t.changelog.comingSoonTitle}
          </h2>
          <p className="mx-auto mt-2.5 max-w-lg text-sm leading-relaxed text-brand-inkSec">
            {t.changelog.comingSoonDesc}
          </p>
          <div className="mt-6 flex flex-wrap items-center justify-center gap-3">
            <a
              href={SITE_LINKS.githubReleases}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-2 rounded-xl bg-brand-accent px-4 py-2.5 text-xs font-semibold text-brand-accentInk transition-colors hover:bg-brand-accentHover"
            >
              <span>{t.changelog.viewGithubReleases}</span>
              <ExternalLink className="h-3.5 w-3.5" />
            </a>
          </div>
        </section>
      ) : (
        <div className="mt-10 space-y-6">
          {releases.map((release) => {
            const screenshots = CHANGELOG_MEDIA[release.version] ?? [];
            return (
              <article
                key={release.version}
                className="brand-card-shadow rounded-2xl border border-brand-border bg-brand-card p-6 sm:p-8"
              >
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-brand-border pb-4">
                  <span className="rounded-lg border border-brand-accentBorder bg-brand-accentSoft px-2.5 py-1 font-mono text-sm font-semibold text-brand-accentText">
                    {release.version}
                  </span>
                  {release.date && (
                    <time className="font-mono text-xs text-brand-inkMuted">{release.date}</time>
                  )}
                </div>

                <div className="mt-4">
                  <MarkdownView content={release.body} />
                </div>

                {screenshots.length > 0 && (
                  <div className="mt-6 grid gap-4 border-t border-brand-border pt-6 sm:grid-cols-3">
                    {screenshots.map((shot) => (
                      <figure
                        key={shot.caption}
                        className="flex flex-col items-center rounded-xl border border-brand-border bg-brand-subtle p-3"
                      >
                        <img
                          src={shot.src}
                          alt={shot.alt}
                          className="max-h-64 rounded-lg object-contain"
                          loading="lazy"
                        />
                        <figcaption className="mt-2 text-xs text-brand-inkSec">
                          {shot.caption}
                        </figcaption>
                      </figure>
                    ))}
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}
