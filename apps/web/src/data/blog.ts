import { extractMarkdownLocale } from '../i18n';
import type { LocaleCode } from '../i18n/types';

export interface BlogPost {
  slug: string;
  folder: string;
  date: string;
  readMinutes: number;
  tags: string[];
  author: string;
  title: Record<LocaleCode, string>;
  subtitle: Record<LocaleCode, string>;
  cover?: string;
  rawBody: string;
  assets: Record<string, string>;
}

const markdownModules = import.meta.glob('@repo/docs/blog/*/index.md', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

const assetModules = import.meta.glob(
  '@repo/docs/blog/*/assets/*.{png,jpg,jpeg,webp,gif,mp4,webm,mov}',
  {
    query: '?url',
    import: 'default',
    eager: true,
  },
) as Record<string, string>;

const svgAssetModules = import.meta.glob('@repo/docs/blog/*/assets/*.svg', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

function stripQuotes(value: string): string {
  const trimmed = value.trim();
  if (
    (trimmed.startsWith('"') && trimmed.endsWith('"')) ||
    (trimmed.startsWith("'") && trimmed.endsWith("'"))
  ) {
    return trimmed.slice(1, -1);
  }
  return trimmed;
}

function parseFrontmatter(raw: string): {
  meta: Record<string, string>;
  body: string;
} {
  const normalized = raw.replace(/\r\n/g, '\n');
  const match = /^---\n([\s\S]*?)\n---\n?([\s\S]*)$/.exec(normalized);
  if (!match) {
    return { meta: {}, body: normalized };
  }

  const meta: Record<string, string> = {};
  for (const line of match[1].split('\n')) {
    const idx = line.indexOf(':');
    if (idx <= 0) continue;
    const key = line.slice(0, idx).trim();
    const val = stripQuotes(line.slice(idx + 1));
    meta[key] = val;
  }

  return { meta, body: match[2].trim() };
}

function extractFolderName(filePath: string): string {
  const match = /docs\/blog\/([^/]+)\//.exec(filePath);
  return match ? match[1] : filePath;
}

function svgToDataUrl(rawSvg: string): string {
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(rawSvg.trim())}`;
}

function registerAsset(
  map: Map<string, Record<string, string>>,
  assetPath: string,
  url: string,
) {
  const match = /docs\/blog\/([^/]+)\/assets\/(.+)$/.exec(assetPath);
  if (!match) return;
  const [, folder, filename] = match;
  const existing = map.get(folder) ?? {};
  existing[filename] = url;
  existing[`./assets/${filename}`] = url;
  existing[`assets/${filename}`] = url;
  map.set(folder, existing);
}

function buildAssetsByFolder(): Map<string, Record<string, string>> {
  const map = new Map<string, Record<string, string>>();
  for (const [assetPath, url] of Object.entries(assetModules)) {
    registerAsset(map, assetPath, url);
  }
  for (const [assetPath, rawSvg] of Object.entries(svgAssetModules)) {
    registerAsset(map, assetPath, svgToDataUrl(rawSvg));
  }
  return map;
}

const assetsByFolder = buildAssetsByFolder();

export const BLOG_POSTS: BlogPost[] = Object.entries(markdownModules)
  .map(([filePath, raw]) => {
    const folder = extractFolderName(filePath);
    const { meta, body } = parseFrontmatter(raw);
    const assets = assetsByFolder.get(folder) ?? {};
    const slug = meta.slug || folder.replace(/^\d{4}-\d{2}-\d{2}-/, '');
    const tags = (meta.tags ?? '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

    const enTitle = meta.title || slug;
    const zhTitle = meta.titleZh || enTitle;
    const enSubtitle = meta.subtitle || '';
    const zhSubtitle = meta.subtitleZh || enSubtitle;

    return {
      slug,
      folder,
      date: meta.date || '',
      readMinutes: Number.parseInt(meta.readMinutes || '5', 10) || 5,
      tags,
      author: meta.author || 'PocketIon',
      title: {
        en: enTitle,
        'zh-CN': zhTitle,
      },
      subtitle: {
        en: enSubtitle,
        'zh-CN': zhSubtitle,
      },
      cover: meta.cover ? assets[meta.cover] ?? meta.cover : undefined,
      rawBody: body,
      assets,
    };
  })
  .sort((a, b) => b.date.localeCompare(a.date));

export function getBlogPostBySlug(slug: string): BlogPost | undefined {
  return BLOG_POSTS.find((post) => post.slug === slug);
}

export function getBlogPostBody(post: BlogPost, locale: LocaleCode): string {
  return extractMarkdownLocale(post.rawBody, locale);
}

export function resolveBlogAsset(post: BlogPost, src: string): string {
  const clean = src.trim();
  if (/^https?:\/\//i.test(clean) || clean.startsWith('/')) {
    return clean;
  }
  return post.assets[clean] ?? post.assets[clean.replace(/^\.\//, '')] ?? clean;
}
