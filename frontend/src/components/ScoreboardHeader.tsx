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
      className="sticky top-0 z-30 mx-auto w-full max-w-4xl px-3 pt-2 sm:px-4"
    >
      {(status === 'reconnecting' || status === 'offline') && (
        <div
          role="status"
          className={`mb-2 flex items-center justify-between gap-2 rounded-2xl border px-4 py-2 text-xs font-semibold shadow-soft ${
            status === 'offline'
              ? 'border-[var(--accent-red)]/40 bg-[var(--accent-red-soft)] text-[var(--accent-red-text)]'
              : 'border-[var(--accent-amber)]/45 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
          }`}
        >
          <span>
            {status === 'offline'
              ? 'You are offline. Waiting for connection...'
              : 'Reconnecting to live feed...'}
          </span>
          <button
            type="button"
            onClick={onRetry}
            className="rounded-lg border border-current/40 px-2.5 py-0.5 text-[11px] font-bold hover:bg-black/5 dark:hover:bg-white/10"
          >
            Retry
          </button>
        </div>
      )}

      <div className="kb-glass overflow-hidden rounded-panel border shadow-card">
        {/* Top broadcast meta strip */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-3.5 py-2 sm:px-5">
          <div className="flex min-w-0 items-center gap-2 text-[11px] font-bold uppercase tracking-wider text-muted">
            <span className="truncate">
              Innings {currentInnings} · Game #{match?.gameNumber ?? 1}
            </span>
            <span className="hidden sm:inline" aria-hidden="true">·</span>
            <span className="hidden truncate sm:inline">{oversLimit} Overs</span>
          </div>
          <ConnectionPill status={status} />
        </div>

        {/* Center broadcast scoreboard: TeamCrest A — Score — TeamCrest B */}
        <div className="px-3.5 py-3 sm:px-5 sm:py-4">
          <div className="grid grid-cols-[1fr_auto_1fr] items-center gap-2 sm:gap-4">
            <div className="flex min-w-0 items-center gap-2 sm:gap-2.5">
              <TeamCrest name={teamA} variant="a" size={34} />
              <div className="min-w-0">
                <p className="truncate text-xs font-extrabold text-fg sm:text-sm">{teamA}</p>
                {battingTeam === teamA && (
                  <p className="text-[10px] font-bold uppercase tracking-wider text-[var(--accent-indigo)] dark:text-[#b8b4ff]">
                    Batting
                  </p>
                )}
              </div>
            </div>

            <div className="text-center" aria-live="polite" aria-atomic="true">
              <span
                key={`${scoreboard.runs}-${scoreboard.wickets}`}
                className="kb-score-pop tabular-nums text-3xl font-black tracking-tight text-fg sm:text-5xl"
              >
                {scoreboard.runs}/{scoreboard.wickets}
              </span>
              <p className="tabular-nums text-[11px] font-bold text-[var(--accent-indigo)] dark:text-[#b4b0ff] sm:text-sm">
                {scoreboard.overs} / {oversLimit} ov
              </p>
            </div>

            <div className="flex min-w-0 items-center justify-end gap-2 text-right sm:gap-2.5">
              <div className="min-w-0">
                <p className="truncate text-xs font-extrabold text-fg sm:text-sm">{teamB}</p>
                {battingTeam === teamB && (
                  <p className="text-[10px] font-bold uppercase tracking-wider text-[var(--accent-teal-strong)] dark:text-[#5dd4e8]">
                    Batting
                  </p>
                )}
              </div>
              <TeamCrest name={teamB} variant="b" size={34} />
            </div>
          </div>

          {/* Over progress and CRR vs RRR gradient bars */}
          <div className="mt-3 grid gap-2 sm:grid-cols-2 sm:gap-4">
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

        {/* Broadcast lower-third bar: active batters & current bowler figures */}
        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1.5 border-t border-line bg-cardSubtle/75 px-3.5 py-2 text-[11px] sm:px-5 sm:text-xs">
          <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
            <Bat size={15} className="shrink-0" />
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
                  <span className="hidden tabular-nums text-muted sm:inline">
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
    </section>
  );
}
