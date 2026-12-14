# Authentication and sessions (Phase 10)

RecoSphereAI uses **server-side Spring Security sessions**, not JWTs. A single
opaque `JSESSIONID` cookie identifies a server-side session; no credential,
token, password hash, or role is stored in browser storage.

Development uses `http://127.0.0.1:8081`. The Phase 10 deployment uses
`https://localhost:8443` behind nginx; cookies and state-changing requests are
hardened there as described below.


## Why sessions instead of JWT

| Concern | Session choice |
|---|---|
| Logout | `invalidateHttpSession` destroys the session immediately |
| Invalidation | Deleting the server-side session revokes access at once |
| Session fixation | Spring Security rotates the session id on login |
| Token storage | No access/refresh token to store or leak via JavaScript |
| Complexity | No signing key management, refresh rotation, or revocation list |

The trade-off is that sessions live in the single backend instance's memory.
There is no shared session store, so a multi-instance deployment would need
sticky sessions or Spring Session + Redis. That limitation is documented, not
hidden. JWT was not needed to meet the Phase 7 requirements.

## Endpoints

Base URL for local development: `http://127.0.0.1:8081`.
Base URL for the local deployment: `https://localhost:8443`.

| Method | Path | Auth | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/auth/csrf` | Public | Materialize the CSRF cookie |
| `POST` | `/api/v1/auth/register` | Public | Create a `USER` account |
| `POST` | `/api/v1/auth/login` | Public | Form login, starts a session |
| `POST` | `/api/v1/auth/logout` | Public | Invalidate session and clear cookie |
| `GET` | `/api/v1/auth/me` | Authenticated | Return the current user |

### `GET /api/v1/auth/csrf`

Returns `204 No Content`, sets the readable `XSRF-TOKEN` cookie, and sends
`Cache-Control: no-store`. Call it once before the first state-changing request.
The SPA client also bootstraps the token automatically.

The CSRF token is **not** an authentication credential. It is intentionally
readable by same-origin JavaScript so the SPA can echo it in the
`X-XSRF-TOKEN` header (double-submit cookie pattern). It must never be stored in
`localStorage`.

### `POST /api/v1/auth/register`

JSON body, `Content-Type: application/json`.

```json
{
  "username": "alice",
  "password": "correct horse battery staple"
}
```

Rules:

- Username: 3–32 characters matching `[A-Za-z0-9_.-]`; trimmed and lowercased,
  unique case-insensitively.
- Password: 12–64 characters and at most 72 UTF-8 bytes (BCrypt limit).
- A role in the body is ignored. Registration always creates `USER`.
- No email, display name, or other PII is collected.

Responses:

| Status | Meaning |
|---|---|
| `201` | Created; body is `{ id, username, role, createdAt }` |
| `400` | Validation failure with `fieldErrors` |
| `409` | Username already taken |
| `429` | Registration rate limit exceeded |

Registration does **not** automatically sign the user in. The SPA calls
`login` afterwards so the session is created through the normal login path.

### `POST /api/v1/auth/login`

Form-encoded body (Spring Security form login):

```text
username=alice&password=correct+horse+battery+staple
```

Requires a valid CSRF token. On success returns `200` with
`{ id, username, role }` and a new `JSESSIONID`. The session id is rotated to
prevent session fixation. On failure returns a generic
`401 {"message":"Invalid username or password"}`, whether or not the username
exists. The raw password is never logged.

### `POST /api/v1/auth/logout`

Requires a valid CSRF token. Invalidates the session, clears the security
context, deletes the `JSESSIONID` cookie, and returns `204`.

### `GET /api/v1/auth/me`

Returns `200 { id, username, role }` for an authenticated session. Returns
`401 {"message":"Authentication required"}` when the session is missing or
expired. The SPA treats `401` here as "signed out", not as an error.

## Session cookie

| Attribute | Development default | Deployment (`deploy`) |
|---|---|---|
| Name | `JSESSIONID` | same |
| `HttpOnly` | `true` | `true` (enforced) |
| `SameSite` | `Lax` | `Lax` (enforced lax/strict) |
| `Secure` | `false` (`SESSION_COOKIE_SECURE`) | **`true`** (enforced) |
| Timeout | 30 minutes (`SESSION_TIMEOUT`) | 30 minutes |
| Path | `/` | `/` |

Configuration lives in `application.yml` and is overridden by
`application-deploy.yml`:

```yaml
server:
  servlet:
    session:
      timeout: ${SESSION_TIMEOUT:30m}
      cookie:
        name: JSESSIONID
        http-only: true
        secure: ${SESSION_COOKIE_SECURE:false}
        same-site: lax
```

The `Secure=false` default is a **local HTTP/development exception only**. The
`deploy` profile refuses to start unless cookies are `Secure`, `HttpOnly`, and
`SameSite=lax|strict`.

## CSRF

CSRF protection is enabled with Spring Security's SPA double-submit mode
(`csrf.spa()`); it is never disabled globally.

- Cookie: `XSRF-TOKEN` (readable, `Path=/`, `SameSite=Lax`; `Secure` in
  deployment), header: `X-XSRF-TOKEN`.
- State-changing requests without a matching token receive `403`.
- The token is bootstrapped from `GET /api/v1/auth/csrf` or read from the cookie.
- Requests to `GET` endpoints do not require a token.
- In the `deploy` profile, unsafe requests also require an allowed `Origin` (or
  an allowed `Referer` origin when `Origin` is missing). This check runs before
  CSRF, so a cross-origin request is rejected even if it somehow carries a token.
  Missing, malformed, and disallowed origins all return `403`.

The Vite dev server proxies same-origin `/api` calls to the backend, so the
browser still treats requests as same-origin and `SameSite=Lax` cookies flow
normally. The deployment proxy serves the SPA and `/api` from one origin.

## Rate limiting

An in-memory per-IP fixed-window limiter protects the two credential surfaces:

| Surface | Default | Property |
|---|---|---|
| Login | 10 requests / 60 s / IP | `SECURITY_LOGIN_RATE_LIMIT` |
| Registration | 5 requests / 60 s / IP | `SECURITY_REGISTRATION_RATE_LIMIT` |

Exceeding the limit returns `429` with a `Retry-After` header and a generic
message. Limits are process-local and reset on restart. The map is capped
(`rate-limit-max-keys`) so it cannot grow without bound. This is basic abuse
control, not a distributed rate limiter.

In deployment the client address is taken from the last `X-Forwarded-For` hop
only when the socket peer is the configured trusted proxy. nginx overwrites the
header with the direct peer address, so a client cannot spoof it. Because the
deployment is loopback-only, browsers all appear as `127.0.0.1` and share one
bucket; this is a documented single-host limitation.


## Roles

Two roles exist: `USER` and `ADMIN`. The database constrains the value with a
check constraint. Registration can only create `USER`; there is no API that
accepts a client-supplied role. Admin endpoints additionally use
`@PreAuthorize("hasRole('ADMIN')")`, so a routing mistake cannot silently expose
them.

See [authorization.md](authorization.md) for the route matrix and
[security.md](security.md) for the first-admin bootstrap and threat notes.

## Password storage

Passwords are hashed with Spring Security's `BCryptPasswordEncoder` at strength
12 (`SECURITY_BCRYPT_STRENGTH`, allowed 10–16). Only `password_hash` is stored;
there is no plaintext column, recovery question, or email reset. Password reset
by email is explicitly out of scope for Phase 7.

## Error responses

Authentication and authorization failures use the same JSON envelope as the rest
of the API:

```json
{
  "timestamp": "2026-12-13T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Authentication required",
  "path": "/api/v1/users/me/preferences",
  "fieldErrors": []
}
```

| Status | Meaning |
|---|---|
| `401` | Missing/expired session or bad credentials |
| `403` | Authenticated but not allowed, missing CSRF, or wrong deletion password |
| `429` | Credential rate limit exceeded |

Error messages never include passwords, hashes, session ids, or CSRF tokens.
