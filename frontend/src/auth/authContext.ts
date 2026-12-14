import { createContext } from 'react';
import type { CurrentUser } from '../lib/auth';

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous' | 'error';

export interface AuthContextValue {
  status: AuthStatus;
  user: CurrentUser | null;
  error: string | null;
  signIn: (username: string, password: string) => Promise<CurrentUser>;
  signUp: (username: string, password: string) => Promise<CurrentUser>;
  signOut: () => Promise<void>;
  refresh: () => Promise<void>;
  clearError: () => void;
}

export const AuthContext = createContext<AuthContextValue | null>(null);
