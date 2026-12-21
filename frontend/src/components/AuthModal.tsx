import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { useAuth } from '../context/AuthContext';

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
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-labelledby="auth-dialog-title"
    >
      <div className="w-full max-w-md rounded-2xl border border-emerald-800/70 bg-[#0B1512] p-6 shadow-2xl">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 id="auth-dialog-title" className="text-xl font-bold text-slate-50">
              {mode === 'login' ? 'Sign in to Krikbuzz Live' : 'Create your fan account'}
            </h2>
            <p className="mt-1 text-sm text-slate-300">
              Predict overs, climb the leaderboard, and join live match chat.
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-lg p-1.5 text-slate-300 hover:bg-emerald-900/50 hover:text-white"
          >
            ✕
          </button>
        </div>

        <form onSubmit={handleSubmit} className="mt-5 space-y-4" noValidate>
          {mode === 'signup' && (
            <div>
              <label htmlFor="auth-name" className="block text-sm font-medium text-slate-200">
                Display name
              </label>
              <input
                id="auth-name"
                type="text"
                autoComplete="name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                maxLength={120}
                required
                className="mt-1.5 w-full rounded-lg border border-emerald-800/80 bg-[#070D0B] px-3 py-2.5 text-sm text-slate-100 placeholder-slate-400 focus:border-emerald-400"
                placeholder="Virat Fan"
              />
            </div>
          )}

          <div>
            <label htmlFor="auth-email" className="block text-sm font-medium text-slate-200">
              Email address
            </label>
            <input
              id="auth-email"
              type="email"
              autoComplete="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
              className="mt-1.5 w-full rounded-lg border border-emerald-800/80 bg-[#070D0B] px-3 py-2.5 text-sm text-slate-100 placeholder-slate-400 focus:border-emerald-400"
              placeholder="fan@example.com"
            />
          </div>

          <div>
            <label htmlFor="auth-password" className="block text-sm font-medium text-slate-200">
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
              className="mt-1.5 w-full rounded-lg border border-emerald-800/80 bg-[#070D0B] px-3 py-2.5 text-sm text-slate-100 placeholder-slate-400 focus:border-emerald-400"
              placeholder="At least 6 characters"
            />
          </div>

          {error && (
            <div role="alert" className="rounded-lg border border-red-500/40 bg-red-950/40 px-3 py-2 text-sm text-red-200">
              {error}
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="w-full rounded-lg bg-emerald-500 px-4 py-2.5 text-sm font-bold text-[#052e16] transition hover:bg-emerald-400 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting
              ? mode === 'login'
                ? 'Signing in...'
                : 'Creating account...'
              : mode === 'login'
                ? 'Sign in'
                : 'Sign up'}
          </button>
        </form>

        <p className="mt-5 text-center text-sm text-slate-300">
          {mode === 'login' ? "New to Krikbuzz Live? " : 'Already have an account? '}
          <button
            type="button"
            onClick={() => {
              setError(null);
              onModeChange(mode === 'login' ? 'signup' : 'login');
            }}
            className="font-semibold text-amber-400 underline-offset-2 hover:underline"
          >
            {mode === 'login' ? 'Create account' : 'Sign in'}
          </button>
        </p>
      </div>
    </div>
  );
}
