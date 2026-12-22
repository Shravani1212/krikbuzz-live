import { useEffect, useRef, useState, type FormEvent } from 'react';
import { api } from '../api';
import { ErrorState } from './StatusStates';

interface AskMessage {
  id: number;
  question: string;
  answer: string;
  isRefusal: boolean;
}

const SUGGESTIONS = [
  'What is the score?',
  'Who is the top scorer?',
  'Most wickets?',
  'Run rate?',
  'Fours & sixes?',
  'Last 6 balls?',
];

export function AskChatbotWidget({ matchId }: { matchId: string }) {
  const [open, setOpen] = useState(false);
  const [question, setQuestion] = useState('');
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastFailedQuestion, setLastFailedQuestion] = useState<string | null>(null);
  const [messages, setMessages] = useState<AskMessage[]>([]);
  const inputRef = useRef<HTMLInputElement | null>(null);
  const toggleBtnRef = useRef<HTMLButtonElement | null>(null);
  const endRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!open) return;
    inputRef.current?.focus();
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        toggleBtnRef.current?.focus();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open]);

  useEffect(() => {
    if (open) {
      endRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
  }, [messages.length, asking, open]);

  const submitQuestion = async (raw: string) => {
    const q = raw.trim();
    if (!q) {
      setError('Please type a question about this match.');
      return;
    }
    setAsking(true);
    setError(null);
    setLastFailedQuestion(null);
    try {
      const res = await api.askMatch(matchId, q);
      const isRefusal = res.answer
        .toLowerCase()
        .includes("only answer from this match's recorded data");
      setMessages((prev) => [
        ...prev,
        { id: Date.now(), question: q, answer: res.answer, isRefusal },
      ]);
      setQuestion('');
    } catch (err) {
      setLastFailedQuestion(q);
      setError(err instanceof Error ? err.message : 'Unable to answer right now. Please retry.');
    } finally {
      setAsking(false);
    }
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    submitQuestion(question);
  };

  return (
    <>
      {open && (
        <section
          id="ask-chatbot-panel"
          role="dialog"
          aria-label="Ask the Match chatbot"
          className="kb-card kb-panel-in fixed bottom-20 right-3 z-40 flex h-[min(70vh,520px)] w-[calc(100vw-24px)] max-w-[390px] flex-col overflow-hidden rounded-panel sm:bottom-24 sm:right-6"
        >
          <div
            className="flex items-center justify-between gap-2 px-4 py-3 text-[#0a0f1f]"
            style={{ backgroundColor: '#b8f32b' }}
          >
            <div className="flex min-w-0 items-center gap-2">
              <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-[#0a0f1f]/12" aria-hidden="true">
                <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
                </svg>
              </span>
              <div className="min-w-0">
                <h2 className="kb-display truncate text-lg leading-tight">Ask the Match</h2>
                <p className="truncate text-[11px] font-semibold text-[#0a0f1f]/80">
                  Grounded in live match data
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={() => {
                setOpen(false);
                toggleBtnRef.current?.focus();
              }}
              aria-label="Close Ask chatbot"
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-[#0a0f1f]/12 text-sm font-bold text-[#0a0f1f] transition hover:bg-[#0a0f1f]/20"
            >
              ✕
            </button>
          </div>

          <div className="flex-1 space-y-3 overflow-y-auto bg-cardSubtle/40 p-3.5">
            {messages.length === 0 && !asking && (
              <div className="space-y-3">
                <div className="kb-card flex items-center gap-3 overflow-hidden rounded-2xl p-3 text-xs leading-relaxed text-muted">
                  <div className="h-16 w-16 shrink-0 overflow-hidden rounded-xl border border-line bg-white shadow-soft dark:bg-[#e8f1fb]">
                    <img
                      src="/images/cricket-kit-3d.jpg"
                      alt=""
                      aria-hidden="true"
                      draggable={false}
                      className="h-full w-full scale-[1.08] select-none object-cover object-center"
                    />
                  </div>
                  <p className="min-w-0 text-left">
                    Ask me about scores, top scorers, wickets, overs, boundaries, partnerships, or bowling figures.
                  </p>
                </div>
                <div className="flex flex-wrap gap-1.5" aria-label="Suggested questions">
                  {SUGGESTIONS.map((s) => (
                    <button
                      key={s}
                      type="button"
                      disabled={asking}
                      onClick={() => submitQuestion(s)}
                      className="rounded-full border border-line bg-card px-2.5 py-1 text-[11px] font-semibold text-fg shadow-soft transition hover:border-primaryFrom hover:text-[var(--accent-indigo)] dark:hover:text-[#7dd3fc] disabled:opacity-50"
                    >
                      {s}
                    </button>
                  ))}
                </div>
              </div>
            )}

            {messages.map((m) => (
              <div key={m.id} className="kb-msg-in space-y-1.5">
                <div
                  className="ml-8 rounded-2xl rounded-br-md px-3 py-2 text-xs font-semibold text-[#0a0f1f] shadow-soft"
                  style={{ backgroundColor: '#b8f32b' }}
                >
                  {m.question}
                </div>
                <div
                  className={`mr-6 rounded-2xl rounded-bl-md border px-3 py-2 text-xs leading-relaxed shadow-soft ${
                    m.isRefusal
                      ? 'border-[var(--accent-amber)]/40 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
                      : 'border-line bg-card text-fg'
                  }`}
                >
                  <p className="break-words">{m.answer}</p>
                </div>
              </div>
            ))}

            {asking && (
              <div
                role="status"
                aria-label="Checking match stats"
                className="kb-msg-in mr-10 inline-flex items-center gap-1.5 rounded-2xl border border-line bg-card px-3.5 py-2.5 text-xs font-semibold text-muted shadow-soft"
              >
                <span className="kb-typing-dot" aria-hidden="true" />
                <span className="kb-typing-dot" aria-hidden="true" />
                <span className="kb-typing-dot" aria-hidden="true" />
                <span className="ml-1">Checking stats</span>
              </div>
            )}

            {error && (
              <ErrorState
                message={error}
                onRetry={lastFailedQuestion ? () => submitQuestion(lastFailedQuestion) : undefined}
              />
            )}

            <div ref={endRef} />
          </div>

          {messages.length > 0 && (
            <div className="flex gap-1.5 overflow-x-auto border-t border-line bg-card px-3 py-2">
              {SUGGESTIONS.map((s) => (
                <button
                  key={s}
                  type="button"
                  disabled={asking}
                  onClick={() => submitQuestion(s)}
                  className="shrink-0 rounded-full border border-line bg-cardSubtle px-2.5 py-1 text-[11px] font-semibold text-fg transition hover:border-primaryFrom disabled:opacity-50"
                >
                  {s}
                </button>
              ))}
            </div>
          )}

          <form onSubmit={handleSubmit} className="flex items-center gap-2 border-t border-line bg-card p-3" noValidate>
            <label htmlFor="chatbot-ask-input" className="sr-only">
              Ask a question about this match
            </label>
            <input
              ref={inputRef}
              id="chatbot-ask-input"
              type="text"
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              maxLength={300}
              placeholder="Ask about the match..."
              className="kb-input min-w-0 flex-1 rounded-xl px-3 py-2 text-xs"
            />
            <button
              type="submit"
              disabled={asking}
              className="kb-btn-primary shrink-0 rounded-xl px-3.5 py-2 text-xs font-bold disabled:cursor-not-allowed disabled:opacity-60"
            >
              {asking ? '...' : 'Ask'}
            </button>
          </form>
        </section>
      )}

      <button
        ref={toggleBtnRef}
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-expanded={open}
        aria-controls="ask-chatbot-panel"
        aria-label={open ? 'Close Ask the Match chatbot' : 'Ask AI — open Ask the Match chatbot'}
        className={`kb-btn-primary fixed bottom-4 right-4 z-40 inline-flex items-center gap-2 rounded-full px-4 py-3 text-sm font-bold shadow-card sm:bottom-6 sm:right-6 ${
          open ? '' : 'kb-float'
        }`}
      >
        {open ? (
          <svg className="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <line x1="18" y1="6" x2="6" y2="18" />
            <line x1="6" y1="6" x2="18" y2="18" />
          </svg>
        ) : (
          <svg className="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
          </svg>
        )}
        <span>{open ? 'Close' : 'Ask AI'}</span>
      </button>
    </>
  );
}
