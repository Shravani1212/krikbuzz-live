import { useState } from 'react';
import type { InningsSummaryDto } from '../types';

export function InningsSummaryCard({
  summaries,
  gameNumber,
}: {
  summaries: InningsSummaryDto[];
  gameNumber: number;
}) {
  const [collapsed, setCollapsed] = useState(false);

  const currentGameSummaries = summaries
    .filter((s) => s.gameNumber === gameNumber && s.highlights.length > 0)
    .sort((a, b) => b.innings - a.innings);

  if (currentGameSummaries.length === 0) return null;

  const latest = currentGameSummaries[0];

  return (
    <section
      aria-label={`Innings ${latest.innings} summary`}
      className="kb-card kb-fade-up w-full overflow-hidden rounded-card border-l-[5px] border-l-[#ffc21a] p-3.5 sm:p-4"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <h2 className="kb-heading-slash kb-display truncate text-base text-fg sm:text-lg">
            Innings {latest.innings} Summary
          </h2>
          <span className="shrink-0 rounded bg-[#ffc21a] px-1.5 py-0.5 text-[10px] font-extrabold uppercase tracking-wider text-[#0a0f1f]">
            {latest.source === 'ai' ? 'AI Highlights' : '3 Highlights'}
          </span>
        </div>
        <button
          type="button"
          onClick={() => setCollapsed((v) => !v)}
          aria-expanded={!collapsed}
          className="shrink-0 rounded-md border border-line bg-cardSubtle px-2.5 py-1 text-[11px] font-bold text-fg transition hover:border-lime"
        >
          {collapsed ? 'Show' : 'Hide'}
        </button>
      </div>

      {!collapsed && (
        <ol className="mt-3 space-y-2">
          {latest.highlights.map((text, idx) => (
            <li
              key={idx}
              className="flex items-start gap-2.5 rounded-lg border border-line bg-cardSubtle/70 px-3 py-2 text-xs leading-relaxed text-fg sm:text-sm"
            >
              <span
                className="kb-display flex h-6 w-6 shrink-0 items-center justify-center rounded bg-[#b8f32b] text-xs not-italic text-[#0a0f1f]"
                aria-hidden="true"
              >
                {idx + 1}
              </span>
              <span className="min-w-0 break-words">{text}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
