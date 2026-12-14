import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { useAuth } from '../auth/useAuth';
import { ApiError, describeApiError } from '../lib/api';
import { MAX_PASSWORD_LENGTH, validateRegistration } from '../lib/auth';

const inputClass =
  'w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 placeholder:text-slate-500 focus:border-cyan-400 focus:outline-none';
const primaryButtonClass =
  'rounded-lg bg-cyan-500 px-4 py-2 text-sm font-semibold text-slate-950 transition-colors hover:bg-cyan-400 disabled:cursor-not-allowed disabled:opacity-60';

export function RegisterPage() {
  const { signUp, status, user } = useAuth();
  const navigate = useNavigate();

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [fieldErrors, setFieldErrors] = useState<{
    username?: string | null;
    password?: string | null;
    confirmation?: string | null;
  }>({});
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting) return;

    const validation = validateRegistration(username, password, confirmation);
    setFieldErrors(validation);
    if (validation.username || validation.password || validation.confirmation) {
      return;
    }

    setSubmitting(true);
    setError(null);
    try {
      await signUp(username.trim(), password);
      navigate('/profile', { replace: true });
    } catch (failure) {
      setError(
        failure instanceof ApiError
          ? failure.message
          : failure instanceof Error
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
          Create an account
        </h1>
        <p className="text-sm leading-relaxed text-slate-400">
          Only a username and an adaptive password hash are stored. No email
          address, profile PII, or behavioral history is collected.
        </p>
      </header>

      <form
        onSubmit={handleSubmit}
        className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/40 p-5"
        noValidate
      >
        <div className="space-y-1">
          <label
            htmlFor="register-username"
            className="text-sm font-medium text-slate-300"
          >
            Username
          </label>
          <input
            id="register-username"
            name="username"
            autoComplete="username"
            required
            value={username}
            onChange={(event) => setUsername(event.target.value)}
            aria-invalid={Boolean(fieldErrors.username)}
            className={inputClass}
          />
          <p className="text-xs text-slate-500">
            3–32 letters, digits, dots, dashes, or underscores.
          </p>
          {fieldErrors.username ? (
            <p className="text-xs text-red-300">{fieldErrors.username}</p>
          ) : null}
        </div>

        <div className="space-y-1">
          <label
            htmlFor="register-password"
            className="text-sm font-medium text-slate-300"
          >
            Password
          </label>
          <input
            id="register-password"
            name="password"
            type="password"
            autoComplete="new-password"
            required
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            aria-invalid={Boolean(fieldErrors.password)}
            className={inputClass}
          />
          <p className="text-xs text-slate-500">
            12–{MAX_PASSWORD_LENGTH} characters. Use a long, unique passphrase.
          </p>
          {fieldErrors.password ? (
            <p className="text-xs text-red-300">{fieldErrors.password}</p>
          ) : null}
        </div>

        <div className="space-y-1">
          <label
            htmlFor="register-confirmation"
            className="text-sm font-medium text-slate-300"
          >
            Confirm password
          </label>
          <input
            id="register-confirmation"
            name="confirmation"
            type="password"
            autoComplete="new-password"
            required
            value={confirmation}
            onChange={(event) => setConfirmation(event.target.value)}
            aria-invalid={Boolean(fieldErrors.confirmation)}
            className={inputClass}
          />
          {fieldErrors.confirmation ? (
            <p className="text-xs text-red-300">{fieldErrors.confirmation}</p>
          ) : null}
        </div>

        {error ? (
          <p role="alert" className="text-sm text-red-300">
            {error}
          </p>
        ) : null}

        <button type="submit" disabled={submitting} className={primaryButtonClass}>
          {submitting ? 'Creating account…' : 'Create account'}
        </button>
      </form>

      <p className="text-sm text-slate-400">
        Already registered?{' '}
        <Link to="/login" className="font-medium text-cyan-300 underline">
          Sign in
        </Link>
        .
      </p>
    </div>
  );
}
