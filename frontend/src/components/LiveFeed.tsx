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
  cardBg?: string;
  extraClass: string;
  ariaLabel: string;
} {
  if (ball.wicket) {
    return {
      label: 'W',
      style: { backgroundColor: '#d91f26', color: '#ffffff', borderColor: '#ff3b3b' },
      accentColor: '#ff3b3b',
      cardBg: 'var(--tint-wicket)',
      extraClass: 'shadow-glowRed',
      ariaLabel: `Wicket${ball.wicketType ? `, ${ball.wicketType}` : ''}`,
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      accentColor: '#ffc21a',
      extraClass: '',
      ariaLabel: `Wide, ${ball.totalRuns} extra runs`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      style: { backgroundColor: '#ffc21a', color: '#0a0f1f', borderColor: '#ffc21a' },
      accentColor: '#ffc21a',
      extraClass: '',
      ariaLabel: `No ball, ${ball.totalRuns} total runs`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      style: { backgroundColor: '#cf157f', color: '#ffffff', borderColor: '#e11d8f' },
      accentColor: '#e11d8f',
      cardBg: 'var(--tint-six)',
      extraClass: 'shadow-glowMagenta',
      ariaLabel: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      style: { backgroundColor: '#ff7a1a', color: '#0a0f1f', borderColor: '#ff9d52' },
      accentColor: '#ff7a1a',
      cardBg: 'var(--tint-four)',
      extraClass: 'shadow-glowOrange',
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
    style: { backgroundColor: '#1e6bff', color: '#ffffff', borderColor: '#60a5fa' },
    accentColor: '#1e6bff',
    extraClass: '',
    ariaLabel: `${ball.runsBatter} ${ball.runsBatter === 1 ? 'run' : 'runs'}`,
  };
}

export function LiveFeed({
  gameBalls,
  loading,
  error,
  latestLiveSeq,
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

  const ordered = [...gameBalls].slice(-50).reverse();
  const hiddenCount = Math.max(0, gameBalls.length - 50);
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
      <ol className="w-full space-y-2.5" aria-label="Ball-by-ball commentary feed">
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
            <li key={ball.seq} className="w-full space-y-2">
              {showOverDivider && (
                <div className="flex items-center gap-3 py-1">
                  <span className="h-px flex-1 bg-line" aria-hidden="true" />
                  <h3 className="kb-heading-slash kb-display shrink-0 rounded-md border border-line bg-card px-3 py-1 text-sm text-fg">
                    Over {ball.over}
                    {summary && (
                      <span className="ml-2 text-xs text-muted">
                        {summary.runs} {summary.runs === 1 ? 'run' : 'runs'} · {summary.wickets}{' '}
                        {summary.wickets === 1 ? 'wkt' : 'wkts'}
                      </span>
                    )}
                  </h3>
                  <span className="h-px flex-1 bg-line" aria-hidden="true" />
                </div>
              )}

              <article
                style={{
                  borderLeftColor: chip.accentColor,
                  backgroundColor: chip.cardBg ?? undefined,
                }}
                className={`kb-card flex w-full min-w-0 items-start gap-3 rounded-card border-l-[5px] p-3.5 sm:p-4 ${cardAnimation}`}
              >
                <div className="flex shrink-0 flex-col items-center gap-1">
                  <span
                    style={chip.style}
                    className={`kb-display flex h-11 w-11 items-center justify-center rounded-lg border text-xl leading-none tabular-nums not-italic sm:h-12 sm:w-12 sm:text-2xl ${chip.extraClass} ${
                      isNew && !hidden ? 'kb-chip-pop' : ''
                    }`}
                    aria-label={chip.ariaLabel}
                  >
                    {chip.label}
                  </span>
                  <span className="kb-display tabular-nums text-xs text-muted">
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
                  <p className="mt-1 break-words text-sm leading-relaxed text-fg/85">
                    {ball.commentary ??
                      (ball.wicket
                        ? `Wicket! ${ball.batter} out (${ball.wicketType ?? 'out'}).`
                        : `${ball.totalRuns} ${ball.totalRuns === 1 ? 'run' : 'runs'} on the delivery.`)}
                  </p>
                </div>

                {(ball.wicket || isFour || isSix) && (
                  <div
                    className="flex h-11 w-11 shrink-0 items-center justify-center rounded-lg p-1 shadow-soft sm:h-12 sm:w-12"
                    style={{
                      background: ball.wicket
                        ? 'linear-gradient(135deg, #a31018 0%, #ff3b3b 100%)'
                        : isSix
                          ? 'linear-gradient(135deg, #9d1164 0%, #e11d8f 100%)'
                          : 'linear-gradient(135deg, #d95d04 0%, #ff7a1a 100%)',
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
      {hiddenCount > 0 && (
        <p className="text-center text-xs font-medium text-muted">
          Showing latest 50 of {gameBalls.length} deliveries for performance.
        </p>
      )}
    </div>
  );
}
