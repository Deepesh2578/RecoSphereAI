export interface ApiFieldError {
  field: string;
  message: string;
}

/** An error returned by the backend, or a transport failure with status 0. */
export class ApiError extends Error {
  readonly status: number;
  readonly fieldErrors: ApiFieldError[];

  constructor(status: number, message: string, fieldErrors: ApiFieldError[] = []) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  form?: Record<string, string>;
  signal?: AbortSignal;
}

interface ErrorEnvelope {
  message?: unknown;
  fieldErrors?: unknown;
}

const CSRF_COOKIE = 'XSRF-TOKEN';
const CSRF_HEADER = 'X-XSRF-TOKEN';
const CSRF_PATH = '/api/v1/auth/csrf';

let cachedCsrfToken: string | null = null;

function readCsrfCookie(): string | null {
  if (typeof document === 'undefined') {
    return null;
  }
  const entry = document.cookie
    .split(';')
    .map((part) => part.trim())
    .find((part) => part.startsWith(`${CSRF_COOKIE}=`));
  if (!entry) {
    return null;
  }
  try {
    return decodeURIComponent(entry.slice(CSRF_COOKIE.length + 1));
  } catch {
    return null;
  }
}

/**
 * In a browser the token lives in a readable cookie set by the backend. The
 * Set-Cookie fallback only matters where the cookie jar is not available (for
 * example in tests).
 */
function readCsrfSetCookie(response: Response): string | null {
  const header = response.headers.get('set-cookie');
  if (!header) {
    return null;
  }
  const match = new RegExp(`${CSRF_COOKIE}=([^;]+)`).exec(header);
  if (!match) {
    return null;
  }
  try {
    return decodeURIComponent(match[1]);
  } catch {
    return match[1];
  }
}

/**
 * Returns the double-submit CSRF token. The current cookie always wins over the
 * cached value because Spring rotates the token on login and logout; keeping a
 * stale cached token would break the first mutation after authentication.
 *
 * The token is not an authentication credential and is never stored in
 * localStorage.
 */
export async function ensureCsrfToken(forceRefresh = false): Promise<string> {
  if (!forceRefresh) {
    const cookieToken = readCsrfCookie();
    if (cookieToken) {
      cachedCsrfToken = cookieToken;
      return cookieToken;
    }
    if (cachedCsrfToken) {
      return cachedCsrfToken;
    }
  }

  const response = await fetch(CSRF_PATH, {
    headers: { Accept: 'application/json' },
    credentials: 'same-origin',
  });
  if (!response.ok) {
    throw new ApiError(
      response.status,
      'Unable to initialize a secure form token. Reload the page and try again.',
    );
  }

  // When forcing a refresh, trust this response's Set-Cookie over a possibly
  // stale cookie value (important after login/logout rotation).
  const token = forceRefresh
    ? (readCsrfSetCookie(response) ?? readCsrfCookie())
    : (readCsrfCookie() ?? readCsrfSetCookie(response));
  if (!token) {
    throw new ApiError(
      0,
      'The secure form token cookie is missing. Enable cookies for this site and reload.',
    );
  }
  cachedCsrfToken = token;
  return token;
}

/**
 * Drops the in-memory token after authentication state changes. Spring rotates
 * the CSRF token on login and logout, so the next request must re-read it.
 */
export function resetCsrfCache(): void {
  cachedCsrfToken = null;
}

function parseFieldErrors(value: unknown): ApiFieldError[] {
  if (!Array.isArray(value)) {
    return [];
  }
  return value.flatMap((entry) => {
    if (
      typeof entry === 'object' &&
      entry !== null &&
      typeof (entry as ApiFieldError).field === 'string' &&
      typeof (entry as ApiFieldError).message === 'string'
    ) {
      return [
        {
          field: (entry as ApiFieldError).field,
          message: (entry as ApiFieldError).message,
        },
      ];
    }
    return [];
  });
}

function fallbackMessage(status: number): string {
  if (status === 401) return 'Your session has expired. Sign in again.';
  if (status === 403) return 'You do not have permission to perform that action.';
  if (status === 404) return 'The requested resource was not found.';
  if (status === 409) return 'That request conflicts with existing data.';
  if (status === 429) return 'Too many attempts. Wait a moment and try again.';
  if (status >= 500) return 'The server could not complete the request.';
  return 'The request failed.';
}

async function toApiError(response: Response): Promise<ApiError> {
  let message: string | null = null;
  let fieldErrors: ApiFieldError[] = [];
  try {
    const body = (await response.json()) as ErrorEnvelope;
    if (typeof body.message === 'string' && body.message.trim().length > 0) {
      message = body.message;
    }
    fieldErrors = parseFieldErrors(body.fieldErrors);
  } catch {
    // Non-JSON bodies keep the status-based fallback below.
  }
  return new ApiError(
    response.status,
    message ?? fallbackMessage(response.status),
    fieldErrors,
  );
}

/**
 * JSON request with same-origin cookies and automatic CSRF handling for
 * state-changing methods. Returning 204 is represented as undefined.
 */
export async function requestJson<T>(
  path: string,
  options: RequestOptions = {},
): Promise<T> {
  const method = options.method ?? 'GET';
  const headers: Record<string, string> = { Accept: 'application/json' };
  let body: string | undefined;

  if (options.form) {
    headers['Content-Type'] = 'application/x-www-form-urlencoded';
    body = new URLSearchParams(options.form).toString();
  } else if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(options.body);
  }

  if (method !== 'GET') {
    headers[CSRF_HEADER] = await ensureCsrfToken();
  }

  async function send(): Promise<Response> {
    try {
      return await fetch(path, {
        method,
        headers,
        body,
        credentials: 'same-origin',
        signal: options.signal,
      });
    } catch (error) {
      if ((error as { name?: string }).name === 'AbortError') {
        throw error;
      }
      throw new ApiError(
        0,
        'The backend could not be reached. Confirm it is running on port 8081.',
      );
    }
  }

  let response = await send();

  // Login and logout rotate the CSRF token server-side. If a mutation used a
  // stale token, refresh once from the cookie endpoint before giving up. This
  // also covers a token invalidated by a session change in another tab.
  if (!response.ok && response.status === 403 && method !== 'GET') {
    resetCsrfCache();
    try {
      headers[CSRF_HEADER] = await ensureCsrfToken(true);
      response = await send();
    } catch {
      // Keep the original 403 response and its message.
    }
  }

  if (!response.ok) {
    throw await toApiError(response);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

/** Human-readable message that never exposes tokens or request bodies. */
export function describeApiError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 401) {
      return 'Your session has expired. Sign in again.';
    }
    return error.message;
  }
  return 'Something went wrong. Try again.';
}
