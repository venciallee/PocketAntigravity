import { SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';
import { PocketIonBrandBadge, PocketIonWordmark } from './BrandMark';

interface FooterProps {
  onNavigate: (path: string) => void;
}

export function Footer({ onNavigate }: FooterProps) {
  const { t } = useI18n();

  return (
    <footer
      className="mt-20 border-t border-brand-border transition-colors"
      style={{ backgroundColor: 'var(--bg-footer)' }}
    >
      <div className="mx-auto max-w-6xl px-4 py-10 sm:px-6">
        <div className="flex flex-col items-start justify-between gap-4 sm:flex-row sm:items-center">
          <div className="flex flex-wrap items-center gap-2.5">
            <PocketIonBrandBadge className="h-5 w-5" />
            <PocketIonWordmark className="text-sm" />
            <span className="text-xs font-medium text-brand-inkSec">· {t.footer.tagline}</span>
          </div>
          <div className="flex flex-wrap items-center gap-5 text-xs text-brand-inkSec">
            <button
              type="button"
              onClick={() => onNavigate('/blog')}
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.blog}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/changelog')}
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.changelog}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/privacy')}
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.privacy}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/support')}
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.support}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/terms')}
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.terms}
            </button>
            <a
              href={SITE_LINKS.githubRepo}
              target="_blank"
              rel="noreferrer"
              className="transition-colors hover:text-brand-ink"
            >
              {t.footer.github}
            </a>
          </div>
        </div>
        <p className="mt-4 max-w-4xl text-xs leading-relaxed text-brand-inkMuted">
          {t.footer.disclaimer}
        </p>
      </div>
    </footer>
  );
}
