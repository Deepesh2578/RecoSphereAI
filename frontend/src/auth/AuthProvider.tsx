import { useCallback, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { describeApiError } from '../lib/api';
import {
  fetchCurrentUser,
  login as loginRequest,
  logout as logoutRequest,
  register as registerRequest,
  type CurrentUser,
} from '../lib/auth';
import { AuthContext, type AuthStatus } from './authContext';

/**
 * Holds the current session state. The session itself is a server-side cookie;
 * no token is ever placed in localStorage or sessionStorage.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>('loading');
  const [user, setUser] = useState<CurrentUser | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    try {
      const current = await fetchCurrentUser();
      setUser(current);
      setStatus(current ? 'authenticated' : 'anonymous');
      setError(null);
    } catch (failure) {
      setUser(null);
      setStatus('error');
      setError(describeApiError(failure));
    }
  }, []);

  useEffect(() => {
    let active = true;
    fetchCurrentUser()
      .then((current) => {
        if (!active) return;
        setUser(current);
        setStatus(current ? 'authenticated' : 'anonymous');
        setError(null);
      })
      .catch((failure: unknown) => {
        if (!active) return;
        setUser(null);
        setStatus('error');
        setError(describeApiError(failure));
      });
    return () => {
      active = false;
    };
  }, []);

  const signIn = useCallback(async (username: string, password: string) => {
    const current = await loginRequest({ username, password });
    setUser(current);
    setStatus('authenticated');
    setError(null);
    return current;
  }, []);

  const signUp = useCallback(
    async (username: string, password: string) => {
      await registerRequest({ username, password });
      try {
        return await signIn(username, password);
      } catch (failure) {
        throw new Error(
          `Your account was created, but automatic sign-in failed: ${describeApiError(
            failure,
          )} Try signing in from the login page.`,
          { cause: failure },
        );
      }
    },
    [signIn],
  );

  const signOut = useCallback(async () => {
    try {
      await logoutRequest();
    } catch (failure) {
      // The local view is cleared regardless; a failed request means the
      // server could not confirm the session invalidation.
      setError(describeApiError(failure));
    }
    setUser(null);
    setStatus('anonymous');
  }, []);

  const clearError = useCallback(() => setError(null), []);

  const value = useMemo(
    () => ({
      status,
      user,
      error,
      signIn,
      signUp,
      signOut,
      refresh,
      clearError,
    }),
    [status, user, error, signIn, signUp, signOut, refresh, clearError],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
