import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router';
import { useAuth } from '../auth/useAuth';
import { ApiError, describeApiError } from '../lib/api';

const inputClass =
  'w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 focus:border-cyan-400 focus:outline-none';
const primaryButtonClass =
  'rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400 disabled:cursor-not-allowed disabled:opacity-60';

function safeRedirect(value: unknown): string {
  if (
    typeof value === 'string' &&
    value.startsWith('/') &&
    !value.startsWith('//')
  ) {
    return value;
  }
  return '/profile';
}

export function LoginPage() {
  const { signIn, status, user } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = safeRedirect(
    (location.state as { from?: unknown } | null)?.from,
  );

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting) return;
    setSubmitting(true);
    setError(null);
    try {
      await signIn(username, password);
      navigate(from, { replace: true });
    } catch (failure) {
      setError(
        failure instanceof ApiError
          ? failure.message
          : describeApiError(failure),
      );
    } finally {
      setSubmitting(false);
    }
  }

  if (status === 'authenticated' && user) {
    return (
      <div className="space-y-3 rounded-2xl border border-slate-800 bg-slate-900/40 p-6">
        <h1 className="text-2xl font-bold text-slate-50">Already signed in</h1>
        <p className="text-sm text-slate-400">
          You are signed in as <strong>{user.username}</strong>.
        </p>
        <Link to="/profile" className="text-sm font-medium text-cyan-300 underline">
          Go to your profile
        </Link>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-md space-y-6">
      <header className="space-y-2">
        <p className="text-sm font-semibold uppercase tracking-[0.2em] text-cyan-400">
          Phase 7 · Account
        </p>
        <h1 className="text-3xl font-bold tracking-tight text-slate-50">
          Sign in
        </h1>
        <p className="text-sm leading-relaxed text-slate-400">
          Sign in to keep explicit preferences and feedback across visits. Your
          recommendations use only what you choose to save here.
        </p>
      </header>

      <form
        onSubmit={handleSubmit}
        className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/40 p-5"
      >
        <div className="space-y-1">
          <label htmlFor="login-username" className="text-sm font-medium text-slate-300">
            Username
          </label>
          <input
            id="login-username"
            name="username"
            autoComplete="username"
            required
            value={username}
            onChange={(event) => setUsername(event.target.value)}
            className={inputClass}
          />
        </div>

        <div className="space-y-1">
          <label htmlFor="login-password" className="text-sm font-medium text-slate-300">
            Password
          </label>
          <input
            id="login-password"
            name="password"
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            className={inputClass}
          />
        </div>

        {error ? (
          <p role="alert" className="text-sm text-red-300">
            {error}
          </p>
        ) : null}

        <button type="submit" disabled={submitting} className={primaryButtonClass}>
          {submitting ? 'Signing in…' : 'Sign in'}
        </button>
      </form>

      <p className="text-sm text-slate-400">
        No account yet?{' '}
        <Link to="/register" className="font-medium text-cyan-300 underline">
          Create one
        </Link>
        .
      </p>
    </div>
  );
}
