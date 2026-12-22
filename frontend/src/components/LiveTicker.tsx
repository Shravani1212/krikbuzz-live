import type { CSSProperties } from 'react';
import type { BallDto } from '../types';

function getTickerChip(ball: BallDto): {
  label: string;
  style: CSSProperties;
  aria: string;
} {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: '#d91f26', color: '#ffffff', borderColor: '#ff3b3b' },
      aria: 'Wicket',
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      aria: `Wide (${ball.totalRuns} runs)`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      aria: `No ball (${ball.totalRuns} runs)`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: '#cf157f', color: '#ffffff', borderColor: '#e11d8f' },
      aria: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: '#ff7a1a', color: '#0a0f1f', borderColor: '#ff9d52' },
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
      aria: 'Dot ball',
    };
  }
  return {
    label: String(ball.runsBatter),
    style: { backgroundColor: '#1e6bff', color: '#ffffff', borderColor: '#60a5fa' },
    aria: `${ball.runsBatter} ${ball.runsBatter === 1 ? 'run' : 'runs'}`,
  };
}

export function LiveTicker({
  balls,
  latestLiveSeq,
}: {
  balls: BallDto[];
  latestLiveSeq: number | null;
}) {
  const recent = balls.slice(-8);
  if (recent.length === 0) return null;

  return (
    <section
      aria-label="Recent deliveries ticker"
      className="w-full px-4 pt-2 md:px-6 lg:px-8"
    >
      <div className="kb-card flex w-full items-center gap-3 overflow-hidden rounded-card px-3.5 py-2">
        <span className="kb-display shrink-0 text-xs tracking-wider text-muted sm:text-sm">
          Last {recent.length}
        </span>
        <div
          className="flex min-w-0 flex-1 items-center gap-1.5 overflow-x-auto"
          role="list"
          aria-label="Last 8 deliveries"
        >
          {recent.map((ball) => {
            const chip = getTickerChip(ball);
            const isNewest = latestLiveSeq === ball.seq;
            return (
              <span
                key={ball.seq}
                role="listitem"
                aria-label={`Over ${ball.over}.${ball.ballInOver}: ${chip.aria}`}
                style={chip.style}
                className={`kb-display inline-flex h-7 min-w-[28px] shrink-0 items-center justify-center rounded-md border px-1.5 text-sm leading-none tabular-nums not-italic sm:h-7 sm:min-w-[30px] ${
                  isNewest ? 'kb-ticker-in' : ''
                }`}
              >
                {chip.label}
              </span>
            );
          })}
        </div>
      </div>
    </section>
  );
}
