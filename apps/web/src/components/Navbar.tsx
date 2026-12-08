import { useEffect, useRef, useState } from 'react';
import { ChevronDown, Globe, Menu, X } from 'lucide-react';
import appIconUrl from '@repo/assets/brand/app-icon.svg';
import { SITE_LINKS } from '../config/links';
import { SUPPORTED_LOCALES, useI18n } from '../i18n';

interface NavbarProps {
  currentPath: string;
  onNavigate: (path: string) => void;
}

export function Navbar({ currentPath, onNavigate }: NavbarProps) {
  const { locale, setLocale, t } = useI18n();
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

  return (
    <header className="sticky top-0 z-40 border-b border-obsidian-700/80 bg-obsidian-900/85 backdrop-blur-md">
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
        <button
          type="button"
          onClick={() => handleNav('/')}
          className="flex items-center gap-2.5 text-left transition-opacity hover:opacity-90"
        >
          <img src={appIconUrl} alt="PocketIon" className="h-7 w-7 rounded-lg" />
          <span className="font-mono text-[16px] font-medium tracking-[-0.01em] text-white">
            PocketIon
          </span>
        </button>

        {/* Desktop Nav */}
        <div className="hidden items-center gap-6 md:flex">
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
                      ? 'bg-obsidian-800 text-white'
                      : 'text-slate-400 hover:bg-obsidian-850 hover:text-slate-100'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          <div className="h-4 w-px bg-obsidian-700" />

          {/* Extensible Language Selector */}
          <div className="relative" ref={dropdownRef}>
            <button
              type="button"
              onClick={() => setLangOpen((v) => !v)}
              aria-label={t.nav.languageLabel}
              className="flex items-center gap-1.5 rounded-lg border border-obsidian-700 bg-obsidian-850 px-2.5 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-slate-600 hover:text-white"
            >
              <Globe className="h-3.5 w-3.5 text-slate-400" />
              <span>{currentLocaleMeta.label}</span>
              <ChevronDown className="h-3 w-3 text-slate-400" />
            </button>

            {langOpen && (
              <div className="absolute right-0 mt-2 w-36 overflow-hidden rounded-xl border border-obsidian-700 bg-obsidian-850 py-1 shadow-xl">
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
                        ? 'bg-blue-500/15 font-semibold text-blue-300'
                        : 'text-slate-300 hover:bg-obsidian-800 hover:text-white'
                    }`}
                  >
                    <span>{item.label}</span>
                    <span className="font-mono text-[11px] text-slate-500">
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
            className="rounded-lg border border-obsidian-700 bg-obsidian-850 px-3 py-1.5 text-xs font-medium text-slate-200 transition-colors hover:border-slate-500 hover:text-white"
          >
            {t.nav.github}
          </a>
        </div>

        {/* Mobile Menu Toggle */}
        <button
          type="button"
          onClick={() => setMobileOpen((v) => !v)}
          className="inline-flex items-center justify-center rounded-lg border border-obsidian-700 p-2 text-slate-300 md:hidden"
          aria-label="Menu"
        >
          {mobileOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
        </button>
      </div>

      {/* Mobile Dropdown */}
      {mobileOpen && (
        <div className="border-t border-obsidian-700 bg-obsidian-900 px-4 py-4 md:hidden">
          <div className="flex flex-col gap-1">
            {navItems.map((item) => (
              <button
                key={item.path}
                type="button"
                onClick={() => handleNav(item.path)}
                className={`rounded-lg px-3 py-2 text-left text-sm font-medium ${
                  currentPath === item.path
                    ? 'bg-obsidian-800 text-white'
                    : 'text-slate-300 hover:bg-obsidian-850'
                }`}
              >
                {item.label}
              </button>
            ))}
            <a
              href={SITE_LINKS.githubRepo}
              target="_blank"
              rel="noreferrer"
              className="rounded-lg px-3 py-2 text-sm font-medium text-slate-300 hover:bg-obsidian-850"
            >
              {t.nav.github}
            </a>
          </div>
          <div className="mt-3 flex flex-wrap gap-2 border-t border-obsidian-700 pt-3">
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
                    ? 'border-blue-500/60 bg-blue-500/15 text-blue-300'
                    : 'border-obsidian-700 bg-obsidian-850 text-slate-400'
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
