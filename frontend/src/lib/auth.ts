import { ApiError, requestJson, resetCsrfCache } from './api';

export interface CurrentUser {
  id: string;
  username: string;
  role: 'USER' | 'ADMIN';
}

export interface RegisteredUser extends CurrentUser {
  createdAt: string;
}

export interface Credentials {
  username: string;
  password: string;
}

export const USERNAME_PATTERN = /^[A-Za-z0-9_.-]{3,32}$/;
export const MIN_PASSWORD_LENGTH = 12;
export const MAX_PASSWORD_LENGTH = 64;

export interface RegistrationValidation {
  username: string | null;
  password: string | null;
  confirmation: string | null;
}

/** Client-side mirror of the backend contract; the server always re-validates. */
export function validateRegistration(
  username: string,
  password: string,
  confirmation: string,
): RegistrationValidation {
  const trimmed = username.trim();
  let usernameError: string | null = null;
  if (trimmed.length === 0) {
    usernameError = 'Choose a username.';
  } else if (!USERNAME_PATTERN.test(trimmed)) {
    usernameError =
      'Use 3-32 letters, digits, dots, dashes, or underscores.';
  }

  let passwordError: string | null = null;
  if (password.length < MIN_PASSWORD_LENGTH) {
    passwordError = `Use at least ${MIN_PASSWORD_LENGTH} characters.`;
  } else if (password.length > MAX_PASSWORD_LENGTH) {
    passwordError = `Use at most ${MAX_PASSWORD_LENGTH} characters.`;
  }

  let confirmationError: string | null = null;
  if (confirmation !== password) {
    confirmationError = 'The passwords do not match.';
  }

  return {
    username: usernameError,
    password: passwordError,
    confirmation: confirmationError,
  };
}

/**
 * Returns the signed-in user, or null when the session is missing or expired.
 * Other failures (for example the backend being down) are rethrown so the UI
 * can distinguish "signed out" from "unavailable".
 */
export async function fetchCurrentUser(
  signal?: AbortSignal,
): Promise<CurrentUser | null> {
  try {
    return await requestJson<CurrentUser>('/api/v1/auth/me', { signal });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return null;
    }
    throw error;
  }
}

export async function login(credentials: Credentials): Promise<CurrentUser> {
  const user = await requestJson<CurrentUser>('/api/v1/auth/login', {
    method: 'POST',
    form: {
      username: credentials.username.trim(),
      password: credentials.password,
    },
  });
  // The server rotates the CSRF token on authentication.
  resetCsrfCache();
  return user;
}

export function register(credentials: Credentials): Promise<RegisteredUser> {
  return requestJson<RegisteredUser>('/api/v1/auth/register', {
    method: 'POST',
    body: {
      username: credentials.username.trim(),
      password: credentials.password,
    },
  });
}

export async function logout(): Promise<void> {
  await requestJson<void>('/api/v1/auth/logout', { method: 'POST' });
  resetCsrfCache();
}

/**
 * Deletes the signed-in account and every preference/feedback row it owns.
 * The catalog and shared embeddings are untouched.
 */
export async function deleteAccount(password: string): Promise<void> {
  await requestJson<void>('/api/v1/users/me', {
    method: 'DELETE',
    body: { password },
  });
}
