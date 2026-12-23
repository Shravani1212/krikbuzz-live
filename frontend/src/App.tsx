import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { AmbientStadiumVideo } from './components/AmbientStadiumVideo';
import { AskChatbotWidget } from './components/AskChatbotWidget';
import { AuthModal } from './components/AuthModal';
import { ChatTab } from './components/ChatTab';
import { CricketBall, PitchGraphic } from './components/CricketAssets';
import { HeroVideoBanner } from './components/HeroVideoBanner';
import { InningsSummaryCard } from './components/InningsSummaryCard';
import { LeaderboardTab } from './components/LeaderboardTab';
import { getBallChipMeta, LiveFeed } from './components/LiveFeed';
import { LiveTicker } from './components/LiveTicker';
import { MatchCharts } from './components/MatchCharts';
import { MomentOverlay, type MomentEvent } from './components/MomentOverlay';
import { PredictTab } from './components/PredictTab';
import { ScoreboardHeader } from './components/ScoreboardHeader';
import { ConnectionPill } from './components/StatusStates';
import { ThemeToggle } from './components/ThemeToggle';
import { ThisOverBar } from './components/ThisOverBar';
import { DEFAULT_MATCH_ID } from './config';
import { useAuth } from './context/AuthContext';
import { useMatchSocket } from './hooks/useMatchSocket';
import { useWicketAlerts } from './hooks/useWicketAlerts';
import type { MatchTab } from './types';
import {
  bindAudioUnlock,
  loadSfxEnabled,
  saveSfxEnabled,
} from './utils/momentSounds';

const TABS: { id: MatchTab; label: string }[] = [
  { id: 'live', label: 'Live' },
  { id: 'predict', label: 'Predict' },
  { id: 'leaderboard', label: 'Leaderboard' },
  { id: 'chat', label: 'Chat' },
];

export function App() {
  const { user, logout } = useAuth();
  const [activeTab, setActiveTab] = useState<MatchTab>('live');
  const [authModal, setAuthModal] = useState<'login' | 'signup' | null>(null);
  const [showMobilePitch, setShowMobilePitch] = useState(false);
  const [sfxEnabled, setSfxEnabled] = useState<boolean>(() => loadSfxEnabled());
  const [liveAnnouncement, setLiveAnnouncement] = useState<string>('');
  const lastAnnouncedAtRef = useRef<number>(0);
  const pendingAnnouncementRef = useRef<string | null>(null);
  const announceTimerRef = useRef<number | null>(null);
  const [hidden, setHidden] = useState(() =>
    typeof document !== 'undefined' ? document.hidden : false
  );

  useEffect(() => {
    bindAudioUnlock();
  }, []);

  const toggleSfx = () => {
    setSfxEnabled((prev) => {
      const next = !prev;
      saveSfxEnabled(next);
      return next;
    });
  };

  useEffect(() => {
    const onVis = () => setHidden(document.hidden);
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  const {
    match,
    balls,
    scoreboard,
    leaderboard,
    lastScoredOver,
    summaries,
    chatMessages,
    status,
    loading,
    error,
    wakingUp,
    wakingElapsedSec,
    latestLiveSeq,
    latestCommentary,
    lastUpdatedAt,
    retry,
    refreshLeaderboard,
    appendChatMessage,
  } = useMatchSocket(DEFAULT_MATCH_ID);

  const currentInnings = match?.currentInnings ?? 1;
  const battingTeamName =
    currentInnings === 1
      ? (match?.teamA ?? 'Royal Hawks')
      : (match?.teamB ?? 'Storm Riders');
  const wicketAlerts = useWicketAlerts({
    balls,
    latestLiveSeq,
    battingTeam: battingTeamName,
    runs: scoreboard.runs,
    wickets: scoreboard.wickets,
    overs: scoreboard.overs,
  });
  const inningsBalls = useMemo(
    () => balls.filter((b) => b.innings === currentInnings),
    [balls, currentInnings]
  );

  const latestChipColor = useMemo(() => {
    if (balls.length === 0) return 'var(--accent-red)';
    return getBallChipMeta(balls[balls.length - 1]).accentColor;
  }, [balls]);

  // Drive moment toast strictly from NEW live balls (latestLiveSeq is never set for replay).
  const momentEvent = useMemo<MomentEvent | null>(() => {
    if (latestLiveSeq === null) return null;
    const ball = balls.find((b) => b.seq === latestLiveSeq);
    if (!ball) return null;
    if (ball.wicket) {
      return {
        seq: ball.seq,
        kind: 'WICKET',
        subtitle: `${ball.batter} (${ball.wicketType ?? 'out'}) b ${ball.bowler}`,
      };
    }
    if (ball.runsBatter === 6) {
      return {
        seq: ball.seq,
        kind: 'SIX',
        subtitle: `${ball.batter} off ${ball.bowler}`,
      };
    }
    if (ball.runsBatter === 4) {
      return {
        seq: ball.seq,
        kind: 'FOUR',
        subtitle: `${ball.batter} off ${ball.bowler}`,
      };
    }
    return null;
  }, [latestLiveSeq, balls]);

  const handleTabKeyDown = (e: KeyboardEvent<HTMLButtonElement>, idx: number) => {
    let nextIdx: number | null = null;
    if (e.key === 'ArrowRight') nextIdx = (idx + 1) % TABS.length;
    else if (e.key === 'ArrowLeft') nextIdx = (idx - 1 + TABS.length) % TABS.length;
    else if (e.key === 'Home') nextIdx = 0;
    else if (e.key === 'End') nextIdx = TABS.length - 1;
    if (nextIdx !== null) {
      e.preventDefault();
      const target = TABS[nextIdx];
      setActiveTab(target.id);
      document.getElementById(`tab-${target.id}`)?.focus();
    }
  };

  // Single strictly-throttled screen-reader announcement (at most once per 5 seconds)
  useEffect(() => {
    if (latestLiveSeq === null) return;
    const ball = balls.find((b) => b.seq === latestLiveSeq);
    if (!ball) return;
    const eventText = ball.wicket
      ? `Wicket! ${ball.batter} out.`
      : ball.runsBatter === 6
        ? `Six runs by ${ball.batter}.`
        : ball.runsBatter === 4
          ? `Four runs by ${ball.batter}.`
          : '';
    const commText = ball.commentary ? ` ${ball.commentary}` : '';
    const message = `${eventText} Score ${scoreboard.runs} for ${scoreboard.wickets} in ${scoreboard.overs} overs.${commText}`.trim();

    const now = Date.now();
    const elapsed = now - lastAnnouncedAtRef.current;
    if (elapsed >= 5000) {
      lastAnnouncedAtRef.current = now;
      pendingAnnouncementRef.current = null;
      if (announceTimerRef.current !== null) {
        window.clearTimeout(announceTimerRef.current);
        announceTimerRef.current = null;
      }
      setLiveAnnouncement(message);
    } else {
      pendingAnnouncementRef.current = message;
      if (announceTimerRef.current === null) {
        announceTimerRef.current = window.setTimeout(() => {
          announceTimerRef.current = null;
          lastAnnouncedAtRef.current = Date.now();
          if (pendingAnnouncementRef.current) {
            setLiveAnnouncement(pendingAnnouncementRef.current);
            pendingAnnouncementRef.current = null;
          }
        }, 5000 - elapsed);
      }
    }
  }, [latestLiveSeq, balls, scoreboard.runs, scoreboard.wickets, scoreboard.overs]);

  useEffect(() => {
    return () => {
      if (announceTimerRef.current !== null) {
        window.clearTimeout(announceTimerRef.current);
      }
    };
  }, []);

  return (
    <div className="kb-theme-transition relative isolate flex min-h-screen w-full flex-col text-fg">
      <AmbientStadiumVideo />
      <div className="relative z-10 flex min-h-screen w-full flex-col">
      <a
        href="#main-content"
        className="sr-only fixed left-3 top-3 z-50 rounded-lg bg-[#b8f32b] px-3 py-2 text-sm font-extrabold text-[#0a0f1f] shadow-card focus:not-sr-only"
      >
        Skip to live feed
      </a>
      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {liveAnnouncement}
      </div>

      {/* Low-opacity decorative bat/ball & stumps SVGs in two corners (hidden on mobile) */}
      <img
        src="/images/bat.svg"
        alt=""
        aria-hidden="true"
        loading="lazy"
        decoding="async"
        draggable={false}
        className="pointer-events-none fixed bottom-4 left-2 -z-10 hidden w-20 -rotate-12 select-none object-contain opacity-[0.07] lg:block"
      />
      <img
        src="/images/cricket-ball.svg"
        alt=""
        aria-hidden="true"
        loading="lazy"
        decoding="async"
        draggable={false}
        className="pointer-events-none fixed bottom-6 left-20 -z-10 hidden w-12 select-none object-contain opacity-[0.08] lg:block"
      />
      <img
        src="/images/stumps.svg"
        alt=""
        aria-hidden="true"
        loading="lazy"
        decoding="async"
        draggable={false}
        className="pointer-events-none fixed bottom-2 right-6 -z-10 hidden w-24 select-none object-contain opacity-[0.07] lg:block"
      />

      {/* Top full-width brand bar */}
      <header className="w-full px-4 pb-1 pt-3 md:px-6 lg:px-8">
        <div className="flex items-center justify-between gap-2">
          <div className="flex min-w-0 items-center gap-2">
            <CricketBall size={26} className="drop-shadow-sm" />
            <h1 className="kb-brand-gradient kb-display truncate text-2xl sm:text-3xl">
              Krikbuzz Live
            </h1>
            <svg
              className="h-5 w-10 shrink-0 sm:h-6 sm:w-14"
              viewBox="0 0 64 24"
              fill="none"
              aria-hidden="true"
            >
              <defs>
                <linearGradient id="kb-pulse-grad" x1="0%" y1="0%" x2="100%" y2="0%">
                  <stop offset="0%" stopColor="var(--accent-indigo)" />
                  <stop offset="50%" stopColor="var(--primary-from)" />
                  <stop offset="100%" stopColor="var(--primary-pink)" />
                </linearGradient>
              </defs>
              <polyline
                points="1 13 18 13 23 5 29 20 34 9 39 15 44 13 63 13"
                stroke="url(#kb-pulse-grad)"
                strokeWidth="2.4"
                strokeLinecap="round"
                strokeLinejoin="round"
                className="kb-pulse-stroke"
              />
            </svg>
          </div>

          <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
            {wicketAlerts.supported && (
              <button
                type="button"
                onClick={() => void wicketAlerts.toggle()}
                aria-pressed={wicketAlerts.enabled}
                aria-label={`Alerts ${wicketAlerts.enabled ? 'On' : 'Off'} — toggle live wicket notifications`}
                title={wicketAlerts.enabled ? 'Disable wicket alerts' : 'Enable wicket alerts'}
                className={`inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1.5 text-xs font-semibold shadow-soft transition sm:px-3 ${
                  wicketAlerts.enabled
                    ? 'border-[#b8f32b] bg-[#b8f32b] text-[#0a0f1f]'
                    : 'border-line bg-card text-fg hover:border-primaryFrom hover:bg-cardSubtle'
                }`}
              >
                <svg
                  className="h-3.5 w-3.5"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.2"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                >
                  <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" />
                  <path d="M13.73 21a2 2 0 0 1-3.46 0" />
                  {!wicketAlerts.enabled && <line x1="2" y1="2" x2="22" y2="22" />}
                </svg>
                <span className="hidden md:inline">
                  {wicketAlerts.enabled ? 'Alerts On' : 'Alerts'}
                </span>
                <span className="sr-only md:hidden">
                  {wicketAlerts.enabled ? 'Alerts On' : 'Alerts'}
                </span>
              </button>
            )}
            <button
              type="button"
              onClick={toggleSfx}
              aria-pressed={sfxEnabled}
              aria-label={`SFX ${sfxEnabled ? 'On' : 'Off'} — toggle moment sound effects`}
              title={sfxEnabled ? 'Mute moment sounds' : 'Enable moment sounds'}
              className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-line bg-card px-2.5 py-1.5 text-xs font-semibold text-fg shadow-soft transition hover:border-primaryFrom hover:bg-cardSubtle sm:px-3"
            >
              {sfxEnabled ? (
                <svg
                  className="h-3.5 w-3.5 text-primaryFrom"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.2"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                >
                  <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                  <path d="M15.54 8.46a5 5 0 0 1 0 7.07" />
                  <path d="M19.07 4.93a10 10 0 0 1 0 14.14" />
                </svg>
              ) : (
                <svg
                  className="h-3.5 w-3.5 text-muted"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.2"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                >
                  <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                  <line x1="23" y1="9" x2="17" y2="15" />
                  <line x1="17" y1="9" x2="23" y2="15" />
                </svg>
              )}
              <span className="hidden sm:inline">{sfxEnabled ? 'SFX On' : 'SFX Off'}</span>
              <span className="sr-only sm:hidden">{sfxEnabled ? 'SFX On' : 'SFX Off'}</span>
            </button>
            <ThemeToggle />
            {user ? (
              <>
                <span className="hidden items-center gap-2 rounded-full border border-line bg-card py-1 pl-1.5 pr-2.5 text-xs font-bold text-fg shadow-soft sm:inline-flex">
                  <span
                    className="flex h-6 w-6 items-center justify-center rounded-full bg-[#1e6bff] text-[10px] font-extrabold uppercase text-white"
                    aria-hidden="true"
                  >
                    {user.name.trim().slice(0, 2)}
                  </span>
                  <span className="max-w-[110px] truncate">{user.name}</span>
                  <span
                    className={`rounded px-1.5 py-0.5 text-[9px] font-extrabold uppercase tracking-wider ${
                      user.role === 'admin'
                        ? 'bg-[#ffc21a] text-[#0a0f1f]'
                        : 'bg-cardSubtle text-muted'
                    }`}
                  >
                    {user.role}
                  </span>
                </span>
                <button
                  type="button"
                  onClick={logout}
                  className="rounded-full border border-line bg-card px-2.5 py-1.5 text-xs font-semibold text-fg shadow-soft transition hover:border-primaryFrom sm:px-3"
                >
                  Log out
                </button>
              </>
            ) : (
              <>
                <button
                  type="button"
                  onClick={() => setAuthModal('login')}
                  className="rounded-full border border-line bg-card px-2.5 py-1.5 text-xs font-semibold text-fg shadow-soft transition hover:border-primaryFrom sm:px-3"
                >
                  Log in
                </button>
                <button
                  type="button"
                  onClick={() => setAuthModal('signup')}
                  className="kb-btn-primary rounded-full px-2.5 py-1.5 text-xs font-bold sm:px-3.5"
                >
                  Sign up
                </button>
              </>
            )}
          </div>
        </div>
        {wicketAlerts.notice && (
          <div
            role="status"
            className="mt-2 flex items-center justify-between gap-2 rounded-xl border border-line bg-card px-3.5 py-1.5 text-xs font-semibold text-fg shadow-soft"
          >
            <span>{wicketAlerts.notice}</span>
            <button
              type="button"
              onClick={wicketAlerts.dismissNotice}
              aria-label="Dismiss notification status"
              className="shrink-0 rounded px-1.5 py-0.5 text-muted hover:text-fg"
            >
              ✕
            </button>
          </div>
        )}
      </header>

      {/* Full-width cold-start waking-up banner (shown if initial load/WS takes > 3s) */}
      {wakingUp && (
        <div
          role="status"
          aria-live="polite"
          className="w-full px-4 pt-2 md:px-6 lg:px-8"
        >
          <div className="kb-card flex w-full flex-wrap items-center justify-between gap-3 rounded-card border-l-[5px] border-l-[#ffc21a] bg-[var(--accent-amber-soft)] px-4 py-3 text-sm font-semibold text-[var(--accent-amber-text)]">
            <div className="flex min-w-0 items-center gap-3">
              <span
                className="inline-block h-4 w-4 shrink-0 animate-spin rounded-full border-2 border-current border-t-transparent"
                aria-hidden="true"
              />
              <span className="min-w-0 break-words">
                Waking up the live server, this can take up to 2 minutes
              </span>
            </div>
            <span className="shrink-0 rounded-full border border-current/35 px-2.5 py-0.5 text-xs font-bold tabular-nums">
              {wakingElapsedSec}s
            </span>
          </div>
        </div>
      )}

      {/* Featured home page stadium video banner */}
      <HeroVideoBanner match={match} status={status} />

      {/* Full-width sticky scoreboard (hero panel) */}
      <ScoreboardHeader
        match={match}
        inningsBalls={inningsBalls}
        scoreboard={scoreboard}
        status={status}
        lastUpdatedAt={lastUpdatedAt}
        onRetry={retry}
      />

      {/* Live last-8-balls ticker strip (separate from This Over) */}
      <LiveTicker balls={inningsBalls} latestLiveSeq={latestLiveSeq} />

      {/* Full-width responsive two-column grid on desktop (65% / 35%), single column on mobile */}
      <main id="main-content" tabIndex={-1} className="w-full flex-1 px-4 py-4 md:px-6 lg:px-8 lg:py-5">
        <div className="grid w-full min-w-0 grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1.85fr)_minmax(0,1fr)] lg:items-start lg:gap-6">
          {/* LEFT / MAIN COLUMN (~65% on desktop): Guest banner (when signed out) + This Over + Innings Summary + Tabs + Active Panel */}
          <div className="flex w-full min-w-0 flex-col gap-4">
            {!user && (
              <div className="kb-card flex flex-wrap items-center justify-between gap-3 rounded-card border-l-[5px] border-l-[#1e6bff] px-4 py-3">
                <div className="min-w-0">
                  <p className="kb-display text-sm text-fg sm:text-base">
                    Watching as Guest
                  </p>
                  <p className="text-xs text-muted">
                    Sign in to predict overs, appear on the leaderboard, and join live chat.
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setAuthModal('login')}
                    className="rounded-full border border-line bg-cardSubtle px-3.5 py-1.5 text-xs font-bold text-fg transition hover:border-primaryFrom"
                  >
                    Log in
                  </button>
                  <button
                    type="button"
                    onClick={() => setAuthModal('signup')}
                    className="kb-btn-primary rounded-full px-3.5 py-1.5 text-xs font-extrabold"
                  >
                    Join Free →
                  </button>
                </div>
              </div>
            )}

            <ThisOverBar inningsBalls={inningsBalls} />

            <InningsSummaryCard summaries={summaries} gameNumber={match?.gameNumber ?? 1} />

            <nav aria-label="Match sections" className="w-full min-w-0">
              <div
                role="tablist"
                aria-label="Match views"
                className="kb-card flex w-full items-center gap-1 rounded-2xl p-1"
              >
                {TABS.map((tab, idx) => {
                  const selected = activeTab === tab.id;
                  return (
                    <button
                      key={tab.id}
                      id={`tab-${tab.id}`}
                      type="button"
                      role="tab"
                      aria-selected={selected}
                      aria-controls={`panel-${tab.id}`}
                      tabIndex={selected ? 0 : -1}
                      onClick={() => setActiveTab(tab.id)}
                      onKeyDown={(e) => handleTabKeyDown(e, idx)}
                      className={`kb-display flex-1 whitespace-nowrap rounded-lg px-2 py-2.5 text-sm transition sm:px-4 sm:text-base ${
                        selected
                          ? 'kb-btn-primary'
                          : 'text-muted hover:bg-cardSubtle hover:text-fg'
                      }`}
                    >
                      {tab.label}
                    </button>
                  );
                })}
              </div>
            </nav>

            <div
              key={activeTab}
              id={`panel-${activeTab}`}
              role="tabpanel"
              aria-labelledby={`tab-${activeTab}`}
              className="kb-fade-up w-full min-w-0"
            >
              {activeTab === 'live' && (
                <LiveFeed
                  gameBalls={balls}
                  loading={loading}
                  error={error}
                  latestLiveSeq={latestLiveSeq}
                  latestCommentary={latestCommentary}
                  onRetry={retry}
                />
              )}
              {activeTab === 'predict' && (
                <PredictTab
                  match={match}
                  balls={balls}
                  lastScoredOver={lastScoredOver}
                  loadError={error}
                  onRetryMatch={retry}
                  onOpenAuth={(m) => setAuthModal(m)}
                  onLeaderboardRefresh={refreshLeaderboard}
                />
              )}
              {activeTab === 'leaderboard' && (
                <LeaderboardTab
                  entries={leaderboard}
                  lastScoredOver={lastScoredOver}
                  loading={loading}
                  error={error}
                  onRetry={retry}
                />
              )}
              {activeTab === 'chat' && (
                <ChatTab
                  matchId={match?.id ?? DEFAULT_MATCH_ID}
                  messages={chatMessages}
                  loading={loading}
                  error={error}
                  onRetry={retry}
                  onMessagePosted={appendChatMessage}
                  onOpenAuth={(m) => setAuthModal(m)}
                />
              )}
            </div>
          </div>

          {/* RIGHT / INSIGHTS COLUMN (~35% on desktop, sticky): Pitch View + Charts */}
          <aside
            aria-label="Match visuals and charts"
            className="flex w-full min-w-0 flex-col gap-4 lg:sticky lg:top-[220px]"
          >
            {/* Mobile toggle for pitch graphic (< 768px collapsed by default) */}
            <div className="md:hidden">
              <button
                type="button"
                onClick={() => setShowMobilePitch((v) => !v)}
                aria-expanded={showMobilePitch}
                className="kb-card flex w-full items-center justify-between rounded-card px-4 py-3 text-xs font-bold uppercase tracking-wider text-fg"
              >
                <span>{showMobilePitch ? 'Hide pitch' : 'Show pitch'}</span>
                <span aria-hidden="true" className="text-muted">
                  {showMobilePitch ? '▲' : '▼'}
                </span>
              </button>
              {showMobilePitch && (
                <div className="kb-fade-up mt-3">
                  <PitchGraphic
                    animationKey={latestLiveSeq}
                    paused={hidden}
                    outcomeColor={latestChipColor}
                  />
                </div>
              )}
            </div>

            {/* Always visible compact pitch view on tablet & desktop */}
            <div className="hidden md:block">
              <PitchGraphic
                animationKey={latestLiveSeq}
                paused={hidden}
                outcomeColor={latestChipColor}
              />
            </div>

            <MatchCharts gameBalls={balls} currentInnings={currentInnings} />
          </aside>
        </div>
      </main>

      <footer className="flex w-full flex-wrap items-center justify-between gap-2 px-4 pb-20 pt-4 text-xs font-medium text-muted md:px-6 lg:px-8 sm:pb-6">
        <span className="inline-flex items-center gap-1.5 font-semibold text-fg">
          <CricketBall size={16} />
          Krikbuzz Live
        </span>
        <ConnectionPill status={status} />
      </footer>

      {/* Moment toast pinned to bottom, pointer-events: none, never covers the scoreboard */}
      <MomentOverlay event={momentEvent} soundEnabled={sfxEnabled} />

      <AskChatbotWidget matchId={match?.id ?? DEFAULT_MATCH_ID} />

      {authModal && (
        <AuthModal
          mode={authModal}
          onModeChange={(m) => setAuthModal(m)}
          onClose={() => setAuthModal(null)}
        />
      )}
      </div>
    </div>
  );
}
