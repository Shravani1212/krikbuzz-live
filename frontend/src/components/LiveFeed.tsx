import { useEffect, useState, type CSSProperties } from 'react';
import type { BallDto } from '../types';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

interface LiveFeedProps {
  gameBalls: BallDto[];
  loading: boolean;
  error: string | null;
  latestLiveSeq: number | null;
  latestCommentary: string;
  onRetry: () => void;
}

export function getBallChipMeta(ball: BallDto): {
  label: string;
  style: CSSProperties;
  accentColor: string;
  extraClass: string;
  ariaLabel: string;
} {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: 'var(--accent-red-strong)', color: '#ffffff', borderColor: 'var(--accent-red)' },
      accentColor: 'var(--accent-red)',
      extraClass: '',
      ariaLabel: `Wicket${ball.wicketType ? `, ${ball.wicketType}` : ''}`,
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      accentColor: 'var(--accent-amber)',
      extraClass: '',
      ariaLabel: `Wide, ${ball.totalRuns} extra runs`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: 'var(--accent-amber)', color: '#ffffff', borderColor: 'var(--accent-amber)' },
      accentColor: 'var(--accent-amber)',
      extraClass: '',
      ariaLabel: `No ball, ${ball.totalRuns} total runs`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: 'var(--accent-green-strong)', color: '#ffffff', borderColor: 'var(--accent-green)' },
      accentColor: 'var(--accent-green)',
      extraClass: 'shadow-glowGreen',
      ariaLabel: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: 'var(--accent-teal-strong)', color: '#ffffff', borderColor: 'var(--accent-teal)' },
      accentColor: 'var(--accent-teal)',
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
      accentColor: 'var(--chip-dot-border)',
      extraClass: '',
      ariaLabel: 'Dot ball, 0 runs',
    };
  }
  return {
    label: String(ball.runsBatter),
    style: { backgroundColor: 'var(--accent-blue)', color: '#ffffff', borderColor: 'var(--accent-blue)' },
    accentColor: 'var(--accent-blue)',
    extraClass: '',
    ariaLabel: `${ball.runsBatter} ${ball.runsBatter === 1 ? 'run' : 'runs'}`,
  };
}

export function LiveFeed({
  gameBalls,
  loading,
  error,
  latestLiveSeq,
  latestCommentary,
  onRetry,
}: LiveFeedProps) {
  const [hidden, setHidden] = useState(() =>
    typeof document !== 'undefined' ? document.hidden : false
  );

  useEffect(() => {
    const onVis = () => setHidden(document.hidden);
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  if (loading) return <LoadingSkeleton rows={5} />;
  if (error) return <ErrorState message={error} onRetry={onRetry} />;
  if (gameBalls.length === 0) {
    return (
      <EmptyState
        illustration="stumps"
        title="No balls bowled yet"
        description="Stay right here — deliveries will appear live the instant the first ball is bowled."
      />
    );
  }

  const ordered = [...gameBalls].reverse();
  const overTotals = new Map<string, { runs: number; wickets: number }>();
  for (const b of gameBalls) {
    const key = `${b.innings}-${b.over}`;
    const prev = overTotals.get(key) ?? { runs: 0, wickets: 0 };
    overTotals.set(key, {
      runs: prev.runs + b.totalRuns,
      wickets: prev.wickets + (b.wicket ? 1 : 0),
    });
  }

  return (
    <div className="w-full min-w-0 space-y-3">
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {latestCommentary}
      </div>

      <ol className="w-full space-y-3" aria-label="Ball-by-ball commentary feed">
        {ordered.map((ball, idx) => {
          const chip = getBallChipMeta(ball);
          const isNew = latestLiveSeq === ball.seq;
          const isFour = ball.runsBatter === 4 && !ball.wicket;
          const isSix = ball.runsBatter === 6 && !ball.wicket;
          const prevBall = idx > 0 ? ordered[idx - 1] : null;
          const showOverDivider =
            !prevBall || prevBall.over !== ball.over || prevBall.innings !== ball.innings;
          const summary = overTotals.get(`${ball.innings}-${ball.over}`);

          const cardAnimation =
            isNew && !hidden
              ? ball.wicket
                ? 'animate-wicketFlash'
                : isSix
                  ? 'animate-ballIn animate-boundaryGlow'
                  : isFour
                    ? 'animate-ballIn animate-fourGlow'
                    : 'animate-ballIn'
              : '';

          return (
            <li key={ball.seq} className="w-full space-y-2.5">
              {showOverDivider && (
                <div className="flex items-center gap-3 py-1">
                  <span
                    className="h-px flex-1"
                    style={{ backgroundColor: 'var(--accent-indigo)', opacity: 0.45 }}
                    aria-hidden="true"
                  />
                  <div className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-[var(--accent-indigo)]/40 bg-card px-3 py-1 text-xs font-bold shadow-soft">
                    <span className="text-[var(--accent-indigo)] dark:text-[#7dd3fc] tabular-nums">
                      Over {ball.over}:
                    </span>
                    {summary && (
                      <span className="tabular-nums text-fg">
                        {summary.runs} {summary.runs === 1 ? 'run' : 'runs'}, {summary.wickets}{' '}
                        {summary.wickets === 1 ? 'wicket' : 'wickets'}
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
                style={{ borderLeftColor: chip.accentColor }}
                className={`kb-card flex w-full min-w-0 items-start gap-3.5 rounded-card border-l-4 p-3.5 sm:p-4 ${
                  ball.wicket ? 'bg-[var(--accent-red-soft)]/35' : ''
                } ${cardAnimation}`}
              >
                <div className="flex shrink-0 flex-col items-center gap-1">
                  <span
                    style={chip.style}
                    className={`flex h-9 w-9 items-center justify-center rounded-full border text-sm font-extrabold tabular-nums sm:h-10 sm:w-10 ${chip.extraClass} ${
                      isNew && !hidden ? 'kb-chip-pop' : ''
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
                    <p className="min-w-0 break-words text-sm font-bold text-fg">
                      {ball.bowler} to {ball.batter}
                    </p>
                    <span className="shrink-0 tabular-nums text-[11px] font-semibold text-muted">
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

                {(ball.wicket || isFour || isSix) && (
                  <div
                    className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl p-1 shadow-soft sm:h-12 sm:w-12"
                    style={{
                      background: ball.wicket
                        ? 'linear-gradient(135deg, #b91c1c 0%, #dc2626 100%)'
                        : isSix
                          ? 'linear-gradient(135deg, #377620 0%, #4d9f2f 100%)'
                          : 'linear-gradient(135deg, #0b7285 0%, #0e8fa6 100%)',
                    }}
                    aria-hidden="true"
                  >
                    <img
                      src={
                        ball.wicket
                          ? '/images/moment-wicket.svg'
                          : isSix
                            ? '/images/moment-six.svg'
                            : '/images/moment-four.svg'
                      }
                      alt=""
                      width={40}
                      height={40}
                      draggable={false}
                      className="h-full w-full select-none object-contain"
                    />
                  </div>
                )}
              </article>
            </li>
          );
        })}
      </ol>
    </div>
  );
}
