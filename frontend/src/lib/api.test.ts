import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

beforeEach(() => {
  vi.resetModules();
  vi.stubGlobal('document', { cookie: '' });
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('requestJson', () => {
  it('sends GET requests without bootstrapping a CSRF token', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(jsonResponse({ content: [], totalElements: 0 }));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    const body = await requestJson<{ totalElements: number }>(
      '/api/v1/catalog',
    );

    expect(body.totalElements).toBe(0);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/catalog');
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe('GET');
    expect(init.credentials).toBe('same-origin');
    expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBeUndefined();
  });

  it('bootstraps the CSRF cookie and sends the header on mutations', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(null, {
          status: 204,
          headers: { 'set-cookie': 'XSRF-TOKEN=token%2Bvalue; Path=/' },
        }),
      )
      .mockResolvedValueOnce(jsonResponse({ id: 'user-1' }, 201));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    await requestJson('/api/v1/auth/register', {
      method: 'POST',
      body: { username: 'alice' },
    });

    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/auth/csrf');

    const [path, init] = fetchMock.mock.calls[1] as [string, RequestInit];
    expect(path).toBe('/api/v1/auth/register');
    expect(init.method).toBe('POST');
    const headers = init.headers as Record<string, string>;
    expect(headers['X-XSRF-TOKEN']).toBe('token+value');
    expect(headers['Content-Type']).toBe('application/json');
  });

  it('reuses an existing readable CSRF cookie without another request', async () => {
    vi.stubGlobal('document', { cookie: 'theme=dark; XSRF-TOKEN=abc123' });
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    await requestJson('/api/v1/auth/logout', { method: 'POST' });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe(
      'abc123',
    );
  });

  it('prefers the current cookie after the server rotates the token', async () => {
    const documentStub = { cookie: 'XSRF-TOKEN=before-login' };
    vi.stubGlobal('document', documentStub);
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    await requestJson('/api/v1/auth/logout', { method: 'POST' });
    documentStub.cookie = 'XSRF-TOKEN=after-login';
    await requestJson('/api/v1/users/me/feedback', {
      method: 'POST',
      body: { itemId: 'item-1', action: 'LIKE' },
    });

    const first = fetchMock.mock.calls[0][1] as RequestInit;
    const second = fetchMock.mock.calls[1][1] as RequestInit;
    expect((first.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe(
      'before-login',
    );
    expect((second.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe(
      'after-login',
    );
  });

  it('refreshes a stale token and retries a mutation once after 403', async () => {
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=stale' });
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(new Response(null, { status: 403 }))
      .mockResolvedValueOnce(
        new Response(null, {
          status: 204,
          headers: { 'set-cookie': 'XSRF-TOKEN=fresh; Path=/' },
        }),
      )
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    await expect(
      requestJson('/api/v1/users/me/preferences', {
        method: 'DELETE',
      }),
    ).resolves.toBeUndefined();

    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/auth/csrf');
    const retry = fetchMock.mock.calls[2][1] as RequestInit;
    expect((retry.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe(
      'fresh',
    );
  });

  it('encodes form bodies for the login endpoint', async () => {
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=token' });
    const fetchMock = vi
      .fn()
      .mockResolvedValue(jsonResponse({ id: 'u', username: 'alice', role: 'USER' }));
    vi.stubGlobal('fetch', fetchMock);

    const { requestJson } = await import('./api');
    await requestJson('/api/v1/auth/login', {
      method: 'POST',
      form: { username: 'alice', password: 'correct horse battery staple' },
    });

    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect((init.headers as Record<string, string>)['Content-Type']).toBe(
      'application/x-www-form-urlencoded',
    );
    expect(init.body).toBe(
      'username=alice&password=correct+horse+battery+staple',
    );
  });

  it('returns undefined for a 204 response', async () => {
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=token' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

    const { requestJson } = await import('./api');
    await expect(
      requestJson('/api/v1/users/me/preferences', { method: 'DELETE' }),
    ).resolves.toBeUndefined();
  });

  it('maps the backend error envelope including field errors', async () => {
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=token' });
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          {
            status: 409,
            error: 'Conflict',
            message: 'That username is already taken',
            path: '/api/v1/auth/register',
            fieldErrors: [{ field: 'username', message: 'taken' }],
          },
          409,
        ),
      ),
    );

    const { requestJson, ApiError } = await import('./api');
    const failure = await requestJson('/api/v1/auth/register', {
      method: 'POST',
      body: { username: 'alice' },
    }).catch((error: unknown) => error);

    expect(failure).toBeInstanceOf(ApiError);
    const apiError = failure as InstanceType<typeof ApiError>;
    expect(apiError.status).toBe(409);
    expect(apiError.message).toBe('That username is already taken');
    expect(apiError.fieldErrors).toEqual([
      { field: 'username', message: 'taken' },
    ]);
  });

  it('uses a status-based message for non-JSON failures', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('nope', { status: 500 })));

    const { requestJson, ApiError } = await import('./api');
    const failure = await requestJson('/api/v1/catalog').catch(
      (error: unknown) => error,
    );

    expect(failure).toBeInstanceOf(ApiError);
    expect((failure as InstanceType<typeof ApiError>).message).toContain(
      'could not complete',
    );
  });

  it('reports an unreachable backend as status 0', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('fetch failed')));

    const { requestJson, ApiError } = await import('./api');
    const failure = await requestJson('/api/v1/catalog').catch(
      (error: unknown) => error,
    );

    expect(failure).toBeInstanceOf(ApiError);
    expect((failure as InstanceType<typeof ApiError>).status).toBe(0);
    expect((failure as InstanceType<typeof ApiError>).message).toContain(
      'backend could not be reached',
    );
  });
});
