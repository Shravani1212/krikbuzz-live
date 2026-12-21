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

function getChipMeta(ball: BallDto): { label: string; className: string; ariaLabel: string } {
  if (ball.wicket) {
    return {
      label: 'W',
      className: 'bg-red-600 text-white border-red-400/70',
      ariaLabel: `Wicket${ball.wicketType ? `, ${ball.wicketType}` : ''}`,
    };
  }
  if (ball.extraType === 'WIDE') {
    return {
      label: 'Wd',
      className: 'bg-slate-600 text-slate-100 border-slate-400/60',
      ariaLabel: `Wide, ${ball.totalRuns} extra runs`,
    };
  }
  if (ball.extraType === 'NO_BALL') {
    return {
      label: 'Nb',
      className: 'bg-amber-600 text-slate-950 border-amber-300/70',
      ariaLabel: `No ball, ${ball.totalRuns} total runs`,
    };
  }
  if (ball.runsBatter === 6) {
    return {
      label: '6',
      className: 'bg-amber-400 text-[#1a1300] border-amber-200',
      ariaLabel: 'Six runs',
    };
  }
  if (ball.runsBatter === 4) {
    return {
      label: '4',
      className: 'bg-emerald-500 text-[#052e16] border-emerald-300',
      ariaLabel: 'Four runs',
    };
  }
  if (ball.runsBatter === 0) {
    return {
      label: '0',
      className: 'bg-slate-800 text-slate-200 border-slate-600',
      ariaLabel: 'Dot ball, 0 runs',
    };
  }
  return {
    label: String(ball.runsBatter),
    className: 'bg-emerald-900/80 text-emerald-100 border-emerald-600/60',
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

  // Group newest-first while preserving over dividers between overs/innings.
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
      {/* Screen-reader live region for latest commentary */}
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {latestCommentary}
      </div>

      <ol className="space-y-2.5" aria-label="Ball-by-ball commentary feed">
        {ordered.map((ball, idx) => {
          const chip = getChipMeta(ball);
          const isNew = latestLiveSeq === ball.seq;
          const isBoundary = ball.runsBatter === 4 || ball.runsBatter === 6;
          const prevBall = idx > 0 ? ordered[idx - 1] : null;
          const showOverDivider =
            !prevBall || prevBall.over !== ball.over || prevBall.innings !== ball.innings;
          const overKey = `${ball.innings}-${ball.over}`;
          const summary = overTotals.get(overKey);

          const cardAnimation = isNew
            ? ball.wicket
              ? 'animate-wicketFlash'
              : isBoundary
                ? 'animate-ballIn animate-boundaryGlow'
                : 'animate-ballIn'
            : '';

          const borderAccent = ball.wicket
            ? 'border-red-500/60'
            : isBoundary
              ? 'border-amber-400/50'
              : 'border-emerald-900/60';

          return (
            <li key={ball.seq} className="space-y-2.5">
              {showOverDivider && (
                <div className="flex items-center justify-between gap-2 rounded-lg border border-emerald-800/60 bg-[#0F1E19] px-3 py-1.5 text-xs font-semibold text-emerald-300">
                  <span>
                    Innings {ball.innings} · Over {ball.over}
                  </span>
                  {summary && (
                    <span className="tabular-nums text-amber-300">
                      {summary.runs} {summary.runs === 1 ? 'run' : 'runs'} · {summary.wickets} wkt
                    </span>
                  )}
                </div>
              )}

              <article
                className={`flex items-start gap-3 rounded-xl border bg-[#0E1A16] p-3.5 transition ${borderAccent} ${cardAnimation}`}
              >
                <div className="flex shrink-0 flex-col items-center gap-1">
                  <span
                    className={`flex h-10 w-10 items-center justify-center rounded-full border text-sm font-extrabold tabular-nums ${chip.className}`}
                    aria-label={chip.ariaLabel}
                  >
                    {chip.label}
                  </span>
                  <span className="tabular-nums text-[11px] font-medium text-slate-400">
                    {ball.over}.{ball.ballInOver}
                  </span>
                </div>

                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <p className="text-sm font-semibold text-slate-100">
                      {ball.bowler} to {ball.batter}
                    </p>
                    <span className="tabular-nums text-[11px] text-slate-400">#{ball.seq}</span>
                  </div>
                  <p className="mt-1 text-sm leading-relaxed text-slate-300">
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
