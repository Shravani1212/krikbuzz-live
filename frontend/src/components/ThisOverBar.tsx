import type { CSSProperties } from 'react';
import type { BallDto } from '../types';
import { computeThisOver } from '../utils/matchStats';

function ballChipStyle(ball: BallDto): { label: string; style: CSSProperties; extraClass: string; aria: string } {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: '#d91f26', color: '#ffffff', borderColor: '#ff3b3b' },
      extraClass: 'shadow-glowRed',
      aria: 'Wicket',
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      extraClass: '',
      aria: `Wide (${ball.totalRuns} runs)`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      extraClass: '',
      aria: `No ball (${ball.totalRuns} runs)`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: '#cf157f', color: '#ffffff', borderColor: '#e11d8f' },
      extraClass: 'shadow-glowMagenta',
      aria: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: '#ff7a1a', color: '#0a0f1f', borderColor: '#ff9d52' },
      extraClass: 'shadow-glowOrange',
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
    style: { backgroundColor: '#1459e6', color: '#ffffff', borderColor: '#60a5fa' },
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
        <h2 className="kb-heading-slash kb-display text-base text-fg tabular-nums sm:text-lg">
          This Over · {summary.overNumber}
        </h2>
        <span className="kb-display text-sm tabular-nums text-muted">
          {summary.runs} {summary.runs === 1 ? 'run' : 'runs'} · {summary.wickets}{' '}
          {summary.wickets === 1 ? 'wkt' : 'wkts'}
        </span>
      </div>

      <div className="mt-2.5 flex flex-wrap items-center gap-2">
        <div className="flex items-center gap-1.5 sm:gap-2" role="list" aria-label="Legal deliveries in current over">
          {slots.map((ball, idx) => {
            if (!ball) {
              return (
                <span
                  key={`empty-${idx}`}
                  role="listitem"
                  aria-label="Upcoming legal ball"
                  className="flex h-8 w-8 items-center justify-center rounded-md border border-dashed border-line bg-cardSubtle/60 text-xs font-bold text-muted sm:h-9 sm:w-9"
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
                className={`kb-display flex h-8 w-8 items-center justify-center rounded-md border text-sm leading-none tabular-nums not-italic sm:h-9 sm:w-9 sm:text-base ${chip.extraClass}`}
              >
                {chip.label}
              </span>
            );
          })}
        </div>

        {summary.extras.length > 0 && (
          <div className="flex flex-wrap items-center gap-1.5 border-l border-line pl-2">
            <span className="kb-display text-[11px] text-muted">Ext</span>
            {summary.extras.map((extra) => {
              const chip = ballChipStyle(extra);
              return (
                <span
                  key={extra.seq}
                  aria-label={chip.aria}
                  style={chip.style}
                  className="kb-display inline-flex h-7 min-w-[28px] items-center justify-center rounded-md border px-2 text-xs leading-none tabular-nums not-italic"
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
