import { ArrowLeft, ExternalLink } from 'lucide-react';
import { BlogMarkdownView } from '../components/BlogMarkdownView';
import { SITE_LINKS } from '../config/links';
import { getBlogPostBody, getBlogPostBySlug, resolveBlogAsset } from '../data/blog';
import { useI18n } from '../i18n';

interface BlogPostPageProps {
  slug: string;
  onNavigate: (path: string) => void;
}

export function BlogPostPage({ slug, onNavigate }: BlogPostPageProps) {
  const { locale, t } = useI18n();
  const post = getBlogPostBySlug(slug);

  if (!post) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-24 text-center sm:px-6">
        <h1 className="text-2xl font-bold text-brand-ink">{t.blog.notFoundTitle}</h1>
        <p className="mt-3 text-sm text-brand-inkSec">{t.blog.notFoundDesc}</p>
        <button
          type="button"
          onClick={() => onNavigate('/blog')}
          className="linear-cta mt-6 inline-flex items-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold transition-all"
        >
          <ArrowLeft className="h-4 w-4" />
          <span>{t.blog.backToBlog}</span>
        </button>
      </div>
    );
  }

  const body = getBlogPostBody(post, locale);

  return (
    <article className="mx-auto max-w-[740px] px-4 pb-20 pt-10 sm:px-6 sm:pt-14">
      <button
        type="button"
        onClick={() => onNavigate('/blog')}
        className="mb-7 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-brand-inkMuted transition-colors hover:text-brand-ink"
      >
        <ArrowLeft className="h-4 w-4" />
        <span>{t.blog.backToBlog}</span>
      </button>

      {/* Article Header */}
      <header className="mb-10 border-b border-brand-border pb-8">
        <div className="mb-4 flex flex-wrap items-center gap-2.5 text-xs text-brand-inkMuted">
          {post.tags.map((tag, idx) => (
            <span
              key={tag}
              className={
                idx === 1
                  ? 'rounded-full bg-emerald-500/10 px-2.5 py-0.5 text-[11px] font-medium text-emerald-500 dark:text-emerald-400'
                  : 'rounded-full border border-brand-border bg-brand-elevated px-2.5 py-0.5 text-[11px] font-medium text-brand-ink'
              }
            >
              {tag}
            </span>
          ))}
          <span>{post.date}</span>
          <span>·</span>
          <span>{t.blog.readTime.replace('{min}', String(post.readMinutes))}</span>
        </div>

        <h1 className="text-3xl font-bold leading-[1.2] tracking-[-0.03em] text-brand-ink sm:text-[40px]">
          {post.title[locale]}
        </h1>

        <p className="mt-4 text-[17px] leading-relaxed text-brand-inkSec">
          {post.subtitle[locale]}
        </p>

        <div className="mt-5 text-[13px] text-brand-inkMuted">
          <strong className="font-semibold text-brand-ink">{post.author}</strong>
          <span className="mx-2 opacity-40">·</span>
          <span>Independent Open-Source Project</span>
        </div>
      </header>

      {/* Article Body */}
      <BlogMarkdownView
        content={body}
        resolveAsset={(src) => resolveBlogAsset(post, src)}
      />

      {/* Closing Open-Source Card */}
      <div className="brand-card-shadow mt-12 flex flex-wrap items-center justify-between gap-5 rounded-2xl border border-brand-border bg-brand-card p-6 sm:p-7">
        <div>
          <h3 className="text-[17px] font-semibold text-brand-ink">{t.blog.closingTitle}</h3>
          <p className="mt-1.5 text-sm text-brand-inkSec">{t.blog.closingDesc}</p>
        </div>
        <a
          href={SITE_LINKS.githubRepo}
          target="_blank"
          rel="noreferrer"
          className="linear-cta inline-flex items-center gap-2 rounded-xl px-4 py-2.5 text-[13.5px] font-semibold transition-all"
        >
          <span>{t.blog.viewOnGithub}</span>
          <ExternalLink className="h-4 w-4" />
        </a>
      </div>
    </article>
  );
}
