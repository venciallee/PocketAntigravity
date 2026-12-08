import { useEffect, useState } from 'react';
import { Footer } from './components/Footer';
import { SITE_LINKS } from './config/links';
import { Navbar } from './components/Navbar';
import { getBlogPostBySlug } from './data/blog';
import { I18nProvider, useI18n } from './i18n';
import { BlogIndexPage } from './pages/BlogIndexPage';
import { BlogPostPage } from './pages/BlogPostPage';
import { ChangelogPage } from './pages/ChangelogPage';
import { HomePage } from './pages/HomePage';
import { PrivacyPage } from './pages/PrivacyPage';
import { SupportPage } from './pages/SupportPage';
import { ThemeProvider } from './theme';

function normalizePath(pathname: string): string {
  const clean = pathname.replace(/\/+$/, '') || '/';
  if (
    clean === '/blog' ||
    clean.startsWith('/blog/') ||
    clean === '/changelog' ||
    clean === '/privacy' ||
    clean === '/support' ||
    clean === '/terms'
  ) {
    return clean;
  }
  return '/';
}

function AppShell() {
  const { locale, t } = useI18n();
  const [path, setPath] = useState<string>(() =>
    typeof window !== 'undefined' ? normalizePath(window.location.pathname) : '/',
  );

  const navigate = (nextPath: string) => {
    const normalized = normalizePath(nextPath);
    if (normalized !== path) {
      window.history.pushState({}, '', normalized);
      setPath(normalized);
    }
    if (normalized === '/terms') {
      requestAnimationFrame(() => {
        document.getElementById('terms')?.scrollIntoView({ behavior: 'smooth' });
      });
    } else {
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  };

  useEffect(() => {
    const onPopState = () => setPath(normalizePath(window.location.pathname));
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  useEffect(() => {
    let title = t.meta.siteTitle;
    let description = t.meta.siteDescription;
    let canonicalPath = '/';

    if (path === '/blog') {
      title = t.meta.blogTitle;
      description = t.meta.blogDescription;
      canonicalPath = '/blog';
    } else if (path.startsWith('/blog/')) {
      const slug = path.slice('/blog/'.length);
      const post = getBlogPostBySlug(slug);
      if (post) {
        title = `${post.title[locale]} — PocketIon`;
        description = post.subtitle[locale] || t.meta.blogDescription;
        canonicalPath = `/blog/${post.slug}`;
      } else {
        title = t.meta.blogTitle;
        description = t.meta.blogDescription;
        canonicalPath = '/blog';
      }
    } else if (path === '/changelog') {
      title = t.meta.changelogTitle;
      description = t.meta.changelogDescription;
      canonicalPath = '/changelog';
    } else if (path === '/privacy') {
      title = t.meta.privacyTitle;
      description = t.meta.privacyDescription;
      canonicalPath = '/privacy';
    } else if (path === '/support' || path === '/terms') {
      title = t.meta.supportTitle;
      description = t.meta.supportDescription;
      canonicalPath = '/support';
    }

    const canonicalUrl = `${SITE_LINKS.domain}${canonicalPath}`;
    document.title = title;

    const setMeta = (selector: string, content: string) => {
      const el = document.querySelector<HTMLMetaElement>(selector);
      if (el) el.setAttribute('content', content);
    };

    setMeta('meta[name="description"]', description);
    setMeta('meta[property="og:title"]', title);
    setMeta('meta[property="og:description"]', description);
    setMeta('meta[property="og:url"]', canonicalUrl);
    setMeta('meta[name="twitter:title"]', title);
    setMeta('meta[name="twitter:description"]', description);

    const canonicalEl = document.querySelector<HTMLLinkElement>('link[rel="canonical"]');
    if (canonicalEl) canonicalEl.setAttribute('href', canonicalUrl);
  }, [locale, path, t]);

  useEffect(() => {
    if (path === '/terms') {
      const timer = window.setTimeout(() => {
        document.getElementById('terms')?.scrollIntoView({ behavior: 'smooth' });
      }, 60);
      return () => window.clearTimeout(timer);
    }
    return undefined;
  }, [path]);

  const blogSlug = path.startsWith('/blog/') ? path.slice('/blog/'.length) : null;

  return (
    <div className="flex min-h-screen flex-col text-brand-ink">
      <Navbar currentPath={path} onNavigate={navigate} />
      <main className="flex-1">
        {path === '/blog' ? (
          <BlogIndexPage onNavigate={navigate} />
        ) : blogSlug ? (
          <BlogPostPage slug={blogSlug} onNavigate={navigate} />
        ) : path === '/changelog' ? (
          <ChangelogPage />
        ) : path === '/privacy' ? (
          <PrivacyPage />
        ) : path === '/support' || path === '/terms' ? (
          <SupportPage onNavigate={navigate} />
        ) : (
          <HomePage />
        )}
      </main>
      <Footer onNavigate={navigate} />
    </div>
  );
}

export default function App() {
  return (
    <ThemeProvider>
      <I18nProvider>
        <AppShell />
      </I18nProvider>
    </ThemeProvider>
  );
}
