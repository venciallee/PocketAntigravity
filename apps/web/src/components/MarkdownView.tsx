import React from 'react';

function renderInline(text: string): React.ReactNode[] {
  const normalized = text.replace(/<br\s*\/?>/gi, '\n');
  const lines = normalized.split('\n');

  return lines.map((line, lineIdx) => {
    const tokens: React.ReactNode[] = [];
    const pattern =
      /(\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)|\*\*([^*]+)\*\*|`([^`]+)`|(https?:\/\/[^\s<>()]+))/g;
    let lastIndex = 0;
    let match: RegExpExecArray | null;

    while ((match = pattern.exec(line)) !== null) {
      if (match.index > lastIndex) {
        tokens.push(line.slice(lastIndex, match.index));
      }
      if (match[2] && match[3]) {
        tokens.push(
          <a
            key={`${lineIdx}-${match.index}`}
            href={match[3]}
            target="_blank"
            rel="noreferrer"
            className="text-blue-400 underline decoration-blue-400/40 underline-offset-2 transition-colors hover:text-blue-300"
          >
            {match[2]}
          </a>,
        );
      } else if (match[4]) {
        tokens.push(
          <strong key={`${lineIdx}-${match.index}`} className="font-semibold text-slate-100">
            {match[4]}
          </strong>,
        );
      } else if (match[5]) {
        tokens.push(
          <code
            key={`${lineIdx}-${match.index}`}
            className="rounded bg-obsidian-800 px-1.5 py-0.5 font-mono text-[12px] text-blue-300"
          >
            {match[5]}
          </code>,
        );
      } else if (match[6]) {
        tokens.push(
          <a
            key={`${lineIdx}-${match.index}`}
            href={match[6]}
            target="_blank"
            rel="noreferrer"
            className="break-all text-blue-400 underline decoration-blue-400/40 underline-offset-2 transition-colors hover:text-blue-300"
          >
            {match[6]}
          </a>,
        );
      }
      lastIndex = match.index + match[0].length;
    }

    if (lastIndex < line.length) {
      tokens.push(line.slice(lastIndex));
    }

    return (
      <React.Fragment key={lineIdx}>
        {lineIdx > 0 && <br />}
        {tokens}
      </React.Fragment>
    );
  });
}

function splitTableRow(row: string): string[] {
  return row
    .trim()
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map((cell) => cell.trim());
}

export function MarkdownView({ content }: { content: string }) {
  const lines = content.replace(/\r\n/g, '\n').split('\n');
  const blocks: React.ReactNode[] = [];
  let i = 0;

  while (i < lines.length) {
    const line = lines[i];
    const trimmed = line.trim();

    if (!trimmed || /^---+$/.test(trimmed)) {
      i += 1;
      continue;
    }

    // Headings
    const headingMatch = /^(#{1,3})\s+(.+)$/.exec(trimmed);
    if (headingMatch) {
      const level = headingMatch[1].length;
      const text = headingMatch[2];
      if (level === 1) {
        blocks.push(
          <h2 key={i} className="mt-6 text-xl font-bold tracking-tight text-white first:mt-0">
            {renderInline(text)}
          </h2>,
        );
      } else if (level === 2) {
        blocks.push(
          <h3
            key={i}
            className="mt-8 border-t border-obsidian-700/70 pt-6 text-lg font-semibold text-white first:mt-0 first:border-t-0 first:pt-0"
          >
            {renderInline(text)}
          </h3>,
        );
      } else {
        blocks.push(
          <h4 key={i} className="mt-5 text-sm font-semibold text-blue-300">
            {renderInline(text)}
          </h4>,
        );
      }
      i += 1;
      continue;
    }

    // GFM Tables
    if (
      trimmed.startsWith('|') &&
      i + 1 < lines.length &&
      /^\|[\s:|-]+\|$/.test(lines[i + 1].trim())
    ) {
      const headers = splitTableRow(trimmed);
      i += 2;
      const rows: string[][] = [];
      while (i < lines.length && lines[i].trim().startsWith('|')) {
        rows.push(splitTableRow(lines[i]));
        i += 1;
      }
      blocks.push(
        <div
          key={`table-${i}`}
          className="my-5 overflow-x-auto rounded-xl border border-obsidian-700 bg-obsidian-850"
        >
          <table className="w-full border-collapse text-left text-xs sm:text-sm">
            <thead>
              <tr className="border-b border-obsidian-700 bg-obsidian-800/70 text-slate-200">
                {headers.map((h, idx) => (
                  <th key={idx} className="px-4 py-3 font-semibold">
                    {renderInline(h)}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-obsidian-700/70 text-slate-300">
              {rows.map((row, rIdx) => (
                <tr key={rIdx}>
                  {row.map((cell, cIdx) => (
                    <td key={cIdx} className="px-4 py-3 align-top leading-relaxed">
                      {renderInline(cell)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>,
      );
      continue;
    }

    // Unordered list
    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^[-*]\s+/, ''));
        i += 1;
      }
      blocks.push(
        <ul key={`ul-${i}`} className="my-3 space-y-2.5 text-sm leading-relaxed text-slate-300">
          {items.map((item, idx) => (
            <li key={idx} className="flex gap-2.5">
              <span className="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-blue-400" />
              <span>{renderInline(item)}</span>
            </li>
          ))}
        </ul>,
      );
      continue;
    }

    // Ordered list
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^\d+\.\s+/, ''));
        i += 1;
      }
      blocks.push(
        <ol key={`ol-${i}`} className="my-3 space-y-2.5 text-sm leading-relaxed text-slate-300">
          {items.map((item, idx) => (
            <li key={idx} className="flex gap-2.5">
              <span className="font-mono text-xs font-semibold text-blue-400">{idx + 1}.</span>
              <span>{renderInline(item)}</span>
            </li>
          ))}
        </ol>,
      );
      continue;
    }

    // Paragraph (collect consecutive text lines)
    const paraLines: string[] = [];
    while (
      i < lines.length &&
      lines[i].trim() &&
      !/^#{1,3}\s+/.test(lines[i].trim()) &&
      !/^[-*]\s+/.test(lines[i].trim()) &&
      !/^\d+\.\s+/.test(lines[i].trim()) &&
      !/^---+$/.test(lines[i].trim()) &&
      !lines[i].trim().startsWith('|')
    ) {
      paraLines.push(lines[i].trim());
      i += 1;
    }

    blocks.push(
      <p key={`p-${i}`} className="my-3 text-sm leading-relaxed text-slate-300">
        {renderInline(paraLines.join('\n'))}
      </p>,
    );
  }

  return <div className="space-y-1">{blocks}</div>;
}
