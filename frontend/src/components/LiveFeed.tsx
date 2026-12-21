import type { CSSProperties } from 'react';
import type { BallDto } from '../types';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

interface LiveFeedProps {
  balls: BallDto[];
  loading: boolean;
  error: string | null;
  latestLiveSeq: number | null;
  latestCommentary: string;
  onRetry: () => void;
}

function getChipMeta(ball: BallDto): {
  label: string;
  style: CSSProperties;
  extraClass: string;
  ariaLabel: string;
} {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: 'var(--accent-red-strong)', color: '#ffffff', borderColor: 'var(--accent-red)' },
      extraClass: '',
      ariaLabel: `Wicket${ball.wicketType ? `, ${ball.wicketType}` : ''}`,
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      extraClass: '',
      ariaLabel: `Wide, ${ball.totalRuns} extra runs`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      extraClass: '',
      ariaLabel: `No ball, ${ball.totalRuns} total runs`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: 'var(--accent-green-strong)', color: '#ffffff', borderColor: 'var(--accent-green)' },
      extraClass: 'shadow-glowGreen',
      ariaLabel: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: 'var(--accent-teal-strong)', color: '#ffffff', borderColor: 'var(--accent-teal)' },
      extraClass: '',
      ariaLabel: 'Four runs',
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
      ariaLabel: 'Dot ball, 0 runs',
    };
  }
  return {
    label: String(ball.runsBatter),
    style: { backgroundColor: 'var(--accent-blue)', color: '#ffffff', borderColor: 'var(--accent-blue)' },
    extraClass: '',
    ariaLabel: `${ball.runsBatter} ${ball.runsBatter === 1 ? 'run' : 'runs'}`,
  };
}

export function LiveFeed({
  balls,
  loading,
  error,
  latestLiveSeq,
  latestCommentary,
  onRetry,
}: LiveFeedProps) {
  if (loading) return <LoadingSkeleton rows={5} />;
  if (error) return <ErrorState message={error} onRetry={onRetry} />;
  if (balls.length === 0) {
    return (
      <EmptyState
        title="No balls bowled yet"
        description="Stay right here — deliveries will appear live the instant the first ball is bowled."
      />
    );
  }

  const ordered = [...balls].reverse();
  const overTotals = new Map<string, { runs: number; wickets: number }>();
  for (const b of balls) {
    const key = `${b.innings}-${b.over}`;
    const prev = overTotals.get(key) ?? { runs: 0, wickets: 0 };
    overTotals.set(key, {
      runs: prev.runs + b.totalRuns,
      wickets: prev.wickets + (b.wicket ? 1 : 0),
    });
  }

  return (
    <div className="space-y-3">
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {latestCommentary}
      </div>

      <ol className="space-y-3" aria-label="Ball-by-ball commentary feed">
        {ordered.map((ball, idx) => {
          const chip = getChipMeta(ball);
          const isNew = latestLiveSeq === ball.seq;
          const isFour = ball.runsBatter === 4 && !ball.wicket;
          const isSix = ball.runsBatter === 6 && !ball.wicket;
          const prevBall = idx > 0 ? ordered[idx - 1] : null;
          const showOverDivider =
            !prevBall || prevBall.over !== ball.over || prevBall.innings !== ball.innings;
          const summary = overTotals.get(`${ball.innings}-${ball.over}`);

          const cardAnimation = isNew
            ? ball.wicket
              ? 'animate-wicketFlash'
              : isSix
                ? 'animate-ballIn animate-boundaryGlow'
                : isFour
                  ? 'animate-ballIn animate-fourGlow'
                  : 'animate-ballIn'
            : '';

          const borderStyle: CSSProperties = ball.wicket
            ? { borderColor: 'var(--accent-red)' }
            : isSix
              ? { borderColor: 'var(--accent-green)' }
              : isFour
                ? { borderColor: 'var(--accent-teal)' }
                : {};

          return (
            <li key={ball.seq} className="space-y-2.5">
              {showOverDivider && (
                <div className="flex items-center gap-3 py-1">
                  <span
                    className="h-px flex-1"
                    style={{ backgroundColor: 'var(--accent-indigo)', opacity: 0.45 }}
                    aria-hidden="true"
                  />
                  <div className="inline-flex shrink-0 items-center gap-2 rounded-full border border-[var(--accent-indigo)]/40 bg-card px-3 py-1 text-xs font-bold shadow-soft">
                    <span className="text-[var(--accent-indigo)] dark:text-[#b8b4ff]">
                      Inn {ball.innings} · Over {ball.over}
                    </span>
                    {summary && (
                      <span className="tabular-nums text-muted">
                        {summary.runs} {summary.runs === 1 ? 'run' : 'runs'} · {summary.wickets} wkt
                      </span>
                    )}
                  </div>
                  <span
                    className="h-px flex-1"
                    style={{ backgroundColor: 'var(--accent-indigo)', opacity: 0.45 }}
                    aria-hidden="true"
                  />
                </div>
              )}

              <article
                style={borderStyle}
                className={`kb-card flex items-start gap-3.5 rounded-card p-4 ${cardAnimation}`}
              >
                <div className="flex shrink-0 flex-col items-center gap-1">
                  <span
                    style={chip.style}
                    className={`flex h-10 w-10 items-center justify-center rounded-full border text-sm font-extrabold tabular-nums ${chip.extraClass} ${
                      isNew ? 'kb-chip-pop' : ''
                    }`}
                    aria-label={chip.ariaLabel}
                  >
                    {chip.label}
                  </span>
                  <span className="tabular-nums text-[11px] font-semibold text-muted">
                    {ball.over}.{ball.ballInOver}
                  </span>
                </div>

                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <p className="text-sm font-bold text-fg">
                      {ball.bowler} to {ball.batter}
                    </p>
                    <span className="tabular-nums text-[11px] font-semibold text-muted">
                      #{ball.seq}
                    </span>
                  </div>
                  <p className="mt-1 break-words text-sm leading-relaxed text-muted">
                    {ball.commentary ??
                      (ball.wicket
                        ? `Wicket! ${ball.batter} out (${ball.wicketType ?? 'out'}).`
                        : `${ball.totalRuns} ${ball.totalRuns === 1 ? 'run' : 'runs'} on the delivery.`)}
                  </p>
                </div>
              </article>
            </li>
          );
        })}
      </ol>
    </div>
  );
}
