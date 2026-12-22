import { useCallback, useEffect, useMemo, useState } from 'react';
import { api, ApiError } from '../api';
import { useAuth } from '../context/AuthContext';
import type { LastScoredOver } from '../hooks/useMatchSocket';
import type { BallDto, MatchDto, PredictionBucket, PredictionDto } from '../types';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

interface PredictTabProps {
  match: MatchDto | null;
  balls: BallDto[];
  lastScoredOver: LastScoredOver | null;
  loadError: string | null;
  onRetryMatch: () => void;
  onOpenAuth: (mode: 'login' | 'signup') => void;
  onLeaderboardRefresh: () => void;
}

const BUCKETS: {
  value: PredictionBucket;
  label: string;
  hint: string;
  text: string;
  gradient: string;
}[] = [
  {
    value: '0-5',
    label: '0–5',
    hint: 'Tight over',
    text: '#ffffff',
    gradient: 'linear-gradient(135deg, #1e6bff 0%, #0d47c4 100%)',
  },
  {
    value: '6-10',
    label: '6–10',
    hint: 'Steady over',
    text: '#0a0f1f',
    gradient: 'linear-gradient(135deg, #ff7a1a 0%, #ffc21a 100%)',
  },
  {
    value: '11+',
    label: '11+',
    hint: 'Big over',
    text: '#ffffff',
    gradient: 'linear-gradient(135deg, #be1277 0%, #e11d8f 100%)',
  },
];

export function PredictTab({
  match,
  balls,
  lastScoredOver,
  loadError,
  onRetryMatch,
  onOpenAuth,
  onLeaderboardRefresh,
}: PredictTabProps) {
  const { token, user } = useAuth();
  const [predictions, setPredictions] = useState<PredictionDto[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [submitSuccess, setSubmitSuccess] = useState<string | null>(null);
  const [submittingBucket, setSubmittingBucket] = useState<PredictionBucket | null>(null);

  const matchId = match?.id ?? 'demo';
  const currentInnings = match?.currentInnings ?? 1;
  const oversLimit = match?.oversPerInnings ?? 20;
  const gameNumber = match?.gameNumber ?? 1;

  const targetOverInfo = useMemo(() => {
    const inningsBalls = balls.filter((b) => b.innings === currentInnings);
    const startedOvers = new Set(inningsBalls.map((b) => b.over));
    const legalBalls = inningsBalls.filter((b) => b.legal).length;
    const wickets = inningsBalls.filter((b) => b.wicket).length;
    const inningsEnded = legalBalls >= oversLimit * 6 || wickets >= 10;

    if (!match || match.status === 'COMPLETED' || inningsEnded) {
      return {
        innings: currentInnings,
        over: null as number | null,
        lockedReason: 'Innings finished — waiting for next innings.',
      };
    }

    for (let o = 0; o < oversLimit; o++) {
      if (!startedOvers.has(o)) {
        return { innings: currentInnings, over: o, lockedReason: null as string | null };
      }
    }
    return {
      innings: currentInnings,
      over: null as number | null,
      lockedReason: 'All overs in this innings have started.',
    };
  }, [balls, currentInnings, match, oversLimit]);

  const existingForTarget = useMemo(() => {
    if (targetOverInfo.over === null) return null;
    return (
      predictions.find(
        (p) =>
          p.gameNumber === gameNumber &&
          p.innings === targetOverInfo.innings &&
          p.over === targetOverInfo.over
      ) ?? null
    );
  }, [predictions, gameNumber, targetOverInfo]);

  const loadHistory = useCallback(async () => {
    if (!token || !match) return;
    setLoading(true);
    setError(null);
    try {
      const res = await api.getMyPredictions(match.id, token);
      setPredictions(res.predictions);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load your predictions.');
    } finally {
      setLoading(false);
    }
  }, [token, match]);

  useEffect(() => {
    if (token && match) {
      loadHistory();
    } else {
      setPredictions([]);
    }
  }, [token, match?.id, gameNumber, lastScoredOver?.over, lastScoredOver?.innings, loadHistory]);

  const handlePredict = async (bucket: PredictionBucket) => {
    if (!token || !user) {
      onOpenAuth('login');
      return;
    }
    if (targetOverInfo.over === null) return;

    setSubmitError(null);
    setSubmitSuccess(null);
    setSubmittingBucket(bucket);
    try {
      const created = await api.createPrediction(
        matchId,
        targetOverInfo.innings,
        targetOverInfo.over,
        bucket,
        token
      );
      setPredictions((prev) => [created, ...prev.filter((p) => p.id !== created.id)]);
      setSubmitSuccess(`Locked in "${bucket}" for Innings ${created.innings}, Over ${created.over}.`);
      onLeaderboardRefresh();
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'OVER_LOCKED') {
          setSubmitError('Locked — that over has already started.');
        } else if (err.code === 'ALREADY_PREDICTED') {
          setSubmitError('You already predicted this over.');
          loadHistory();
        } else if (err.status === 401) {
          onOpenAuth('login');
        } else {
          setSubmitError(err.message);
        }
      } else {
        setSubmitError('Could not submit prediction. Please retry.');
      }
    } finally {
      setSubmittingBucket(null);
    }
  };

  if (!match) {
    if (loadError) {
      return <ErrorState message={loadError} onRetry={onRetryMatch} />;
    }
    return <LoadingSkeleton rows={3} />;
  }

  return (
    <div className="space-y-5">
      <section className="kb-card relative overflow-hidden rounded-panel p-5 sm:p-6">
        <div className="relative z-10 flex flex-wrap items-center justify-between gap-3">
          <div className="min-w-0 flex-1">
            <h2 className="kb-heading-slash kb-display text-xl text-fg sm:text-2xl">
              Predict the Next Over
            </h2>
            <p className="mt-0.5 text-xs text-muted">
              10 pts exact · 3 pts adjacent bucket · locks on the first delivery (including wides).
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-3">
            {targetOverInfo.over !== null ? (
              <span className="shrink-0 rounded-full border border-[var(--accent-indigo)]/35 bg-cardSubtle px-3 py-1 text-xs font-bold text-[var(--accent-indigo)] dark:text-[#7dd3fc] tabular-nums">
                Inn {targetOverInfo.innings} · Over {targetOverInfo.over}
              </span>
            ) : (
              <span className="shrink-0 rounded-full border border-line bg-cardSubtle px-3 py-1 text-xs font-bold text-muted">
                LOCKED
              </span>
            )}
            <div className="hidden h-16 w-16 overflow-hidden rounded-2xl border border-line bg-white shadow-soft sm:block dark:bg-[#e8f1fb]">
              <img
                src="/images/cricket-kit-3d.jpg"
                alt=""
                aria-hidden="true"
                draggable={false}
                className="h-full w-full scale-[1.08] select-none object-cover object-center"
              />
            </div>
          </div>
        </div>

        {!user && (
          <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-line bg-cardSubtle p-4 text-sm">
            <span className="font-medium text-fg">
              Sign in to lock your over predictions and earn points.
            </span>
            <button
              type="button"
              onClick={() => onOpenAuth('login')}
              className="kb-btn-primary rounded-xl px-4 py-2 text-xs font-bold"
            >
              Sign In
            </button>
          </div>
        )}

        {targetOverInfo.lockedReason && (
          <div className="mt-4 rounded-2xl border border-line bg-cardSubtle p-4 text-sm font-semibold text-muted">
            {targetOverInfo.lockedReason}
          </div>
        )}

        {targetOverInfo.over !== null && (
          <div className="relative z-10 mt-5 grid grid-cols-3 gap-2.5 sm:gap-4">
            {BUCKETS.map((b) => {
              const chosen = existingForTarget?.bucket === b.value;
              const disabled = Boolean(existingForTarget) || submittingBucket !== null;
              return (
                <button
                  key={b.value}
                  type="button"
                  disabled={disabled}
                  onClick={() => handlePredict(b.value)}
                  style={{ background: b.gradient, color: b.text }}
                  className={`flex flex-col items-center justify-center rounded-card px-2 py-5 text-center shadow-soft transition hover:-translate-y-0.5 hover:brightness-110 active:translate-y-0 disabled:cursor-not-allowed sm:py-6 ${
                    chosen
                      ? 'ring-4 ring-[var(--focus-ring)]/70 opacity-100'
                      : existingForTarget
                        ? 'opacity-45'
                        : 'opacity-100'
                  }`}
                >
                  <span className="kb-display text-3xl tabular-nums sm:text-4xl">{b.label}</span>
                  <span className="mt-1 text-[11px] font-bold opacity-95 sm:text-xs">
                    {submittingBucket === b.value ? 'Saving...' : chosen ? 'Locked in' : b.hint}
                  </span>
                </button>
              );
            })}
          </div>
        )}

        {existingForTarget && (
          <p className="mt-4 text-xs font-semibold text-[var(--accent-green-strong)] dark:text-[#b7eb9e]">
            Prediction locked: <strong>{existingForTarget.bucket}</strong> runs for Innings{' '}
            {existingForTarget.innings}, Over {existingForTarget.over}.
          </p>
        )}

        {submitSuccess && (
          <p role="status" className="mt-3 text-xs font-semibold text-[var(--accent-green-strong)] dark:text-[#b7eb9e]">
            {submitSuccess}
          </p>
        )}
        {submitError && (
          <div
            role="alert"
            className="mt-3 rounded-xl border border-[var(--accent-red)]/35 bg-[var(--accent-red-soft)] px-3.5 py-2.5 text-xs font-semibold text-[var(--accent-red-text)]"
          >
            {submitError}
          </div>
        )}
      </section>

      <section aria-label="My prediction history" className="space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="kb-heading-slash kb-display text-sm text-fg">
            My Predictions (Game #{gameNumber})
          </h3>
          {token && (
            <button
              type="button"
              onClick={loadHistory}
              className="text-xs font-bold text-[var(--accent-indigo)] dark:text-[#7dd3fc] hover:underline"
            >
              Refresh
            </button>
          )}
        </div>

        {!user ? (
          <EmptyState
            title="No history while signed out"
            description="Sign in to track your predictions and points for this match."
          />
        ) : loading ? (
          <LoadingSkeleton rows={3} />
        ) : error ? (
          <ErrorState message={error} onRetry={loadHistory} />
        ) : predictions.length === 0 ? (
          <EmptyState
            illustration="bat"
            title="No predictions yet"
            description="Pick a runs bucket above before the next over starts."
          />
        ) : (
          <ul className="space-y-2.5">
            {[...predictions].reverse().map((p) => {
              const badgeClass =
                p.outcome === 'EXACT'
                  ? 'bg-[var(--accent-green-strong)] text-white'
                  : p.outcome === 'ADJACENT'
                    ? 'bg-[#ffc21a] text-[#0a0f1f]'
                    : p.outcome === 'MISS'
                      ? 'bg-[var(--accent-red-soft)] text-[var(--accent-red-text)] border border-[var(--accent-red)]/30'
                      : 'bg-cardSubtle text-muted border border-line';
              return (
                <li
                  key={p.id}
                  className="kb-card flex items-center justify-between gap-3 rounded-card px-4 py-3.5 text-sm"
                >
                  <div>
                    <p className="font-bold text-fg tabular-nums">
                      Innings {p.innings} · Over {p.over}
                    </p>
                    <p className="text-xs text-muted">
                      Predicted <strong className="text-fg">{p.bucket}</strong> runs
                    </p>
                  </div>
                  <span
                    className={`shrink-0 whitespace-nowrap rounded-full px-3 py-1 text-xs font-bold tabular-nums ${badgeClass}`}
                  >
                    {p.outcome === 'PENDING' ? 'PENDING' : `${p.outcome} (+${p.points ?? 0})`}
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );
}
