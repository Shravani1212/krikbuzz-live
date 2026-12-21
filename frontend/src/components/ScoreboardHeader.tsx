import type { DerivedScoreboard } from '../hooks/useMatchSocket';
import type { ConnectionStatus, MatchDto } from '../types';
import { ConnectionPill } from './StatusStates';

interface ScoreboardHeaderProps {
  match: MatchDto | null;
  scoreboard: DerivedScoreboard;
  status: ConnectionStatus;
  onRetry: () => void;
}

export function ScoreboardHeader({ match, scoreboard, status, onRetry }: ScoreboardHeaderProps) {
  const currentInnings = match?.currentInnings ?? 1;
  const oversLimit = match?.oversPerInnings ?? 20;
  const battingTeam = currentInnings === 1 ? (match?.teamA ?? 'Team A') : (match?.teamB ?? 'Team B');
  const bowlingTeam = currentInnings === 1 ? (match?.teamB ?? 'Team B') : (match?.teamA ?? 'Team A');

  const totalBallsInInnings = Math.max(1, oversLimit * 6);
  const overProgressPct = Math.min(100, Math.round((scoreboard.legalBalls / totalBallsInInnings) * 100));

  const maxRate = Math.max(12, scoreboard.runRate, scoreboard.requiredRunRate ?? 0);
  const crrWidthPct = Math.min(100, Math.max(6, Math.round((scoreboard.runRate / maxRate) * 100)));
  const rrrWidthPct =
    scoreboard.requiredRunRate !== null
      ? Math.min(100, Math.max(6, Math.round((scoreboard.requiredRunRate / maxRate) * 100)))
      : 0;

  return (
    <section aria-label="Live scoreboard" className="sticky top-0 z-30 mx-auto w-full max-w-4xl px-3 pt-2 sm:px-4">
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

      <div className="kb-glass rounded-panel border p-4 shadow-card sm:p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="min-w-0 truncate text-xs font-bold uppercase tracking-wider text-muted">
            {match ? `${match.teamA} vs ${match.teamB}` : 'Loading match...'}
            {match ? ` · Inn ${currentInnings} · Game #${match.gameNumber}` : ''}
          </p>
          <ConnectionPill status={status} />
        </div>

        <div className="mt-2.5 flex flex-wrap items-end justify-between gap-x-4 gap-y-2">
          <div className="flex items-baseline gap-2.5" aria-live="polite" aria-atomic="true">
            <span className="text-xs font-bold uppercase tracking-wider text-muted sm:text-sm">
              {battingTeam}
            </span>
            <span
              key={`${scoreboard.runs}-${scoreboard.wickets}`}
              className="kb-score-pop tabular-nums text-4xl font-extrabold tracking-tight text-fg sm:text-5xl"
            >
              {scoreboard.runs}/{scoreboard.wickets}
            </span>
            <span className="tabular-nums text-sm font-bold text-[var(--accent-indigo)] dark:text-[#b4b0ff] sm:text-base">
              ({scoreboard.overs} / {oversLimit} ov)
            </span>
          </div>

          <div className="flex flex-wrap items-center gap-2 text-xs sm:text-sm">
            <span className="rounded-full bg-cardSubtle px-3 py-1 font-bold text-fg tabular-nums">
              CRR <span className="text-[var(--accent-teal-strong)] dark:text-[#5dd4e8]">{scoreboard.runRate.toFixed(2)}</span>
            </span>
            {currentInnings === 2 && scoreboard.target !== null && (
              <>
                <span className="rounded-full bg-cardSubtle px-3 py-1 font-bold text-fg tabular-nums">
                  Target <span className="text-[var(--accent-magenta)] dark:text-[#e68beb]">{scoreboard.target}</span>
                </span>
                <span className="rounded-full bg-cardSubtle px-3 py-1 font-bold text-fg tabular-nums">
                  RRR{' '}
                  <span className="text-[var(--accent-purple)] dark:text-[#c7b3ff]">
                    {scoreboard.requiredRunRate !== null ? scoreboard.requiredRunRate.toFixed(2) : '—'}
                  </span>
                </span>
              </>
            )}
          </div>
        </div>

        {/* Horizontal gradient progress bars matching the visual language */}
        <div className="mt-3.5 grid gap-2 sm:grid-cols-2 sm:gap-3">
          <div>
            <div className="mb-1 flex items-center justify-between text-[11px] font-semibold text-muted">
              <span>Over progress</span>
              <span className="tabular-nums text-fg">{overProgressPct}%</span>
            </div>
            <div className="h-2.5 w-full overflow-hidden rounded-full bg-[var(--track-bg)]" role="progressbar" aria-label="Innings over progress" aria-valuenow={overProgressPct} aria-valuemin={0} aria-valuemax={100}>
              <div
                className="kb-bar-over h-full rounded-full transition-all duration-300"
                style={{ width: `${Math.max(overProgressPct > 0 ? 4 : 0, overProgressPct)}%` }}
              />
            </div>
          </div>

          <div>
            <div className="mb-1 flex items-center justify-between text-[11px] font-semibold text-muted">
              <span>
                Run rate{currentInnings === 2 && scoreboard.requiredRunRate !== null ? ' vs Required' : ''}
              </span>
              <span className="tabular-nums text-fg">
                {scoreboard.runRate.toFixed(2)}
                {currentInnings === 2 && scoreboard.requiredRunRate !== null
                  ? ` / ${scoreboard.requiredRunRate.toFixed(2)}`
                  : ''}
              </span>
            </div>
            <div className="relative h-2.5 w-full overflow-hidden rounded-full bg-[var(--track-bg)]">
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

        <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1.5 border-t border-line pt-2.5 text-xs">
          <div className="flex min-w-0 items-center gap-1.5">
            <span className="rounded-md bg-[var(--accent-indigo)]/15 px-1.5 py-0.5 text-[10px] font-extrabold uppercase text-[var(--accent-indigo)] dark:text-[#b8b4ff]">
              BAT
            </span>
            <span className="truncate font-semibold text-fg">
              {scoreboard.currentBatter ?? 'Waiting for first ball'}
            </span>
          </div>
          <div className="flex min-w-0 items-center gap-1.5">
            <span className="rounded-md bg-[var(--accent-magenta)]/15 px-1.5 py-0.5 text-[10px] font-extrabold uppercase text-[var(--accent-magenta)] dark:text-[#f0a3f4]">
              BOWL
            </span>
            <span className="truncate font-semibold text-fg">
              {scoreboard.currentBowler ?? bowlingTeam}
            </span>
          </div>
        </div>
      </div>
    </section>
  );
}
