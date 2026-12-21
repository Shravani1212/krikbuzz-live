import { useState, type KeyboardEvent } from 'react';
import { AskTab } from './components/AskTab';
import { AuthModal } from './components/AuthModal';
import { ChatTab } from './components/ChatTab';
import { LeaderboardTab } from './components/LeaderboardTab';
import { LiveFeed } from './components/LiveFeed';
import { PredictTab } from './components/PredictTab';
import { ScoreboardHeader } from './components/ScoreboardHeader';
import { DEFAULT_MATCH_ID } from './config';
import { useAuth } from './context/AuthContext';
import { useMatchSocket } from './hooks/useMatchSocket';
import type { MatchTab } from './types';

const TABS: { id: MatchTab; label: string }[] = [
  { id: 'live', label: 'Live' },
  { id: 'predict', label: 'Predict' },
  { id: 'leaderboard', label: 'Leaderboard' },
  { id: 'chat', label: 'Chat' },
  { id: 'ask', label: 'Ask' },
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
    <div className="flex min-h-screen flex-col bg-[#070D0B] text-slate-100">
      <header className="border-b border-emerald-900/70 bg-[#08120F]">
        <div className="mx-auto flex max-w-4xl items-center justify-between gap-3 px-4 py-3">
          <div className="flex items-center gap-2 min-w-0">
            <span
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-emerald-500 text-sm font-black text-[#052e16]"
              aria-hidden="true"
            >
              KB
            </span>
            <span className="truncate text-lg font-extrabold tracking-tight text-white">
              Krikbuzz <span className="text-emerald-400">Live</span>
            </span>
          </div>

          <div className="flex shrink-0 items-center gap-2">
            {user ? (
              <>
                <span className="hidden max-w-[140px] truncate text-xs font-medium text-slate-200 sm:inline">
                  {user.name}
                </span>
                <button
                  type="button"
                  onClick={logout}
                  className="rounded-lg border border-emerald-800 bg-[#0B1512] px-3 py-1.5 text-xs font-semibold text-slate-200 hover:border-emerald-500"
                >
                  Log out
                </button>
              </>
            ) : (
              <>
                <button
                  type="button"
                  onClick={() => setAuthModal('login')}
                  className="rounded-lg border border-emerald-800 px-3 py-1.5 text-xs font-semibold text-slate-100 hover:border-emerald-500"
                >
                  Log in
                </button>
                <button
                  type="button"
                  onClick={() => setAuthModal('signup')}
                  className="rounded-lg bg-emerald-500 px-3 py-1.5 text-xs font-bold text-[#052e16] hover:bg-emerald-400"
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

      <nav aria-label="Match sections" className="border-b border-emerald-900/60 bg-[#08120F]">
        <div
          role="tablist"
          aria-label="Match views"
          className="mx-auto flex max-w-4xl overflow-x-auto px-2 sm:px-4"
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
                className={`flex-1 shrink-0 whitespace-nowrap border-b-2 px-2 py-3 text-[11px] font-bold uppercase tracking-normal transition sm:flex-none sm:px-5 sm:text-sm sm:tracking-wider ${
                  selected
                    ? 'border-emerald-400 text-emerald-300'
                    : 'border-transparent text-slate-400 hover:text-slate-100'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>
      </nav>

      <main className="mx-auto w-full max-w-4xl flex-1 px-4 py-4 sm:py-6">
        <div
          id={`panel-${activeTab}`}
          role="tabpanel"
          aria-labelledby={`tab-${activeTab}`}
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
          {activeTab === 'ask' && <AskTab matchId={match?.id ?? DEFAULT_MATCH_ID} />}
        </div>
      </main>

      <footer className="border-t border-emerald-950 bg-[#08120F] px-4 py-3 text-center text-xs text-slate-400">
        Krikbuzz Live · Real-time cricket updates with grounded AI commentary
      </footer>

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
