import { useEffect, useRef, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import { useAuth } from '../context/AuthContext';
import type { ChatMessageDto } from '../types';
import { EmptyState, ErrorState, LoadingSkeleton } from './StatusStates';

const MAX_LEN = 300;

interface ChatTabProps {
  matchId: string;
  messages: ChatMessageDto[];
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onMessagePosted: (msg: ChatMessageDto) => void;
  onOpenAuth: (mode: 'login' | 'signup') => void;
}

function formatTime(ts: number): string {
  try {
    return new Date(ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  } catch {
    return '';
  }
}

export function ChatTab({
  matchId,
  messages,
  loading,
  error,
  onRetry,
  onMessagePosted,
  onOpenAuth,
}: ChatTabProps) {
  const { token, user } = useAuth();
  const [text, setText] = useState('');
  const [sending, setSending] = useState(false);
  const [notice, setNotice] = useState<{ kind: 'error' | 'warn'; message: string } | null>(null);
  const [cooldownSec, setCooldownSec] = useState(0);
  const bottomRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }, [messages.length]);

  useEffect(() => {
    if (cooldownSec <= 0) return;
    const id = window.setTimeout(() => setCooldownSec((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearTimeout(id);
  }, [cooldownSec]);

  const handleSend = async (e: FormEvent) => {
    e.preventDefault();
    if (!token || !user) {
      onOpenAuth('login');
      return;
    }
    const trimmed = text.trim();
    if (trimmed.length < 1) {
      setNotice({ kind: 'error', message: 'Please enter a message before sending.' });
      return;
    }
    if (trimmed.length > MAX_LEN) {
      setNotice({ kind: 'error', message: `Message must be ${MAX_LEN} characters or fewer.` });
      return;
    }

    setSending(true);
    setNotice(null);
    try {
      const posted = await api.postChat(matchId, trimmed, token);
      onMessagePosted(posted);
      setText('');
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 429 || err.code === 'RATE_LIMITED') {
          const wait = err.retryAfter ?? 5;
          setCooldownSec(wait);
          setNotice({
            kind: 'warn',
            message: `You are sending messages too fast. Please wait ${wait}s before trying again.`,
          });
        } else if (err.status === 422 || err.code === 'MODERATION_BLOCKED') {
          setNotice({
            kind: 'error',
            message: `Message blocked by moderation: ${err.message}`,
          });
        } else if (err.status === 401) {
          onOpenAuth('login');
        } else {
          setNotice({ kind: 'error', message: err.message });
        }
      } else {
        setNotice({ kind: 'error', message: 'Failed to send message. Please retry.' });
      }
    } finally {
      setSending(false);
    }
  };

  if (loading) return <LoadingSkeleton rows={4} />;
  if (error) return <ErrorState message={error} onRetry={onRetry} />;

  return (
    <div className="flex flex-col gap-3.5">
      <div
        className="kb-card max-h-[55vh] min-h-[260px] space-y-2.5 overflow-y-auto rounded-panel p-4"
        aria-label="Fan chat messages"
      >
        {messages.length === 0 ? (
          <EmptyState
            illustration="ball"
            title="Chat is quiet"
            description="Start the match banter — keep it lively and respectful!"
          />
        ) : (
          messages.map((m) => {
            const isMe = user?.id === m.userId;
            return (
              <div
                key={m.id}
                style={
                  isMe
                    ? {
                        backgroundColor: 'var(--row-highlight)',
                        borderColor: 'var(--row-highlight-border)',
                      }
                    : undefined
                }
                className={`rounded-2xl border px-3.5 py-2.5 text-sm ${
                  isMe ? 'ml-6' : 'mr-6 border-line bg-cardSubtle'
                }`}
              >
                <div className="flex items-baseline justify-between gap-2">
                  <span
                    className={`text-xs font-bold ${
                      isMe
                        ? 'text-[var(--accent-indigo)] dark:text-[#c5c1ff]'
                        : 'text-[var(--accent-magenta)] dark:text-[#f0a3f4]'
                    }`}
                  >
                    {m.userName}
                    {isMe ? ' (You)' : ''}
                  </span>
                  <span className="text-[11px] tabular-nums text-muted">{formatTime(m.ts)}</span>
                </div>
                <p className="mt-1 break-words text-fg">{m.text}</p>
              </div>
            );
          })
        )}
        <div ref={bottomRef} />
      </div>

      {!user ? (
        <div className="kb-card flex flex-wrap items-center justify-between gap-3 rounded-card p-4 text-sm">
          <span className="font-medium text-fg">Sign in to post in live fan chat.</span>
          <button
            type="button"
            onClick={() => onOpenAuth('login')}
            className="kb-btn-primary rounded-xl px-4 py-2 text-xs font-bold"
          >
            Sign In
          </button>
        </div>
      ) : (
        <form onSubmit={handleSend} className="space-y-2" noValidate>
          <label htmlFor="chat-input" className="sr-only">
            Send a chat message
          </label>
          <div className="flex gap-2">
            <input
              id="chat-input"
              type="text"
              value={text}
              onChange={(e) => setText(e.target.value)}
              maxLength={MAX_LEN}
              placeholder="React to the latest ball..."
              className="kb-input min-w-0 flex-1 rounded-xl px-4 py-2.5 text-sm shadow-soft"
            />
            <button
              type="submit"
              disabled={sending || cooldownSec > 0}
              className="kb-btn-primary shrink-0 rounded-xl px-5 py-2.5 text-sm font-bold disabled:cursor-not-allowed disabled:opacity-60"
            >
              {cooldownSec > 0 ? `${cooldownSec}s` : sending ? 'Sending...' : 'Send'}
            </button>
          </div>
          <div className="flex flex-wrap items-center justify-between gap-2 px-1 text-xs font-medium text-muted">
            <span>5 msgs / 10s · AI moderated</span>
            <span className={`tabular-nums ${text.length >= 280 ? 'text-[var(--accent-amber)] dark:text-[#fcd34d]' : ''}`}>
              {text.length}/{MAX_LEN}
            </span>
          </div>
        </form>
      )}

      {notice && (
        <div
          role="alert"
          className={`rounded-card border px-4 py-3 text-sm font-medium ${
            notice.kind === 'warn'
              ? 'border-[var(--accent-amber)]/45 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
              : 'border-[var(--accent-red)]/40 bg-[var(--accent-red-soft)] text-[var(--accent-red-text)]'
          }`}
        >
          {notice.message}
        </div>
      )}
    </div>
  );
}
