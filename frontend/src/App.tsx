import { useState, type KeyboardEvent } from 'react';
import { AskChatbotWidget } from './components/AskChatbotWidget';
import { AuthModal } from './components/AuthModal';
import { ChatTab } from './components/ChatTab';
import { LeaderboardTab } from './components/LeaderboardTab';
import { LiveFeed } from './components/LiveFeed';
import { PredictTab } from './components/PredictTab';
import { ScoreboardHeader } from './components/ScoreboardHeader';
import { ThemeToggle } from './components/ThemeToggle';
import { DEFAULT_MATCH_ID } from './config';
import { useAuth } from './context/AuthContext';
import { useMatchSocket } from './hooks/useMatchSocket';
import type { MatchTab } from './types';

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

  const {
    match,
    balls,
    scoreboard,
    leaderboard,
    lastScoredOver,
    chatMessages,
    status,
    loading,
    error,
    latestLiveSeq,
    latestCommentary,
    retry,
    refreshLeaderboard,
    appendChatMessage,
  } = useMatchSocket(DEFAULT_MATCH_ID);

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

  return (
    <div className="kb-theme-transition flex min-h-screen flex-col text-fg">
      <header className="mx-auto w-full max-w-4xl px-3 pt-4 pb-2 sm:px-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex min-w-0 items-center gap-2">
            <h1 className="kb-brand-gradient truncate text-lg font-extrabold tracking-tight sm:text-2xl">
              Krikbuzz Live
            </h1>
            {/* Pulse / heartbeat line icon next to brand name */}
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
            <ThemeToggle />
            {user ? (
              <>
                <span className="hidden max-w-[120px] truncate text-xs font-semibold text-muted sm:inline">
                  {user.name}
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
      </header>

      <ScoreboardHeader
        match={match}
        scoreboard={scoreboard}
        status={status}
        onRetry={retry}
      />

      <nav aria-label="Match sections" className="mx-auto mt-3 w-full max-w-4xl px-3 sm:px-4">
        <div
          role="tablist"
          aria-label="Match views"
          className="kb-card flex items-center gap-1 rounded-2xl p-1"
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
                className={`flex-1 whitespace-nowrap rounded-xl px-1.5 py-2.5 text-[11px] font-bold transition sm:px-4 sm:text-sm ${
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

      <main className="mx-auto w-full max-w-4xl flex-1 px-3 py-4 sm:px-4 sm:py-6">
        <div
          key={activeTab}
          id={`panel-${activeTab}`}
          role="tabpanel"
          aria-labelledby={`tab-${activeTab}`}
          className="kb-fade-up"
        >
          {activeTab === 'live' && (
            <LiveFeed
              balls={balls}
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
      </main>

      <footer className="px-4 pb-20 pt-4 text-center text-xs font-medium text-muted sm:pb-6">
        Krikbuzz Live · Real-time cricket updates with grounded AI commentary
      </footer>

      <AskChatbotWidget matchId={match?.id ?? DEFAULT_MATCH_ID} />

      {authModal && (
        <AuthModal
          mode={authModal}
          onModeChange={(m) => setAuthModal(m)}
          onClose={() => setAuthModal(null)}
        />
      )}
    </div>
  );
}
