import { useEffect, useRef, useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { useAuth } from '../context/AuthContext';
import { CricketBall } from './CricketAssets';
import { ThemeToggle } from './ThemeToggle';

interface AuthModalProps {
  mode: 'login' | 'signup';
  onModeChange: (mode: 'login' | 'signup') => void;
  onClose: () => void;
}

const PREVIEW_BARS = [
  { label: 'Sub-second live WS', pct: '92%', bg: 'linear-gradient(90deg, #1e6bff 0%, #06b6d4 100%)' },
  { label: 'Predict overs & rank', pct: '76%', bg: 'linear-gradient(90deg, #ff7a1a 0%, #ffc21a 100%)' },
  { label: 'AI Ask & commentary', pct: '86%', bg: 'linear-gradient(90deg, #be1277 0%, #e11d8f 100%)' },
];

export function AuthModal({ mode, onModeChange, onClose }: AuthModalProps) {
  const { login, signup } = useAuth();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    const previousFocus = document.activeElement as HTMLElement | null;
    const container = dialogRef.current;
    const firstInput = container?.querySelector<HTMLElement>('input');
    firstInput?.focus();

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onCloseRef.current();
        return;
      }
      if (e.key === 'Tab' && container) {
        const focusables = Array.from(
          container.querySelectorAll<HTMLElement>(
            'button:not([disabled]), input:not([disabled]), [tabindex]:not([tabindex="-1"])'
          )
        );
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
      previousFocus?.focus();
    };
  }, []);

  const validate = (): string | null => {
    if (mode === 'signup' && name.trim().length < 1) {
      return 'Please enter your name.';
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) {
      return 'Please enter a valid email address.';
    }
    if (password.length < 6) {
      return 'Password must be at least 6 characters.';
    }
    return null;
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    const validationErr = validate();
    if (validationErr) {
      setError(validationErr);
      return;
    }
    setError(null);
    setSubmitting(true);
    try {
      if (mode === 'login') {
        await login(email.trim(), password);
      } else {
        await signup(email.trim(), password, name.trim());
      }
      onClose();
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'EMAIL_EXISTS') {
          setError('An account with that email already exists. Try signing in.');
        } else if (err.code === 'INVALID_CREDENTIALS') {
          setError('Invalid email or password.');
        } else {
          setError(err.message);
        }
      } else {
        setError('Something went wrong. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-[#060d1f]/65 p-3 backdrop-blur-md sm:p-6"
      role="dialog"
      aria-modal="true"
      aria-labelledby="auth-dialog-title"
    >
      <div
        ref={dialogRef}
        className="kb-card kb-modal-in grid w-full max-w-4xl grid-cols-1 overflow-hidden rounded-[26px] md:grid-cols-[1.08fr_1fr]"
      >
        {/* Left showcase panel — clearly differentiates Login/Signup from the live match home screen */}
        <div
          className="relative hidden flex-col justify-between overflow-hidden p-7 text-[#f4f7ff] md:flex"
          style={{
            background:
              'radial-gradient(ellipse 65% 55% at 10% 8%, rgba(30,107,255,0.52), transparent 65%), radial-gradient(ellipse 55% 48% at 92% 90%, rgba(184,243,43,0.34), transparent 62%), radial-gradient(ellipse 50% 40% at 88% 12%, rgba(225,29,143,0.28), transparent 60%), linear-gradient(155deg, #070d1d 0%, #0e1a3a 58%, #0a142d 100%)',
          }}
        >
          <div>
            <div className="flex items-center gap-2.5">
              <CricketBall size={28} />
              <span className="kb-display text-2xl tracking-wide text-[#f4f7ff]">
                Krikbuzz <span className="text-[#b8f32b]">Live</span>
              </span>
            </div>
            <p className="mt-1.5 text-[11px] font-bold uppercase tracking-[0.2em] text-[#9eb2de]">
              Live · Predict · Compete · Chat
            </p>

            <h2 className="kb-display mt-7 text-4xl leading-[0.95] text-white">
              Your Seat in the
              <span className="block text-[#b8f32b]">Match Centre</span>
            </h2>
            <p className="mt-3 max-w-xs text-sm leading-relaxed text-[#c6d4f2]">
              Unlock over-by-over predictions, climb the live leaderboard, and join AI-moderated fan chat.
            </p>
          </div>

          <div className="my-6 rounded-2xl border border-white/15 bg-white/10 p-4 backdrop-blur-md">
            <div className="mb-3 flex items-center justify-between">
              <span className="text-[11px] font-bold uppercase tracking-wider text-[#d9e4fb]">
                Matchday Features
              </span>
              <span className="inline-flex items-center gap-1 rounded-full bg-[#b8f32b] px-2 py-0.5 text-[10px] font-extrabold text-[#0a0f1f]">
                <span className="h-1.5 w-1.5 rounded-full bg-[#0a0f1f]" aria-hidden="true" />
                LIVE
              </span>
            </div>
            <div className="space-y-3">
              {PREVIEW_BARS.map((bar) => (
                <div key={bar.label}>
                  <div className="mb-1 flex justify-between text-[11px] font-semibold text-[#e6eeff]">
                    <span>{bar.label}</span>
                  </div>
                  <div className="h-2.5 w-full overflow-hidden rounded-full bg-white/15">
                    <div
                      className="h-full rounded-full"
                      style={{ width: bar.pct, background: bar.bg }}
                    />
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="flex items-center justify-between gap-3">
            <span className="text-xs font-medium text-[#9eb2de]">
              Royal Hawks vs Storm Riders
            </span>
            <div className="h-12 w-12 overflow-hidden rounded-xl border border-white/25 bg-white shadow-soft">
              <img
                src="/images/cricket-kit-3d.jpg"
                alt=""
                aria-hidden="true"
                loading="lazy"
                decoding="async"
                draggable={false}
                className="h-full w-full scale-[1.08] select-none object-cover"
              />
            </div>
          </div>
        </div>

        {/* Right glass form panel */}
        <div className="flex flex-col justify-between bg-white/90 p-6 text-[#0a0f1f] backdrop-blur-xl sm:p-8 dark:bg-[#121b35]/95 dark:text-[#f4f7ff]">
          <div>
            <div className="flex items-center justify-between gap-2">
              <div
                className="inline-flex rounded-xl border border-line bg-cardSubtle p-1"
                role="group"
                aria-label="Auth mode"
              >
                <button
                  type="button"
                  aria-pressed={mode === 'login'}
                  onClick={() => {
                    setError(null);
                    onModeChange('login');
                  }}
                  className={`rounded-lg px-3.5 py-1.5 text-xs font-bold transition ${
                    mode === 'login' ? 'kb-btn-primary' : 'text-muted hover:text-fg'
                  }`}
                >
                  Log in
                </button>
                <button
                  type="button"
                  aria-pressed={mode === 'signup'}
                  onClick={() => {
                    setError(null);
                    onModeChange('signup');
                  }}
                  className={`rounded-lg px-3.5 py-1.5 text-xs font-bold transition ${
                    mode === 'signup' ? 'kb-btn-primary' : 'text-muted hover:text-fg'
                  }`}
                >
                  Sign up
                </button>
              </div>

              <div className="flex items-center gap-1.5">
                <ThemeToggle />
                <button
                  type="button"
                  onClick={onClose}
                  aria-label="Close dialog"
                  className="flex h-8 w-8 items-center justify-center rounded-full border border-line bg-cardSubtle text-sm font-bold text-muted hover:text-fg"
                >
                  ✕
                </button>
              </div>
            </div>

            <div className="mt-6">
              <div className="mb-3 flex items-center gap-2 md:hidden">
                <CricketBall size={24} />
                <span className="kb-display text-lg text-fg">Krikbuzz Live</span>
              </div>
              <h2 id="auth-dialog-title" className="kb-display text-3xl text-fg">
                {mode === 'login' ? 'Welcome Back' : 'Create Fan Account'}
              </h2>
              <p className="mt-1 text-sm text-muted">
                {mode === 'login'
                  ? 'Sign in to predict overs, track your rank, and chat live.'
                  : 'Join the match centre in seconds — free forever.'}
              </p>
            </div>

            <form onSubmit={handleSubmit} className="mt-6 space-y-4" noValidate>
              {mode === 'signup' && (
                <div>
                  <label htmlFor="auth-name" className="block text-xs font-bold uppercase tracking-wider text-muted">
                    Display Name
                  </label>
                  <input
                    id="auth-name"
                    type="text"
                    autoComplete="name"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    maxLength={120}
                    required
                    className="kb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                    placeholder="Hawk Fan"
                  />
                </div>
              )}

              <div>
                <label htmlFor="auth-email" className="block text-xs font-bold uppercase tracking-wider text-muted">
                  Email Address
                </label>
                <input
                  id="auth-email"
                  type="email"
                  autoComplete="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  required
                  className="kb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                  placeholder="fan@example.com"
                />
              </div>

              <div>
                <label htmlFor="auth-password" className="block text-xs font-bold uppercase tracking-wider text-muted">
                  Password
                </label>
                <input
                  id="auth-password"
                  type="password"
                  autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  minLength={6}
                  required
                  className="kb-input mt-1.5 w-full rounded-xl px-3.5 py-2.5 text-sm"
                  placeholder="At least 6 characters"
                />
              </div>

              {error && (
                <div
                  role="alert"
                  className="rounded-xl border border-[var(--accent-red)]/35 bg-[var(--accent-red-soft)] px-3.5 py-2.5 text-sm font-medium text-[var(--accent-red-text)]"
                >
                  {error}
                </div>
              )}

              <button
                type="submit"
                disabled={submitting}
                className="kb-btn-primary w-full rounded-xl px-4 py-3 text-sm font-extrabold disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting
                  ? mode === 'login'
                    ? 'Signing in...'
                    : 'Creating account...'
                  : mode === 'login'
                    ? 'Sign In →'
                    : 'Create Account →'}
              </button>
            </form>
          </div>

          <div className="mt-5 flex items-center justify-between gap-2 border-t border-line pt-4 text-xs">
            <button
              type="button"
              onClick={onClose}
              className="font-semibold text-muted underline-offset-2 hover:text-fg hover:underline"
            >
              Continue watching as guest
            </button>
            <button
              type="button"
              onClick={() => {
                setError(null);
                onModeChange(mode === 'login' ? 'signup' : 'login');
              }}
              className="font-bold text-[var(--accent-indigo)] hover:underline dark:text-[#7dd3fc]"
            >
              {mode === 'login' ? 'Need an account?' : 'Have an account?'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
