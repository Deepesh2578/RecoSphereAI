import type { ReactNode } from 'react';
import { Link, Navigate, useLocation } from 'react-router';
import { useAuth } from '../auth/useAuth';

/**
 * Gates a page behind an authenticated session. The backend remains the
 * authority; this only avoids rendering private UI to signed-out visitors.
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { status, error, refresh } = useAuth();
  const location = useLocation();

  if (status === 'loading') {
    return (
      <p role="status" className="text-sm text-slate-400">
        Checking your session…
      </p>
    );
  }

  if (status === 'error') {
    return (
      <div
        role="alert"
        className="space-y-3 rounded-xl border border-red-500/30 bg-red-500/10 p-4 text-sm text-red-200"
      >
        <p>{error ?? 'The session could not be checked.'}</p>
        <button
          type="button"
          onClick={() => void refresh()}
          className="rounded-lg border border-red-400/40 px-3 py-1.5 font-medium text-red-100 hover:border-red-300"
        >
          Retry
        </button>
      </div>
    );
  }

  if (status === 'anonymous') {
    const from = `${location.pathname}${location.search}`;
    return <Navigate to="/login" replace state={{ from }} />;
  }

  return <>{children}</>;
}

/** ADMIN-only UI shell. Admin API calls are separately authorized server-side. */
export function RequireAdmin({ children }: { children: ReactNode }) {
  const { status, user, refresh, error } = useAuth();

  if (status === 'loading') {
    return (
      <p role="status" className="text-sm text-slate-400">
        Checking your session…
      </p>
    );
  }

  if (status === 'error') {
    return (
      <div
        role="alert"
        className="space-y-3 rounded-xl border border-red-500/30 bg-red-500/10 p-4 text-sm text-red-200"
      >
        <p>{error ?? 'The session could not be checked.'}</p>
        <button
          type="button"
          onClick={() => void refresh()}
          className="rounded-lg border border-red-400/40 px-3 py-1.5 font-medium text-red-100 hover:border-red-300"
        >
          Retry
        </button>
      </div>
    );
  }

  if (status !== 'authenticated') {
    return <Navigate to="/login" replace state={{ from: '/admin' }} />;
  }

  if (user?.role !== 'ADMIN') {
    return (
      <div className="space-y-3 rounded-xl border border-amber-500/30 bg-amber-500/10 p-4 text-sm text-amber-100">
        <p>Administrator access is required for this page.</p>
        <Link to="/" className="font-medium text-amber-200 underline">
          Return home
        </Link>
      </div>
    );
  }

  return <>{children}</>;
}
