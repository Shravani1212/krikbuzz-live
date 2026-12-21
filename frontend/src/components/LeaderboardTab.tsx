import { useAuth } from '../context/AuthContext';
import type { LastScoredOver } from '../hooks/useMatchSocket';
import type { LeaderboardEntry } from '../types';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

interface LeaderboardTabProps {
  entries: LeaderboardEntry[];
  lastScoredOver: LastScoredOver | null;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
}

export function LeaderboardTab({
  entries,
  lastScoredOver,
  loading,
  error,
  onRetry,
}: LeaderboardTabProps) {
  const { user } = useAuth();

  if (loading) return <LoadingSkeleton rows={5} />;
  if (error) return <ErrorState message={error} onRetry={onRetry} />;

  return (
    <div className="space-y-4">
      {lastScoredOver && (
        <div
          role="status"
          className="rounded-xl border border-amber-400/40 bg-amber-500/10 px-4 py-2.5 text-xs font-semibold text-amber-200"
        >
          Last scored: Innings {lastScoredOver.innings}, Over {lastScoredOver.over} —{' '}
          <span className="tabular-nums">{lastScoredOver.actualRuns} runs</span> ({lastScoredOver.actualBucket})
        </div>
      )}

      {entries.length === 0 ? (
        <EmptyState
          title="Leaderboard is empty"
          description="Be the first to predict the next over and claim the #1 spot."
        />
      ) : (
        <div className="overflow-x-auto rounded-2xl border border-emerald-800/60 bg-[#0E1A16]">
          <table className="w-full min-w-[320px] border-collapse text-left text-sm">
            <thead>
              <tr className="border-b border-emerald-900/70 bg-[#09130F] text-[11px] uppercase tracking-wider text-slate-300">
                <th scope="col" className="px-3 py-3 sm:px-4">Rank</th>
                <th scope="col" className="px-3 py-3 sm:px-4">Fan</th>
                <th scope="col" className="px-3 py-3 text-right sm:px-4">Pts</th>
                <th scope="col" className="px-3 py-3 text-right sm:px-4">Exact</th>
                <th scope="col" className="px-3 py-3 text-right sm:px-4">Picks</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-emerald-900/50">
              {entries.map((entry) => {
                const isMe = user?.id === entry.userId;
                return (
                  <tr
                    key={entry.userId}
                    className={
                      isMe
                        ? 'bg-emerald-500/20 font-semibold text-white'
                        : 'text-slate-200 hover:bg-emerald-950/40'
                    }
                  >
                    <td className="px-3 py-3 tabular-nums sm:px-4">
                      {entry.rank <= 3 ? (
                        <span className="inline-flex h-6 w-6 items-center justify-center rounded-full bg-amber-400/20 text-xs font-extrabold text-amber-300">
                          {entry.rank}
                        </span>
                      ) : (
                        <span className="text-slate-300">#{entry.rank}</span>
                      )}
                    </td>
                    <td className="max-w-[160px] truncate px-3 py-3 sm:px-4">
                      {entry.name}
                      {isMe && (
                        <span className="ml-2 rounded bg-emerald-500/30 px-1.5 py-0.5 text-[10px] font-bold uppercase text-emerald-200">
                          You
                        </span>
                      )}
                    </td>
                    <td className="px-3 py-3 text-right font-bold tabular-nums text-emerald-300 sm:px-4">
                      {entry.points}
                    </td>
                    <td className="px-3 py-3 text-right tabular-nums text-amber-300 sm:px-4">
                      {entry.correct}
                    </td>
                    <td className="px-3 py-3 text-right tabular-nums text-slate-300 sm:px-4">
                      {entry.predictions}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
