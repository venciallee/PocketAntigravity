import { ArrowRight } from 'lucide-react';
import { BLOG_POSTS } from '../data/blog';
import { useI18n } from '../i18n';

interface BlogIndexPageProps {
  onNavigate: (path: string) => void;
}

export function BlogIndexPage({ onNavigate }: BlogIndexPageProps) {
  const { locale, t } = useI18n();

  return (
    <div className="mx-auto max-w-4xl px-4 pb-16 pt-14 sm:px-6 sm:pt-20">
      {/* Header */}
      <div className="mb-12">
        <div className="inline-flex items-center rounded-full border border-brand-border bg-brand-card px-3 py-1 font-mono text-[11.5px] font-medium text-brand-inkSec">
          {t.blog.pill}
        </div>
        <h1 className="linear-headline mt-5 text-3xl font-bold tracking-[-0.03em] sm:text-5xl">
          {t.blog.title}
        </h1>
        <p className="mt-4 max-w-xl text-base leading-relaxed text-brand-inkSec">
          {t.blog.subtitle}
        </p>
      </div>

      {/* Post List */}
      <div className="space-y-5">
        {BLOG_POSTS.map((post) => (
          <article
            key={post.slug}
            onClick={() => onNavigate(`/blog/${post.slug}`)}
            className="brand-card-shadow group cursor-pointer rounded-2xl border border-brand-border bg-brand-card p-7 transition-all duration-200 hover:-translate-y-0.5 hover:border-brand-borderStrong sm:p-8"
          >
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

            <h2 className="text-xl font-bold tracking-[-0.02em] text-brand-ink sm:text-2xl">
              {post.title[locale]}
            </h2>

            <p className="mt-3 text-[15px] leading-relaxed text-brand-inkSec">
              {post.subtitle[locale]}
            </p>

            <div className="mt-5 inline-flex items-center gap-1.5 text-sm font-medium text-brand-ink transition-transform group-hover:translate-x-0.5">
              <span>{t.blog.readArticle}</span>
              <ArrowRight className="h-4 w-4" />
            </div>
          </article>
        ))}
      </div>

      {/* Upcoming Strip */}
      <div className="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-dashed border-brand-borderStrong bg-brand-subtle px-6 py-4 text-[13.5px] text-brand-inkMuted">
        <span>{t.blog.moreComingDesc}</span>
        <span className="font-mono text-xs text-brand-inkSec">{t.blog.moreComingTag}</span>
      </div>
    </div>
  );
}
