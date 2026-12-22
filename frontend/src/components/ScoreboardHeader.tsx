import type { DerivedScoreboard } from '../hooks/useMatchSocket';
import type { BallDto, ConnectionStatus, MatchDto } from '../types';
import { computeActiveBatters, computeCurrentBowlerFigures } from '../utils/matchStats';
import { formatOfflineTime } from '../utils/offlineSnapshot';
import { TeamCrest } from './CricketAssets';
import { PlayerAvatar } from './PlayerAvatar';
import { ConnectionPill } from './StatusStates';

interface ScoreboardHeaderProps {
  match: MatchDto | null;
  inningsBalls: BallDto[];
  scoreboard: DerivedScoreboard;
  status: ConnectionStatus;
  lastUpdatedAt: number | null;
  onRetry: () => void;
}

export function ScoreboardHeader({
  match,
  inningsBalls,
  scoreboard,
  status,
  lastUpdatedAt,
  onRetry,
}: ScoreboardHeaderProps) {
  const currentInnings = match?.currentInnings ?? 1;
  const oversLimit = match?.oversPerInnings ?? 20;
  const teamA = match?.teamA ?? 'Royal Hawks';
  const teamB = match?.teamB ?? 'Storm Riders';
  const battingTeam = currentInnings === 1 ? teamA : teamB;
  const battingTeamKey: 'a' | 'b' = currentInnings === 1 ? 'a' : 'b';
  const bowlingTeamKey: 'a' | 'b' = currentInnings === 1 ? 'b' : 'a';

  const totalBallsInInnings = Math.max(1, oversLimit * 6);
  const overProgressPct = Math.min(100, Math.round((scoreboard.legalBalls / totalBallsInInnings) * 100));

  const maxRate = Math.max(12, scoreboard.runRate, scoreboard.requiredRunRate ?? 0);
  const crrWidthPct = Math.min(100, Math.max(scoreboard.runRate > 0 ? 6 : 0, Math.round((scoreboard.runRate / maxRate) * 100)));
  const rrrWidthPct =
    scoreboard.requiredRunRate !== null
      ? Math.min(100, Math.max(6, Math.round((scoreboard.requiredRunRate / maxRate) * 100)))
      : 0;

  const batters = computeActiveBatters(inningsBalls);
  const bowler = computeCurrentBowlerFigures(inningsBalls);

  const liveBadge =
    status === 'live' ? (
      <span className="inline-flex shrink-0 items-center gap-1.5 rounded bg-[#b8f32b] px-2 py-0.5 text-[11px] font-extrabold uppercase tracking-wider text-[#0a0f1f]">
        <span className="h-2 w-2 rounded-full bg-[#0a0f1f] animate-pulse" aria-hidden="true" />
        LIVE
      </span>
    ) : (
      <ConnectionPill status={status} />
    );

  return (
    <section
      aria-label="Live broadcast scoreboard"
      className="sticky top-0 z-30 w-full px-4 pt-2 md:px-6 lg:px-8"
    >
      {(status === 'reconnecting' || status === 'offline') && (
        <div
          role="status"
          className={`mb-2 flex items-center justify-between gap-2 rounded-card border px-4 py-1.5 text-xs font-semibold shadow-soft ${
            status === 'offline'
              ? 'border-[#ff3b3b]/50 bg-[var(--accent-red-soft)] text-[var(--accent-red-text)]'
              : 'border-[#ffc21a]/50 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
          }`}
        >
          <span className="truncate">
            {status === 'offline'
              ? lastUpdatedAt
                ? `Offline, showing last update at ${formatOfflineTime(lastUpdatedAt)}`
                : 'You are offline. Waiting for connection...'
              : 'Reconnecting to live feed...'}
          </span>
          <button
            type="button"
            onClick={onRetry}
            className="shrink-0 rounded-md border border-current/40 px-2.5 py-0.5 text-[11px] font-bold hover:bg-black/10"
          >
            Retry
          </button>
        </div>
      )}

      {/* Broadcast Panel — pure CSS floodlight gradient (zero blocking image) */}
      <div
        className="kb-glass w-full overflow-hidden rounded-panel border shadow-card"
        style={{
          backgroundImage:
            'radial-gradient(ellipse 40% 80% at 8% 0%, var(--flood-left), transparent 70%), radial-gradient(ellipse 38% 80% at 92% 0%, var(--flood-right), transparent 70%)',
        }}
      >
        {/* Main broadcast row */}
        <div className="px-3 pt-2.5 pb-2 md:px-5 md:pt-3 md:pb-2.5">
          {/* MOBILE (< 768px): compact single hero preserving >= 56px score numerals */}
          <div className="md:hidden">
            <div className="flex items-center justify-between gap-2">
              <div className="flex min-w-0 items-center gap-1.5">
                <span className="h-4 w-1.5 shrink-0 rounded-sm bg-[#1e6bff]" aria-hidden="true" />
                <span className="kb-display truncate text-base text-fg">{teamA}</span>
              </div>
              {liveBadge}
              <div className="flex min-w-0 items-center gap-1.5">
                <span className="kb-display truncate text-base text-fg">{teamB}</span>
                <span className="h-4 w-1.5 shrink-0 rounded-sm bg-[#ffc21a]" aria-hidden="true" />
              </div>
            </div>

            <div className="mt-1.5 flex items-center justify-center">
              <div className="kb-skew rounded-lg border-2 border-[#b8f32b] bg-[#0a0f1f] px-5 py-1 shadow-soft">
                <span
                  key={`m-${scoreboard.runs}-${scoreboard.wickets}`}
                  className="kb-unskew kb-display kb-score-pop tabular-nums text-[56px] leading-none text-[#f4f7ff]"
                >
                  {scoreboard.runs}/{scoreboard.wickets}
                </span>
              </div>
            </div>

            <div className="mt-2 flex flex-wrap items-center justify-center gap-1.5 text-[11px] font-bold tabular-nums">
              <span className="rounded bg-cardSubtle px-2 py-0.5 text-fg border border-line">
                OV {scoreboard.overs}/{oversLimit}
              </span>
              <span className="rounded bg-cardSubtle px-2 py-0.5 text-fg border border-line">
                CRR {scoreboard.runRate.toFixed(2)}
              </span>
              {currentInnings === 2 && scoreboard.target !== null && (
                <span className="rounded bg-[#ffc21a] px-2 py-0.5 text-[#0a0f1f]">
                  TGT {scoreboard.target}
                </span>
              )}
              {currentInnings === 2 && scoreboard.requiredRunRate !== null && (
                <span className="rounded bg-[#cf157f] px-2 py-0.5 text-white">
                  RRR {scoreboard.requiredRunRate.toFixed(2)}
                </span>
              )}
            </div>

            {(batters.length > 0 || bowler) && (
              <div className="mt-2 flex items-center justify-between gap-2 border-t border-line pt-2 text-[11px]">
                <div className="flex min-w-0 items-center gap-1.5">
                  {batters[0] && (
                    <>
                      <PlayerAvatar
                        name={batters[0].name}
                        team={battingTeamKey}
                        role="bat"
                        striker={batters[0].onStrike}
                        size={28}
                      />
                      <span className="truncate font-bold text-fg">
                        {batters[0].name}{' '}
                        <span className="tabular-nums text-[var(--accent-indigo)]">
                          {batters[0].runs}({batters[0].balls})
                        </span>
                      </span>
                    </>
                  )}
                </div>
                <div className="flex min-w-0 items-center gap-1.5">
                  {bowler && (
                    <>
                      <span className="truncate font-bold tabular-nums text-[var(--accent-magenta)]">
                        {bowler.figures}
                      </span>
                      <PlayerAvatar
                        name={bowler.name}
                        team={bowlingTeamKey}
                        role="ball"
                        size={28}
                      />
                    </>
                  )}
                </div>
              </div>
            )}
          </div>

          {/* DESKTOP & TABLET (>= 768px): full team-color blocks + skewed >= 72px hero score */}
          <div className="hidden md:block">
            <div className="grid grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] items-stretch gap-3 lg:gap-5">
              {/* Team A color block */}
              <div className="flex min-w-0 items-center gap-3 overflow-hidden rounded-xl border border-line bg-cardSubtle/75 pr-3">
                <div className="flex h-full w-2.5 shrink-0 bg-[#1e6bff]" aria-hidden="true" />
                <TeamCrest name={teamA} variant="a" size={42} />
                <div className="min-w-0 py-2">
                  <p className="kb-display truncate text-xl text-fg lg:text-2xl">{teamA}</p>
                  {battingTeam === teamA && (
                    <span className="inline-block rounded bg-[#1e6bff] px-1.5 py-0.5 text-[10px] font-extrabold uppercase tracking-wider text-white">
                      Batting
                    </span>
                  )}
                </div>
              </div>

              {/* Central skewed score panel with pulsing lime LIVE pill */}
              <div className="flex flex-col items-center justify-center">
                <div className="kb-skew relative rounded-xl border-2 border-[#b8f32b] bg-[#0a0f1f] px-6 py-1.5 shadow-card lg:px-8">
                  <div className="kb-unskew flex flex-col items-center">
                    <div className="mb-0.5 flex items-center gap-2">
                      {liveBadge}
                      <span className="kb-display text-xs tracking-widest text-[#8fa0c9]">
                        INN {currentInnings}
                      </span>
                    </div>
                    <span
                      key={`d-${scoreboard.runs}-${scoreboard.wickets}`}
                      className="kb-display kb-score-pop tabular-nums text-[72px] leading-[0.9] text-[#f4f7ff] lg:text-[82px]"
                    >
                      {scoreboard.runs}/{scoreboard.wickets}
                    </span>
                  </div>
                </div>
              </div>

              {/* Team B color block */}
              <div className="flex min-w-0 items-center justify-end gap-3 overflow-hidden rounded-xl border border-line bg-cardSubtle/75 pl-3 text-right">
                <div className="min-w-0 py-2">
                  <p className="kb-display truncate text-xl text-fg lg:text-2xl">{teamB}</p>
                  {battingTeam === teamB && (
                    <span className="inline-block rounded bg-[#ffc21a] px-1.5 py-0.5 text-[10px] font-extrabold uppercase tracking-wider text-[#0a0f1f]">
                      Batting
                    </span>
                  )}
                </div>
                <TeamCrest name={teamB} variant="b" size={42} />
                <div className="flex h-full w-2.5 shrink-0 bg-[#ffc21a]" aria-hidden="true" />
              </div>
            </div>

            {/* Stat chips row: Overs, CRR, Target, RRR */}
            <div className="mt-2.5 flex flex-wrap items-center justify-center gap-2 text-xs font-bold tabular-nums">
              <span className="rounded-md border border-line bg-cardSubtle px-2.5 py-1 text-fg">
                OV <strong className="kb-display text-sm">{scoreboard.overs}/{oversLimit}</strong>
              </span>
              <span className="rounded-md border border-line bg-cardSubtle px-2.5 py-1 text-fg">
                CRR <strong className="kb-display text-sm">{scoreboard.runRate.toFixed(2)}</strong>
              </span>
              {currentInnings === 2 && scoreboard.target !== null && (
                <span className="rounded-md bg-[#ffc21a] px-2.5 py-1 text-[#0a0f1f]">
                  TARGET <strong className="kb-display text-sm">{scoreboard.target}</strong>
                </span>
              )}
              {currentInnings === 2 && scoreboard.requiredRunRate !== null && (
                <span className="rounded-md bg-[#cf157f] px-2.5 py-1 text-white">
                  RRR <strong className="kb-display text-sm">{scoreboard.requiredRunRate.toFixed(2)}</strong>
                </span>
              )}
              <span className="rounded-md border border-line bg-cardSubtle px-2.5 py-1 text-muted">
                {scoreboard.legalBalls} balls
              </span>
            </div>

            {/* Thick gradient progress bars with glowing end caps */}
            <div className="mt-2.5 grid grid-cols-2 gap-4">
              <div>
                <div className="mb-1 flex items-center justify-between text-[11px] font-bold uppercase tracking-wider text-muted">
                  <span>Over Progress</span>
                  <span className="tabular-nums text-fg">{overProgressPct}%</span>
                </div>
                <div
                  className="relative h-3 w-full overflow-hidden rounded-full bg-[var(--track-bg)]"
                  role="progressbar"
                  aria-label="Innings over progress"
                  aria-valuenow={overProgressPct}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <div
                    className="kb-bar-over relative h-full rounded-full transition-all duration-300"
                    style={{ width: `${overProgressPct > 0 ? Math.max(4, overProgressPct) : 0}%` }}
                  >
                    {overProgressPct > 0 && (
                      <span
                        aria-hidden="true"
                        className="kb-bar-cap absolute right-0 top-1/2 h-3 w-3 -translate-y-1/2 rounded-full bg-[#b8f32b]"
                      />
                    )}
                  </div>
                </div>
              </div>

              <div>
                <div className="mb-1 flex items-center justify-between text-[11px] font-bold uppercase tracking-wider text-muted">
                  <span>Run Rate</span>
                  <span className="tabular-nums text-fg">
                    {currentInnings === 2 && scoreboard.requiredRunRate !== null
                      ? `CRR vs RRR ${scoreboard.requiredRunRate.toFixed(2)}`
                      : `${scoreboard.runRate.toFixed(2)} / ov`}
                  </span>
                </div>
                <div
                  className="relative h-3 w-full overflow-hidden rounded-full bg-[var(--track-bg)]"
                  role="progressbar"
                  aria-label="Current run rate relative to scale"
                  aria-valuenow={crrWidthPct}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <div
                    className="kb-bar-rate relative h-full rounded-full transition-all duration-300"
                    style={{ width: `${crrWidthPct}%` }}
                  >
                    {crrWidthPct > 0 && (
                      <span
                        aria-hidden="true"
                        className="kb-bar-cap-hot absolute right-0 top-1/2 h-3 w-3 -translate-y-1/2 rounded-full bg-[#e11d8f]"
                      />
                    )}
                  </div>
                  {currentInnings === 2 && scoreboard.requiredRunRate !== null && rrrWidthPct > 0 && (
                    <div
                      title={`Required rate: ${scoreboard.requiredRunRate.toFixed(2)}`}
                      className="absolute top-0 h-full w-1 bg-[#ffc21a]"
                      style={{ left: `calc(${rrrWidthPct}% - 2px)` }}
                    />
                  )}
                </div>
              </div>
            </div>
          </div>
        </div>

        {/* Lower-third bar with diagonal edge (tablet & desktop) */}
        <div className="hidden border-t border-line bg-cardSubtle/60 md:flex md:items-center md:justify-between">
          <div className="kb-diagonal-bar flex min-w-0 flex-wrap items-center gap-x-5 gap-y-1.5 bg-[#0a0f1f] py-2 pl-5 pr-9 text-xs text-[#f4f7ff]">
            {batters.length === 0 ? (
              <span className="font-medium text-[#8fa0c9]">Waiting for first ball</span>
            ) : (
              batters.map((b) => (
                <span key={b.name} className="inline-flex items-center gap-2 whitespace-nowrap">
                  <PlayerAvatar
                    name={b.name}
                    team={battingTeamKey}
                    role="bat"
                    striker={b.onStrike}
                    size={32}
                  />
                  <span className="inline-flex items-baseline gap-1.5">
                    <span className="kb-display text-sm text-[#f4f7ff]">
                      {b.name}
                      {b.onStrike ? <span className="text-[#b8f32b]">*</span> : ''}
                    </span>
                    <span className="tabular-nums font-bold text-[#b8f32b]">
                      {b.runs}({b.balls})
                    </span>
                    <span className="tabular-nums text-[11px] text-[#8fa0c9]">
                      SR {b.strikeRate.toFixed(1)}
                    </span>
                  </span>
                </span>
              ))
            )}
          </div>

          <div className="flex min-w-0 items-center gap-2.5 px-5 py-2 text-xs">
            {bowler ? (
              <span className="inline-flex items-center gap-2 whitespace-nowrap">
                <PlayerAvatar
                  name={bowler.name}
                  team={bowlingTeamKey}
                  role="ball"
                  size={32}
                />
                <span>
                  <span className="kb-display text-sm text-fg">{bowler.name}</span>{' '}
                  <span className="tabular-nums font-extrabold text-[var(--accent-magenta)]">
                    {bowler.figures}
                  </span>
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
