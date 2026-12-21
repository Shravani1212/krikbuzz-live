import type { DerivedScoreboard } from '../hooks/useMatchSocket';
import type { BallDto, ConnectionStatus, MatchDto } from '../types';
import { computeActiveBatters, computeCurrentBowlerFigures } from '../utils/matchStats';
import { Bat, CricketBall, TeamCrest } from './CricketAssets';
import { ConnectionPill } from './StatusStates';

interface ScoreboardHeaderProps {
  match: MatchDto | null;
  inningsBalls: BallDto[];
  scoreboard: DerivedScoreboard;
  status: ConnectionStatus;
  onRetry: () => void;
}

export function ScoreboardHeader({
  match,
  inningsBalls,
  scoreboard,
  status,
  onRetry,
}: ScoreboardHeaderProps) {
  const currentInnings = match?.currentInnings ?? 1;
  const oversLimit = match?.oversPerInnings ?? 20;
  const teamA = match?.teamA ?? 'Team A';
  const teamB = match?.teamB ?? 'Team B';
  const battingTeam = currentInnings === 1 ? teamA : teamB;

  const totalBallsInInnings = Math.max(1, oversLimit * 6);
  const overProgressPct = Math.min(100, Math.round((scoreboard.legalBalls / totalBallsInInnings) * 100));

  const maxRate = Math.max(12, scoreboard.runRate, scoreboard.requiredRunRate ?? 0);
  const crrWidthPct = Math.min(100, Math.max(6, Math.round((scoreboard.runRate / maxRate) * 100)));
  const rrrWidthPct =
    scoreboard.requiredRunRate !== null
      ? Math.min(100, Math.max(6, Math.round((scoreboard.requiredRunRate / maxRate) * 100)))
      : 0;

  const batters = computeActiveBatters(inningsBalls);
  const bowler = computeCurrentBowlerFigures(inningsBalls);

  return (
    <section
      aria-label="Live broadcast scoreboard"
      className="sticky top-0 z-30 w-full px-4 pt-2 md:px-6 lg:px-8"
    >
      {(status === 'reconnecting' || status === 'offline') && (
        <div
          role="status"
          className={`mb-2 flex items-center justify-between gap-2 rounded-2xl border px-4 py-1.5 text-xs font-semibold shadow-soft ${
            status === 'offline'
              ? 'border-[var(--accent-red)]/40 bg-[var(--accent-red-soft)] text-[var(--accent-red-text)]'
              : 'border-[var(--accent-amber)]/45 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
          }`}
        >
          <span className="truncate">
            {status === 'offline'
              ? 'You are offline. Waiting for connection...'
              : 'Reconnecting to live feed...'}
          </span>
          <button
            type="button"
            onClick={onRetry}
            className="shrink-0 rounded-lg border border-current/40 px-2.5 py-0.5 text-[11px] font-bold hover:bg-black/5 dark:hover:bg-white/10"
          >
            Retry
          </button>
        </div>
      )}

      <div className="kb-glass w-full overflow-hidden rounded-card border shadow-card">
        {/* Compact single-row mobile scoreboard (< 768px) */}
        <div
          className="flex items-center justify-between gap-2 px-3.5 py-2.5 md:hidden"
          aria-live="polite"
          aria-atomic="true"
        >
          <div className="flex min-w-0 items-baseline gap-2">
            <span
              key={`m-${scoreboard.runs}-${scoreboard.wickets}`}
              className="kb-score-pop tabular-nums text-2xl font-black tracking-tight text-fg"
            >
              {scoreboard.runs}/{scoreboard.wickets}
            </span>
            <span className="tabular-nums text-xs font-bold text-[var(--accent-indigo)] dark:text-[#b4b0ff]">
              {scoreboard.overs}/{oversLimit}
            </span>
            <span className="truncate text-[11px] font-semibold tabular-nums text-muted">
              CRR {scoreboard.runRate.toFixed(1)}
              {currentInnings === 2 && scoreboard.requiredRunRate !== null
                ? ` · RRR ${scoreboard.requiredRunRate.toFixed(1)}`
                : ''}
            </span>
          </div>
          <ConnectionPill status={status} />
        </div>

        {/* Full broadcast scoreboard (tablet & desktop >= 768px) */}
        <div className="relative hidden overflow-hidden md:block">
          {/* Panoramic stadium backdrop with high-contrast scrim */}
          <img
            src="/images/stadium-hero.jpg"
            alt=""
            aria-hidden="true"
            draggable={false}
            className="pointer-events-none absolute inset-0 h-full w-full scale-[1.06] select-none object-cover object-[50%_58%] opacity-30 dark:opacity-35 dark:brightness-90 dark:saturate-110"
          />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 bg-gradient-to-b from-white/75 via-white/60 to-white/90 dark:from-[#1e1a3c]/85 dark:via-[#1e1a3c]/68 dark:to-[#1e1a3c]/92"
          />
          <div className="relative z-10 flex items-center justify-between gap-2 border-b border-line/80 px-5 py-1.5">
            <div className="flex min-w-0 items-center gap-2 text-[11px] font-bold uppercase tracking-wider text-muted">
              <span className="truncate">
                Innings {currentInnings} · Game #{match?.gameNumber ?? 1} · {oversLimit} Overs
              </span>
            </div>
            <ConnectionPill status={status} />
          </div>

          <div className="relative z-10 px-5 py-3">
            <div className="grid grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] items-center gap-4">
              <div className="flex min-w-0 items-center gap-2.5">
                <TeamCrest name={teamA} variant="a" size={36} />
                <div className="min-w-0">
                  <p className="truncate text-sm font-extrabold text-fg">{teamA}</p>
                  {battingTeam === teamA && (
                    <p className="text-[10px] font-bold uppercase tracking-wider text-[var(--accent-indigo)] dark:text-[#b8b4ff]">
                      Batting
                    </p>
                  )}
                </div>
              </div>

              <div className="text-center" aria-live="polite" aria-atomic="true">
                <span
                  key={`d-${scoreboard.runs}-${scoreboard.wickets}`}
                  className="kb-score-pop tabular-nums text-4xl font-black tracking-tight text-fg lg:text-5xl"
                >
                  {scoreboard.runs}/{scoreboard.wickets}
                </span>
                <p className="tabular-nums text-xs font-bold text-[var(--accent-indigo)] dark:text-[#b4b0ff]">
                  {scoreboard.overs} / {oversLimit} ov
                </p>
              </div>

              <div className="flex min-w-0 items-center justify-end gap-2.5 text-right">
                <div className="min-w-0">
                  <p className="truncate text-sm font-extrabold text-fg">{teamB}</p>
                  {battingTeam === teamB && (
                    <p className="text-[10px] font-bold uppercase tracking-wider text-[var(--accent-teal-strong)] dark:text-[#5dd4e8]">
                      Batting
                    </p>
                  )}
                </div>
                <TeamCrest name={teamB} variant="b" size={36} />
              </div>
            </div>

            <div className="mt-2.5 grid grid-cols-2 gap-4">
              <div>
                <div className="mb-1 flex items-center justify-between text-[11px] font-semibold text-muted">
                  <span>Over progress</span>
                  <span className="tabular-nums text-fg">{overProgressPct}%</span>
                </div>
                <div
                  className="h-2 w-full overflow-hidden rounded-full bg-[var(--track-bg)]"
                  role="progressbar"
                  aria-label="Innings over progress"
                  aria-valuenow={overProgressPct}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <div
                    className="kb-bar-over h-full rounded-full transition-all duration-300"
                    style={{ width: `${Math.max(overProgressPct > 0 ? 4 : 0, overProgressPct)}%` }}
                  />
                </div>
              </div>

              <div>
                <div className="mb-1 flex items-center justify-between text-[11px] font-semibold text-muted">
                  <span>
                    CRR {scoreboard.runRate.toFixed(2)}
                    {currentInnings === 2 && scoreboard.target !== null
                      ? ` · Target ${scoreboard.target}`
                      : ''}
                  </span>
                  <span className="tabular-nums text-fg">
                    {currentInnings === 2 && scoreboard.requiredRunRate !== null
                      ? `RRR ${scoreboard.requiredRunRate.toFixed(2)}`
                      : `${scoreboard.legalBalls} balls`}
                  </span>
                </div>
                <div className="relative h-2 w-full overflow-hidden rounded-full bg-[var(--track-bg)]">
                  <div
                    className="kb-bar-rate h-full rounded-full transition-all duration-300"
                    style={{ width: `${scoreboard.runRate > 0 ? crrWidthPct : 0}%` }}
                  />
                  {currentInnings === 2 && scoreboard.requiredRunRate !== null && rrrWidthPct > 0 && (
                    <div
                      title={`Required rate: ${scoreboard.requiredRunRate.toFixed(2)}`}
                      className="absolute top-0 h-full w-1 rounded-full bg-[var(--accent-magenta)]"
                      style={{ left: `calc(${rrrWidthPct}% - 2px)` }}
                    />
                  )}
                </div>
              </div>
            </div>
          </div>

          <div className="relative z-10 flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-t border-line bg-cardSubtle/75 px-5 py-1.5 text-xs">
            <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
              <Bat size={18} className="shrink-0" />
              {batters.length === 0 ? (
                <span className="font-medium text-muted">Waiting for first ball</span>
              ) : (
                batters.map((b) => (
                  <span key={b.name} className="inline-flex items-baseline gap-1 whitespace-nowrap">
                    <span className="font-bold text-fg">
                      {b.name}
                      {b.onStrike ? '*' : ''}
                    </span>
                    <span className="tabular-nums font-semibold text-[var(--accent-indigo)] dark:text-[#c5c1ff]">
                      {b.runs}({b.balls})
                    </span>
                    <span className="tabular-nums text-muted">
                      SR {b.strikeRate.toFixed(1)}
                    </span>
                  </span>
                ))
              )}
            </div>

            <div className="flex min-w-0 items-center gap-1.5">
              <CricketBall size={14} className="shrink-0" />
              {bowler ? (
                <span className="whitespace-nowrap">
                  <span className="font-bold text-fg">{bowler.name}</span>{' '}
                  <span className="tabular-nums font-semibold text-[var(--accent-magenta)] dark:text-[#f0a3f4]">
                    {bowler.figures}
                  </span>
                </span>
              ) : (
                <span className="font-medium text-muted">—</span>
              )}
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
