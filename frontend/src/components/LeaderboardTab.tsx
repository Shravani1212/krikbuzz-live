import { useAuth } from '../context/AuthContext';
import type { LastScoredOver } from '../hooks/useMatchSocket';
import type { LeaderboardEntry } from '../types';
import { PlayerAvatar } from './PlayerAvatar';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

interface LeaderboardTabProps {
  entries: LeaderboardEntry[];
  lastScoredOver: LastScoredOver | null;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
}

const AVATAR_COLORS = ['#1e6bff', '#ffc21a', '#ff7a1a', '#e11d8f', '#b8f32b', '#3b82f6'];

const ACCENT_RAMP = [
  'linear-gradient(90deg, #1e6bff, #b8f32b)',
  'linear-gradient(90deg, #ff7a1a, #ffc21a)',
  'linear-gradient(90deg, #e11d8f, #ff7a1a)',
  'linear-gradient(90deg, #1e6bff, #3b82f6)',
  'linear-gradient(90deg, #ffc21a, #b8f32b)',
  'linear-gradient(90deg, #ff3b3b, #e11d8f)',
];

function getMedal(rank: number): { label: string; style: string } | null {
  if (rank === 1) return { label: '1', style: 'bg-[#ffc21a] text-[#0a0f1f] shadow-soft' };
  if (rank === 2) return { label: '2', style: 'bg-[#64748b] text-white shadow-soft' };
  if (rank === 3) return { label: '3', style: 'bg-[#92400e] text-white shadow-soft' };
  return null;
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

  const maxPoints = Math.max(10, ...entries.map((e) => e.points));

  return (
    <div className="space-y-4">
      {lastScoredOver && (
        <div
          role="status"
          className="kb-card rounded-card border-[var(--accent-indigo)]/35 px-4 py-3 text-xs font-semibold text-fg"
        >
          Last scored: Innings {lastScoredOver.innings}, Over {lastScoredOver.over} —{' '}
          <span className="tabular-nums text-[var(--accent-magenta)] dark:text-[#fdba74]">
            {lastScoredOver.actualRuns} runs
          </span>{' '}
          ({lastScoredOver.actualBucket})
        </div>
      )}

      {entries.length === 0 ? (
        <EmptyState
          illustration="corner"
          title="Leaderboard is empty"
          description="Be the first to predict the next over and claim the #1 spot."
        />
      ) : (
        <div className="kb-card space-y-3 rounded-panel p-4 sm:p-5" role="list" aria-label="Fan leaderboard">
          {entries.map((entry, idx) => {
            const isMe = user?.id === entry.userId;
            const medal = getMedal(entry.rank);
            const barWidth =
              entry.points > 0 ? Math.max(8, Math.round((entry.points / maxPoints) * 100)) : 0;
            const barGradient = ACCENT_RAMP[idx % ACCENT_RAMP.length];

            return (
              <div
                key={entry.userId}
                role="listitem"
                style={
                  isMe
                    ? {
                        backgroundColor: 'var(--row-highlight)',
                        borderColor: 'var(--row-highlight-border)',
                      }
                    : undefined
                }
                className={`rounded-card border p-3.5 transition ${
                  isMe ? 'border-2' : 'border-line bg-cardSubtle/60'
                }`}
              >
                <div className="flex items-center justify-between gap-3">
                  <div className="flex min-w-0 items-center gap-3">
                    {medal ? (
                      <span
                        className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-xs font-extrabold tabular-nums ${medal.style}`}
                        aria-label={`Rank ${entry.rank} medal`}
                      >
                        {medal.label}
                      </span>
                    ) : (
                      <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-card text-xs font-bold tabular-nums text-muted border border-line">
                        {entry.rank}
                      </span>
                    )}
                    <PlayerAvatar
                      name={entry.name}
                      color={AVATAR_COLORS[idx % AVATAR_COLORS.length]}
                      role="none"
                      size={36}
                    />
                    <div className="min-w-0">
                      <p className="truncate text-sm font-bold text-fg">
                        {entry.name}
                        {isMe && (
                          <span className="ml-2 rounded bg-[#b8f32b] px-2 py-0.5 text-[10px] font-extrabold uppercase text-[#0a0f1f]">
                            You
                          </span>
                        )}
                      </p>
                      <p className="text-[11px] font-medium text-muted tabular-nums">
                        {entry.correct} exact · {entry.predictions} picks
                      </p>
                    </div>
                  </div>
                  <div className="shrink-0 text-right">
                    <span className="kb-display text-2xl tabular-nums text-fg">
                      {entry.points}
                    </span>
                    <span className="ml-1 text-[11px] font-semibold text-muted">pts</span>
                  </div>
                </div>

                {/* Horizontal accent-ramp progress bar */}
                <div className="mt-2.5 h-2.5 w-full overflow-hidden rounded-full bg-[var(--track-bg)]">
                  <div
                    className="h-full rounded-full transition-all duration-300"
                    style={{ width: `${barWidth}%`, background: barGradient }}
                  />
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
