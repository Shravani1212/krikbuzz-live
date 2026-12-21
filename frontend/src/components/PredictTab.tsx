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
  onOpenAuth: (mode: 'login' | 'signup') => void;
  onLeaderboardRefresh: () => void;
}

const BUCKETS: { value: PredictionBucket; label: string; hint: string }[] = [
  { value: '0-5', label: '0–5', hint: 'Tight over' },
  { value: '6-10', label: '6–10', hint: 'Steady over' },
  { value: '11+', label: '11+', hint: 'Big over' },
];

export function PredictTab({
  match,
  balls,
  lastScoredOver,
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
      return { innings: currentInnings, over: null as number | null, lockedReason: 'Innings finished — waiting for next innings.' };
    }

    for (let o = 0; o < oversLimit; o++) {
      if (!startedOvers.has(o)) {
        return { innings: currentInnings, over: o, lockedReason: null as string | null };
      }
    }
    return { innings: currentInnings, over: null as number | null, lockedReason: 'All overs in this innings have started.' };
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

  if (!match) return <LoadingSkeleton rows={3} />;

  return (
    <div className="space-y-5">
      <section className="rounded-2xl border border-emerald-800/60 bg-[#0E1A16] p-4 sm:p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold text-slate-50">Predict the Next Over</h2>
            <p className="mt-0.5 text-xs text-slate-300">
              10 pts exact bucket · 3 pts adjacent bucket · locks on the first delivery (including wides).
            </p>
          </div>
          {targetOverInfo.over !== null ? (
            <span className="rounded-full border border-amber-400/40 bg-amber-500/15 px-3 py-1 text-xs font-bold text-amber-300 tabular-nums">
              Inn {targetOverInfo.innings} · Over {targetOverInfo.over}
            </span>
          ) : (
            <span className="rounded-full border border-slate-600 bg-slate-800 px-3 py-1 text-xs font-bold text-slate-200">
              LOCKED
            </span>
          )}
        </div>

        {!user && (
          <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-emerald-700/50 bg-[#08120F] p-3.5 text-sm">
            <span className="text-slate-200">Sign in to lock your over predictions and earn points.</span>
            <button
              type="button"
              onClick={() => onOpenAuth('login')}
              className="rounded-lg bg-emerald-500 px-3.5 py-1.5 text-xs font-bold text-[#052e16] hover:bg-emerald-400"
            >
              Sign in
            </button>
          </div>
        )}

        {targetOverInfo.lockedReason && (
          <div className="mt-4 rounded-xl border border-slate-700 bg-slate-900/70 p-3.5 text-sm font-medium text-slate-200">
            🔒 {targetOverInfo.lockedReason}
          </div>
        )}

        {targetOverInfo.over !== null && (
          <div className="mt-4 grid grid-cols-3 gap-2.5 sm:gap-3">
            {BUCKETS.map((b) => {
              const chosen = existingForTarget?.bucket === b.value;
              const disabled = Boolean(existingForTarget) || submittingBucket !== null;
              return (
                <button
                  key={b.value}
                  type="button"
                  disabled={disabled}
                  onClick={() => handlePredict(b.value)}
                  className={`flex flex-col items-center justify-center rounded-xl border px-2 py-4 text-center transition ${
                    chosen
                      ? 'border-emerald-400 bg-emerald-500/25 text-emerald-200'
                      : 'border-emerald-800/80 bg-[#08120F] text-slate-100 hover:border-amber-400/70 hover:bg-amber-500/10'
                  } disabled:cursor-not-allowed disabled:opacity-60`}
                >
                  <span className="text-xl font-extrabold tabular-nums sm:text-2xl">{b.label}</span>
                  <span className="mt-1 text-[11px] font-medium text-slate-300">
                    {submittingBucket === b.value ? 'Saving...' : chosen ? 'Locked in' : b.hint}
                  </span>
                </button>
              );
            })}
          </div>
        )}

        {existingForTarget && (
          <p className="mt-3 text-xs font-medium text-emerald-300">
            🔒 Prediction locked: <strong className="text-white">{existingForTarget.bucket}</strong> for
            Innings {existingForTarget.innings}, Over {existingForTarget.over}.
          </p>
        )}

        {submitSuccess && (
          <p role="status" className="mt-3 text-xs font-medium text-emerald-300">
            {submitSuccess}
          </p>
        )}
        {submitError && (
          <div role="alert" className="mt-3 rounded-lg border border-red-500/40 bg-red-950/40 px-3 py-2 text-xs text-red-200">
            {submitError}
          </div>
        )}
      </section>

      <section aria-label="My prediction history" className="space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-bold uppercase tracking-wide text-slate-300">
            My Predictions (Game #{gameNumber})
          </h3>
          {token && (
            <button
              type="button"
              onClick={loadHistory}
              className="text-xs font-semibold text-emerald-400 hover:underline"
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
            title="No predictions yet"
            description="Pick a runs bucket above before the next over starts."
          />
        ) : (
          <ul className="space-y-2">
            {[...predictions].reverse().map((p) => {
              const badge =
                p.outcome === 'EXACT'
                  ? 'border-emerald-400/50 bg-emerald-500/20 text-emerald-200'
                  : p.outcome === 'ADJACENT'
                    ? 'border-amber-400/50 bg-amber-500/20 text-amber-200'
                    : p.outcome === 'MISS'
                      ? 'border-red-400/40 bg-red-950/40 text-red-200'
                      : 'border-slate-600 bg-slate-800/80 text-slate-200';
              return (
                <li
                  key={p.id}
                  className="flex items-center justify-between gap-3 rounded-xl border border-emerald-900/60 bg-[#0E1A16] px-4 py-3 text-sm"
                >
                  <div>
                    <p className="font-semibold text-slate-100 tabular-nums">
                      Innings {p.innings} · Over {p.over}
                    </p>
                    <p className="text-xs text-slate-300">
                      Predicted <strong className="text-amber-300">{p.bucket}</strong> runs
                    </p>
                  </div>
                  <span className={`shrink-0 whitespace-nowrap rounded-full border px-2.5 py-1 text-xs font-bold tabular-nums ${badge}`}>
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
