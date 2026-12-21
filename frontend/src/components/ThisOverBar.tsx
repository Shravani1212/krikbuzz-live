import type { CSSProperties } from 'react';
import type { BallDto } from '../types';
import { computeThisOver } from '../utils/matchStats';

function ballChipStyle(ball: BallDto): { label: string; style: CSSProperties; extraClass: string; aria: string } {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: 'var(--accent-red-strong)', color: '#ffffff', borderColor: 'var(--accent-red)' },
      extraClass: '',
      aria: 'Wicket',
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      extraClass: '',
      aria: `Wide (${ball.totalRuns} runs)`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      extraClass: '',
      aria: `No ball (${ball.totalRuns} runs)`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: 'var(--accent-green-strong)', color: '#ffffff', borderColor: 'var(--accent-green)' },
      extraClass: 'shadow-glowGreen',
      aria: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: 'var(--accent-teal-strong)', color: '#ffffff', borderColor: 'var(--accent-teal)' },
      extraClass: '',
      aria: 'Four runs',
    };
  }
  if (ball.runsBatter === 0) {
    return {
      label: '0',
      style: {
        backgroundColor: 'var(--chip-dot-bg)',
        color: 'var(--chip-dot-text)',
        borderColor: 'var(--chip-dot-border)',
      },
      extraClass: '',
      aria: 'Dot ball',
    };
  }
  return {
    label: String(ball.runsBatter),
    style: { backgroundColor: 'var(--accent-blue)', color: '#ffffff', borderColor: 'var(--accent-blue)' },
    extraClass: '',
    aria: `${ball.runsBatter} ${ball.runsBatter === 1 ? 'run' : 'runs'}`,
  };
}

export function ThisOverBar({ inningsBalls }: { inningsBalls: BallDto[] }) {
  const summary = computeThisOver(inningsBalls);
  const slots = Array.from({ length: 6 }).map((_, i) => summary.legalSlots[i] ?? null);

  return (
    <section
      aria-label={`This over: Over ${summary.overNumber}`}
      className="kb-card rounded-card p-3.5 sm:p-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-xs font-extrabold uppercase tracking-wider text-fg tabular-nums">
          This Over · Over {summary.overNumber}
        </span>
        <span className="text-xs font-bold tabular-nums text-muted">
          {summary.runs} {summary.runs === 1 ? 'run' : 'runs'} · {summary.wickets}{' '}
          {summary.wickets === 1 ? 'wkt' : 'wkts'}
        </span>
      </div>

      <div className="mt-2.5 flex flex-wrap items-center gap-2">
        {/* 6 legal ball slots */}
        <div className="flex items-center gap-1.5 sm:gap-2" role="list" aria-label="Legal deliveries in current over">
          {slots.map((ball, idx) => {
            if (!ball) {
              return (
                <span
                  key={`empty-${idx}`}
                  role="listitem"
                  aria-label="Upcoming legal ball"
                  className="flex h-8 w-8 items-center justify-center rounded-full border border-dashed border-line bg-cardSubtle/60 text-[11px] font-semibold text-muted sm:h-9 sm:w-9"
                >
                  ·
                </span>
              );
            }
            const chip = ballChipStyle(ball);
            return (
              <span
                key={ball.seq}
                role="listitem"
                aria-label={chip.aria}
                style={chip.style}
                className={`flex h-8 w-8 items-center justify-center rounded-full border text-xs font-extrabold tabular-nums sm:h-9 sm:w-9 ${chip.extraClass}`}
              >
                {chip.label}
              </span>
            );
          })}
        </div>

        {/* Extras shown beside the 6 slots (never filling a legal slot) */}
        {summary.extras.length > 0 && (
          <div className="flex flex-wrap items-center gap-1.5 border-l border-line pl-2">
            <span className="text-[10px] font-bold uppercase tracking-wider text-muted">
              Ext
            </span>
            {summary.extras.map((extra) => {
              const chip = ballChipStyle(extra);
              return (
                <span
                  key={extra.seq}
                  aria-label={chip.aria}
                  style={chip.style}
                  className="inline-flex h-7 min-w-[28px] items-center justify-center rounded-full border px-2 text-[11px] font-extrabold tabular-nums"
                >
                  {chip.label}
                </span>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
}
