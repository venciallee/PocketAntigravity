import { useEffect, useRef, useState } from 'react';
import { ChevronDown, Globe, Menu, Moon, Sun, X } from 'lucide-react';
import { SITE_LINKS } from '../config/links';
import { SUPPORTED_LOCALES, useI18n } from '../i18n';
import { useTheme } from '../theme';
import { PocketIonBrandBadge, PocketIonWordmark } from './BrandMark';

interface NavbarProps {
  currentPath: string;
  onNavigate: (path: string) => void;
}

export function Navbar({ currentPath, onNavigate }: NavbarProps) {
  const { locale, setLocale, t } = useI18n();
  const { theme, toggleTheme } = useTheme();
  const isZh = locale === 'zh-CN';
  const [langOpen, setLangOpen] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const dropdownRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const handleOutside = (e: MouseEvent) => {
      if (dropdownRef.current && !dropdownRef.current.contains(e.target as Node)) {
        setLangOpen(false);
      }
    };
    document.addEventListener('mousedown', handleOutside);
    return () => document.removeEventListener('mousedown', handleOutside);
  }, []);

  const currentLocaleMeta =
    SUPPORTED_LOCALES.find((l) => l.code === locale) ?? SUPPORTED_LOCALES[0];

  const navItems = [
    { path: '/', label: t.nav.home },
    { path: '/changelog', label: t.nav.changelog },
    { path: '/privacy', label: t.nav.privacy },
    { path: '/support', label: t.nav.support },
  ];

  const handleNav = (path: string) => {
    onNavigate(path);
    setMobileOpen(false);
  };

  const themeToggleLabel =
    theme === 'dark'
      ? isZh
        ? '冰川白'
        : 'Porcelain'
      : isZh
        ? '曜石黑'
        : 'Obsidian';

  return (
    <header
      className="sticky top-0 z-40 border-b border-brand-border backdrop-blur-md transition-colors"
      style={{ backgroundColor: 'var(--bg-nav)' }}
    >
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
        <button
          type="button"
          onClick={() => handleNav('/')}
          className="flex items-center gap-2.5 text-left transition-opacity hover:opacity-90"
        >
          <PocketIonBrandBadge className="h-7 w-7" />
          <PocketIonWordmark className="text-[17px]" />
        </button>

        {/* Desktop Nav */}
        <div className="hidden items-center gap-5 md:flex">
          <nav className="flex items-center gap-1">
            {navItems.map((item) => {
              const active =
                item.path === '/'
                  ? currentPath === '/'
                  : currentPath === item.path ||
                    (item.path === '/support' && currentPath === '/terms');
              return (
                <button
                  key={item.path}
                  type="button"
                  onClick={() => handleNav(item.path)}
                  className={`rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
                    active
                      ? 'bg-brand-pillBg text-brand-pillFg shadow-sm'
                      : 'text-brand-inkSec hover:bg-brand-elevated hover:text-brand-ink'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          <div className="h-4 w-px bg-brand-border" />

          {/* Obsidian Dark / Ion Porcelain Light Theme Switcher */}
          <button
            type="button"
            onClick={toggleTheme}
            aria-label={isZh ? '切换曜石黑与冷瓷冰川白主题' : 'Toggle Obsidian Dark & Ion Porcelain Light'}
            title={
              theme === 'dark'
                ? isZh
                  ? '切换至冷瓷冰川白（亮色）'
                  : 'Switch to Ion Porcelain (Light)'
                : isZh
                  ? '切换至曜石黑（主调）'
                  : 'Switch to Obsidian Dark'
            }
            className="flex items-center gap-1.5 rounded-lg border border-brand-border bg-brand-card px-2.5 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
          >
            {theme === 'dark' ? (
              <Sun className="h-3.5 w-3.5 text-brand-accentText" />
            ) : (
              <Moon className="h-3.5 w-3.5 text-brand-accentText" />
            )}
            <span>{themeToggleLabel}</span>
          </button>

          {/* Language Selector */}
          <div className="relative" ref={dropdownRef}>
            <button
              type="button"
              onClick={() => setLangOpen((v) => !v)}
              aria-label={t.nav.languageLabel}
              className="flex items-center gap-1.5 rounded-lg border border-brand-border bg-brand-card px-2.5 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
            >
              <Globe className="h-3.5 w-3.5 text-brand-inkMuted" />
              <span>{currentLocaleMeta.label}</span>
              <ChevronDown className="h-3 w-3 text-brand-inkMuted" />
            </button>

            {langOpen && (
              <div className="brand-card-shadow absolute right-0 mt-2 w-36 overflow-hidden rounded-xl border border-brand-border bg-brand-card py-1">
                {SUPPORTED_LOCALES.map((item) => (
                  <button
                    key={item.code}
                    type="button"
                    onClick={() => {
                      setLocale(item.code);
                      setLangOpen(false);
                    }}
                    className={`flex w-full items-center justify-between px-3 py-2 text-left text-xs transition-colors ${
                      item.code === locale
                        ? 'bg-brand-accentSoft font-semibold text-brand-accentText'
                        : 'text-brand-inkSec hover:bg-brand-elevated hover:text-brand-ink'
                    }`}
                  >
                    <span>{item.label}</span>
                    <span className="font-mono text-[11px] text-brand-inkMuted">
                      {item.shortLabel}
                    </span>
                  </button>
                ))}
              </div>
            )}
          </div>

          <a
            href={SITE_LINKS.githubRepo}
            target="_blank"
            rel="noreferrer"
            className="rounded-lg border border-brand-border bg-brand-card px-3 py-1.5 text-xs font-medium text-brand-ink transition-colors hover:border-brand-borderStrong"
          >
            {t.nav.github}
          </a>
        </div>

        {/* Mobile Actions */}
        <div className="flex items-center gap-2 md:hidden">
          <button
            type="button"
            onClick={toggleTheme}
            aria-label={isZh ? '切换深浅色' : 'Toggle theme'}
            className="inline-flex items-center justify-center rounded-lg border border-brand-border bg-brand-card p-2 text-brand-inkSec"
          >
            {theme === 'dark' ? (
              <Sun className="h-4 w-4 text-brand-accentText" />
            ) : (
              <Moon className="h-4 w-4 text-brand-accentText" />
            )}
          </button>

          <button
            type="button"
            onClick={() => setMobileOpen((v) => !v)}
            className="inline-flex items-center justify-center rounded-lg border border-brand-border bg-brand-card p-2 text-brand-ink"
            aria-label="Menu"
          >
            {mobileOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
          </button>
        </div>
      </div>

      {/* Mobile Dropdown */}
      {mobileOpen && (
        <div className="border-t border-brand-border bg-brand-canvas px-4 py-4 md:hidden">
          <div className="flex flex-col gap-1">
            {navItems.map((item) => (
              <button
                key={item.path}
                type="button"
                onClick={() => handleNav(item.path)}
                className={`rounded-lg px-3 py-2 text-left text-sm font-medium ${
                  currentPath === item.path
                    ? 'bg-brand-pillBg text-brand-pillFg'
                    : 'text-brand-inkSec hover:bg-brand-elevated'
                }`}
              >
                {item.label}
              </button>
            ))}
            <a
              href={SITE_LINKS.githubRepo}
              target="_blank"
              rel="noreferrer"
              className="rounded-lg px-3 py-2 text-sm font-medium text-brand-inkSec hover:bg-brand-elevated"
            >
              {t.nav.github}
            </a>
          </div>
          <div className="mt-3 flex flex-wrap gap-2 border-t border-brand-border pt-3">
            {SUPPORTED_LOCALES.map((item) => (
              <button
                key={item.code}
                type="button"
                onClick={() => {
                  setLocale(item.code);
                  setMobileOpen(false);
                }}
                className={`rounded-lg border px-3 py-1.5 text-xs font-medium ${
                  item.code === locale
                    ? 'border-brand-accentBorder bg-brand-accentSoft text-brand-accentText'
                    : 'border-brand-border bg-brand-card text-brand-inkSec'
                }`}
              >
                {item.label}
              </button>
            ))}
          </div>
        </div>
      )}
    </header>
  );
}
