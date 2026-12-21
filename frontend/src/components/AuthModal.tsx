import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { useAuth } from '../context/AuthContext';
import { ThemeToggle } from './ThemeToggle';

interface AuthModalProps {
  mode: 'login' | 'signup';
  onModeChange: (mode: 'login' | 'signup') => void;
  onClose: () => void;
}

export function AuthModal({ mode, onModeChange, onClose }: AuthModalProps) {
  const { login, signup } = useAuth();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onClose]);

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
      className="fixed inset-0 z-50 flex items-center justify-center bg-[#0f0c24]/60 p-4 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-labelledby="auth-dialog-title"
    >
      <div className="kb-card kb-modal-in w-full max-w-md rounded-panel p-6 sm:p-7">
        <div className="flex items-center justify-between gap-2">
          <div className="inline-flex rounded-xl border border-line bg-cardSubtle p-1" role="group" aria-label="Auth mode">
            <button
              type="button"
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

        <div className="mt-6 text-center">
          <div
            className="mx-auto flex h-12 w-12 items-center justify-center rounded-full text-white shadow-soft"
            style={{ background: 'linear-gradient(135deg, var(--btn-from), var(--btn-to))' }}
            aria-hidden="true"
          >
            <svg className="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
              <polyline points="2 12 6 12 9 4 14 20 17 12 22 12" />
            </svg>
          </div>
          <h2 id="auth-dialog-title" className="mt-3 text-xl font-extrabold text-fg">
            {mode === 'login' ? 'Welcome Back' : 'Join Krikbuzz Live'}
          </h2>
          <p className="mt-1 text-sm text-muted">
            Predict overs, climb the leaderboard, and join live match chat.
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
                placeholder="Virat Fan"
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
            className="kb-btn-primary w-full rounded-xl px-4 py-3 text-sm font-bold disabled:cursor-not-allowed disabled:opacity-60"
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
    </div>
  );
}
