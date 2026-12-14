import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  deleteAccount,
  fetchCurrentUser,
  login,
  logout,
  register,
  validateRegistration,
} from './auth';
import { ApiError } from './api';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

beforeEach(() => {
  vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=test-token' });
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('authentication client', () => {
  it('submits form-encoded credentials with the CSRF header', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(jsonResponse({ id: 'u1', username: 'alice', role: 'USER' }));
    vi.stubGlobal('fetch', fetchMock);

    const user = await login({ username: ' alice ', password: 'long password' });

    expect(user.username).toBe('alice');
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/auth/login');
    expect(init.method).toBe('POST');
    expect(init.body).toBe('username=alice&password=long+password');
    expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe(
      'test-token',
    );
  });

  it('returns null for the current user when the session is missing', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse({ status: 401, message: 'Authentication required' }, 401),
      ),
    );

    await expect(fetchCurrentUser()).resolves.toBeNull();
  });

  it('returns the current user when authenticated', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse({ id: 'u1', username: 'alice', role: 'ADMIN' }),
      ),
    );

    await expect(fetchCurrentUser()).resolves.toEqual({
      id: 'u1',
      username: 'alice',
      role: 'ADMIN',
    });
  });

  it('surfaces a duplicate username conflict', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          { status: 409, message: 'That username is already taken' },
          409,
        ),
      ),
    );

    const failure = await register({
      username: 'alice',
      password: 'long password',
    }).catch((error: unknown) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect((failure as ApiError).status).toBe(409);
    expect((failure as ApiError).message).toBe('That username is already taken');
  });

  it('posts logout and account deletion with CSRF protection', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await logout();
    await deleteAccount('current password');

    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/auth/logout');
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe('POST');
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/users/me');
    const deleteInit = fetchMock.mock.calls[1][1] as RequestInit;
    expect(deleteInit.method).toBe('DELETE');
    expect(deleteInit.body).toBe('{"password":"current password"}');
  });

  it('rejects a deleted session on the next current-user request', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response(null, { status: 401 })),
    );

    await expect(fetchCurrentUser()).resolves.toBeNull();
  });
});

describe('registration validation', () => {
  it('accepts a valid username and matching password', () => {
    expect(
      validateRegistration('alice', 'correct horse battery staple', 'correct horse battery staple'),
    ).toEqual({ username: null, password: null, confirmation: null });
  });

  it('explains invalid username, short password, and mismatched confirmation', () => {
    const result = validateRegistration('bad name', 'short', 'different');
    expect(result.username).toContain('3-32');
    expect(result.password).toContain('at least 12');
    expect(result.confirmation).toContain('do not match');
  });

  it('rejects passwords over the maximum length', () => {
    const long = 'x'.repeat(65);
    expect(validateRegistration('alice', long, long).password).toContain(
      'at most 64',
    );
  });
});
