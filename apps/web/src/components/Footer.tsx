import { SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';

interface FooterProps {
  onNavigate: (path: string) => void;
}

export function Footer({ onNavigate }: FooterProps) {
  const { t } = useI18n();

  return (
    <footer className="mt-20 border-t border-obsidian-700/80 bg-obsidian-950/60">
      <div className="mx-auto max-w-6xl px-4 py-10 sm:px-6">
        <div className="flex flex-col items-start justify-between gap-4 sm:flex-row sm:items-center">
          <p className="text-xs font-medium text-slate-300">{t.footer.tagline}</p>
          <div className="flex flex-wrap items-center gap-5 text-xs text-slate-400">
            <button
              type="button"
              onClick={() => onNavigate('/changelog')}
              className="transition-colors hover:text-slate-100"
            >
              {t.footer.changelog}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/privacy')}
              className="transition-colors hover:text-slate-100"
            >
              {t.footer.privacy}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/support')}
              className="transition-colors hover:text-slate-100"
            >
              {t.footer.support}
            </button>
            <button
              type="button"
              onClick={() => onNavigate('/terms')}
              className="transition-colors hover:text-slate-100"
            >
              {t.footer.terms}
            </button>
            <a
              href={SITE_LINKS.githubRepo}
              target="_blank"
              rel="noreferrer"
              className="transition-colors hover:text-slate-100"
            >
              {t.footer.github}
            </a>
          </div>
        </div>
        <p className="mt-4 max-w-4xl text-xs leading-relaxed text-slate-500">
          {t.footer.disclaimer}
        </p>
      </div>
    </footer>
  );
}
