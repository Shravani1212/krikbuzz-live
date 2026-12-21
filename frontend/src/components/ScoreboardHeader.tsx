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
  const battingTeam = currentInnings === 1 ? (match?.teamA ?? 'Team A') : (match?.teamB ?? 'Team B');
  const bowlingTeam = currentInnings === 1 ? (match?.teamB ?? 'Team B') : (match?.teamA ?? 'Team A');

  return (
    <section
      aria-label="Live scoreboard"
      className="sticky top-0 z-30 border-b border-emerald-800/60 bg-[#0B1512]/95 backdrop-blur-md"
    >
      {(status === 'reconnecting' || status === 'offline') && (
        <div
          role="status"
          className={`flex items-center justify-between gap-2 px-4 py-1.5 text-xs font-semibold ${
            status === 'offline'
              ? 'bg-red-900/70 text-red-100'
              : 'bg-amber-500/20 text-amber-200'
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
            className="rounded border border-current/40 px-2 py-0.5 text-[11px] hover:bg-white/10"
          >
            Retry
          </button>
        </div>
      )}

      <div className="mx-auto max-w-4xl px-4 py-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="min-w-0">
            <p className="truncate text-xs font-medium text-emerald-300">
              {match ? `${match.teamA} vs ${match.teamB}` : 'Loading match...'}
              {match ? ` · Innings ${currentInnings} · Game #${match.gameNumber}` : ''}
            </p>
          </div>
          <ConnectionPill status={status} />
        </div>

        <div className="mt-2 flex flex-wrap items-end justify-between gap-x-4 gap-y-2">
          <div className="flex items-baseline gap-2.5" aria-live="polite" aria-atomic="true">
            <span className="text-sm font-semibold uppercase tracking-wide text-slate-300">
              {battingTeam}
            </span>
            <span className="tabular-nums text-4xl font-extrabold tracking-tight text-white sm:text-5xl">
              {scoreboard.runs}/{scoreboard.wickets}
            </span>
            <span className="tabular-nums text-base font-semibold text-amber-400">
              ({scoreboard.overs} ov)
            </span>
          </div>

          <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs sm:text-sm">
            <div className="flex items-center gap-1.5">
              <span className="text-slate-400">CRR</span>
              <span className="tabular-nums font-bold text-emerald-300">
                {scoreboard.runRate.toFixed(2)}
              </span>
            </div>

            {currentInnings === 2 && scoreboard.target !== null && (
              <>
                <div className="flex items-center gap-1.5">
                  <span className="text-slate-400">Target</span>
                  <span className="tabular-nums font-bold text-amber-300">{scoreboard.target}</span>
                </div>
                <div className="flex items-center gap-1.5">
                  <span className="text-slate-400">RRR</span>
                  <span className="tabular-nums font-bold text-amber-300">
                    {scoreboard.requiredRunRate !== null
                      ? scoreboard.requiredRunRate.toFixed(2)
                      : '—'}
                  </span>
                </div>
              </>
            )}
          </div>
        </div>

        <div className="mt-2.5 flex flex-wrap items-center gap-x-5 gap-y-1 border-t border-emerald-900/60 pt-2 text-xs text-slate-200">
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="font-semibold text-emerald-400">BAT</span>
            <span className="truncate font-medium">
              {scoreboard.currentBatter ?? 'Waiting for first ball'}
            </span>
          </div>
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="font-semibold text-amber-400">BOWL</span>
            <span className="truncate font-medium">
              {scoreboard.currentBowler ?? bowlingTeam}
            </span>
          </div>
        </div>
      </div>
    </section>
  );
}
