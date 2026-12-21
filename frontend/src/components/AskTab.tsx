import { useState, type FormEvent } from 'react';
import { api } from '../api';
import { EmptyState, ErrorState } from './StatusStates';

interface AskItem {
  id: number;
  question: string;
  answer: string;
  isRefusal: boolean;
}

const SUGGESTIONS = [
  'What is the current score?',
  'Who is the top scorer?',
  'Who has the most wickets?',
  'What is the run rate?',
  'How many boundaries?',
  'What happened in the last 6 balls?',
];

export function AskTab({ matchId }: { matchId: string }) {
  const [question, setQuestion] = useState('');
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastFailedQuestion, setLastFailedQuestion] = useState<string | null>(null);
  const [items, setItems] = useState<AskItem[]>([]);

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
      const isRefusal = res.answer.toLowerCase().includes("only answer from this match's recorded data");
      setItems((prev) => [{ id: Date.now(), question: q, answer: res.answer, isRefusal }, ...prev]);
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
    <div className="space-y-4">
      <section className="kb-card rounded-panel p-5">
        <h2 className="text-lg font-extrabold text-fg">Ask the Match</h2>
        <p className="mt-0.5 text-xs text-muted">
          Answers are grounded strictly in this match&apos;s recorded ball-by-ball data.
        </p>

        <form onSubmit={handleSubmit} className="mt-3.5 flex gap-2" noValidate>
          <label htmlFor="ask-input" className="sr-only">
            Ask a question about this match
          </label>
          <input
            id="ask-input"
            type="text"
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            maxLength={300}
            placeholder="Who is the top scorer?"
            className="kb-input min-w-0 flex-1 rounded-xl px-4 py-2.5 text-sm"
          />
          <button
            type="submit"
            disabled={asking}
            className="kb-btn-primary shrink-0 rounded-xl px-5 py-2.5 text-sm font-bold disabled:cursor-not-allowed disabled:opacity-60"
          >
            {asking ? 'Asking...' : 'Ask'}
          </button>
        </form>

        <div className="mt-3.5 flex flex-wrap gap-2" aria-label="Suggested questions">
          {SUGGESTIONS.map((s) => (
            <button
              key={s}
              type="button"
              disabled={asking}
              onClick={() => submitQuestion(s)}
              className="rounded-full border border-line bg-cardSubtle px-3 py-1.5 text-xs font-semibold text-fg transition hover:border-primaryFrom hover:text-[var(--accent-indigo)] dark:hover:text-[#c5c1ff] disabled:opacity-50"
            >
              {s}
            </button>
          ))}
        </div>
      </section>

      {asking && (
        <div
          role="status"
          className="kb-card animate-pulse rounded-card p-4 text-sm font-semibold text-[var(--accent-indigo)] dark:text-[#c5c1ff]"
        >
          Checking recorded match stats...
        </div>
      )}

      {error && (
        <ErrorState
          message={error}
          onRetry={lastFailedQuestion ? () => submitQuestion(lastFailedQuestion) : undefined}
        />
      )}

      {items.length === 0 && !asking ? (
        <EmptyState
          title="Ask anything about the live match"
          description="Try a suggested question above for instant stats straight from the database."
        />
      ) : (
        <ul className="space-y-3" aria-label="Ask the match answers">
          {items.map((item) => (
            <li
              key={item.id}
              className={`rounded-card border p-4 text-sm shadow-soft ${
                item.isRefusal
                  ? 'border-[var(--accent-amber)]/40 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]'
                  : 'kb-card text-fg'
              }`}
            >
              <p className={`text-xs font-bold uppercase tracking-wide ${item.isRefusal ? 'opacity-80' : 'text-muted'}`}>
                {item.question}
              </p>
              <p className="mt-1.5 break-words leading-relaxed">{item.answer}</p>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
