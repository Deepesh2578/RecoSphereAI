# Security architecture (Phase 10)

Phase 7 added local identity, authorization, persisted preferences, and
authenticated personalization. Phase 10 adds a **local single-host HTTPS
deployment**: a reverse proxy, local-only TLS, explicit Origin validation,
trusted-proxy handling, least-privilege database roles, fail-fast configuration
validation, request limits, and log redaction.

This is still **not production ready** and is not a security certification. The
deployment target is one trusted local machine; do not expose it to the public
internet. This document describes what exists, what is deliberately excluded, and
the remaining risks.

## Threat model and scope

In scope: a local, single-node deployment used by trusted operators and a small
number of local accounts over loopback HTTPS (`https://localhost:8443`).

Out of scope: public internet exposure, multi-tenant isolation, OAuth/SSO, email
verification, password reset by email, MFA, audit/compliance logging, distributed
sessions, WAF/IDS, and publicly trusted TLS. The generated certificate authority
is local-only.


## Controls

### Identity and credentials

- Local accounts only: username + password. No email or PII.
- Passwords hashed with BCrypt strength 12 (`SECURITY_BCRYPT_STRENGTH`, 10–16).
- Username 3–32 chars, normalized lowercase, unique case-insensitively.
- Password 12–64 chars and ≤72 UTF-8 bytes.
- Only a password hash is stored (`users.password_hash`); the schema has no
  plaintext column.
- Registration cannot assign roles; it always creates `USER`.

### Sessions

- Server-side Spring Security sessions; opaque `JSESSIONID` cookie.
- `HttpOnly`, `SameSite=Lax`; `Secure` configurable, and the `deploy` profile
  requires `Secure=true`, rejects `HttpOnly=false`, and rejects a missing
  `SameSite` policy before the server starts.
- 30-minute idle timeout by default.
- Session id rotated on login (fixation protection).
- Logout invalidates the session, clears authentication, and deletes the cookie.
- No token or credential is stored in `localStorage`/`sessionStorage`.

### CSRF and Origin validation

- CSRF is enabled globally with `csrf.spa()` (double-submit cookie) and is never
  disabled.
- State-changing requests require `X-XSRF-TOKEN`; missing/invalid tokens get
  `403`.
- In deployment the `XSRF-TOKEN` cookie is `Secure`, `SameSite=Lax`, `Path=/`,
  and intentionally readable by same-origin JavaScript.
- `GET /api/v1/auth/csrf` bootstraps the readable `XSRF-TOKEN` cookie.
- The `deploy` profile additionally requires an explicit Origin allow-list.
  Every unsafe method must carry an `Origin` that exactly matches
  `ALLOWED_ORIGINS`; if `Origin` is absent, a valid `Referer` origin must match.
  Missing, malformed, or disallowed values get `403` before CSRF is evaluated.
- Development and test profiles leave the allow-list empty, so the filter is
  inert and the Vite same-origin proxy keeps working.


### Authorization

- Deny-by-default: `anyRequest().denyAll()`.
- Public: catalog GET, search GET, recommendation GET/POST, system info, auth
  bootstrap/register/login/logout.
- Authenticated: `/api/v1/users/me/**`.
- ADMIN: `/api/v1/admin/**`, enforced by URL rule **and**
  `@PreAuthorize("hasRole('ADMIN')")`.
- Ownership comes from the session; no client-supplied user id is trusted.

See [authorization.md](authorization.md) for the full matrix.

### Abuse controls

- In-memory fixed-window rate limit on login and registration, per client IP:
  10/min and 5/min by default.
- Behind the deployment proxy the client address comes from the last
  `X-Forwarded-For` hop **only** when the socket peer is the configured trusted
  proxy; arbitrary forwarded headers are ignored.
- `429` with `Retry-After`.
- Bounded input: 6 categories, 500-char text, 10 positive/10 negative signals,
  200 exclusions, 500 feedback rows listed.
- Deployment adds a 256 KB body limit and a 16 KB header limit in both nginx and
  the backend.
- All requests remain loopback-bound by default.

### Deployment hardening

| Control | Behaviour |
|---|---|
| TLS | nginx terminates TLS 1.2/1.3 with a local-only CA |
| Network | Only `127.0.0.1:8443` is published; PostgreSQL and the backend have no host ports |
| Configuration guard | `deploy` refuses to start on placeholder secrets, insecure cookies, non-HTTPS origins, a public Ollama host, or runtime migrations |
| Database privileges | Runtime role is `NOSUPERUSER/NOCREATEDB/NOCREATEROLE`; migrations use a separate owner role |
| Seed | Demo data requires an explicit `DEPLOY_ALLOW_SEED=true` |
| Proxy trust | Forwarded headers are trusted only from the static proxy address |
| Logging | No raw search text, passwords, session ids, CSRF tokens, or exception messages |
| Response headers | HSTS (1 h, local CA), CSP, `nosniff`, `DENY` framing, `no-referrer`, Permissions-Policy |
| Health | Liveness is dependency-free; readiness includes the database; Ollama is a bounded, non-readiness dependency |

See [deployment.md](deployment.md) for the full runbook and the nginx contract.

### Error handling

- One JSON error envelope; no stack traces to clients.
- Dependency failures return generic messages; exception messages are not echoed
  to clients or written to logs (exception class names are logged instead).
- Login failure is always `Invalid username or password`; it does not reveal
  whether the username exists.
- Security errors do not include passwords, hashes, session ids, or tokens.


### Secrets and bootstrap

- No credentials in source control or `application.yml`.
- Database credentials come from an ignored `.env`.
- Bootstrap admin credentials are optional environment variables, used once,
  and never logged.

### Logging

- Passwords, token values, session ids, CSRF values, and connection secrets are
  not logged.
- Raw search text is not logged by the backend or by nginx (the proxy access log
  records `$uri` without `$args`).
- Dependency and persistence failures log the request path and exception class
  name, not exception messages or stack-trace payloads.
- The frontend never logs credentials or CSRF values.


## First administrator bootstrap

There is no seeded admin, and no default password. An ADMIN can be created in one
of two explicit ways.

### Option A: one-time environment bootstrap

Requires an empty admin set. Start the backend with both variables set:

```powershell
$env:RECOSPHERE_BOOTSTRAP_ADMIN_USERNAME = 'admin'
$env:RECOSPHERE_BOOTSTRAP_ADMIN_PASSWORD = '<a-long-unique-passphrase>'
mvn -f .\backend\pom.xml spring-boot:run
```

Behavior:

- The username/password are validated like registration.
- If an ADMIN already exists, bootstrap is skipped and logged.
- If the username belongs to a non-admin account, startup fails rather than
  escalating it.
- The password is hashed and not logged.
- Remove both variables after the first successful start.

### Option B: manual SQL promotion

Create a normal account through the UI/API, then promote it explicitly:

```powershell
docker exec -it recosphere-postgres psql -U recosphere -d recosphere -c `
  "update users set role = 'ADMIN', updated_at = now() where lower(username) = 'alice';"
```

Only do this on a trusted local database. There is no API for role changes, so a
compromised session cannot promote itself.

### Frontend/admin notes

- Admin navigation is hidden from non-admins, but the server enforces access.
- There is no unauthenticated admin fallback.
- Admin endpoints still require a CSRF token for mutations.

## Local development vs local deployment

| Setting | Development (`dev`) | Deployment (`deploy`) | Public production |
|---|---|---|---|
| TLS | none (`http://127.0.0.1:8081`) | local CA on `https://localhost:8443` | publicly trusted TLS |
| `SESSION_COOKIE_SECURE` | `false` | `true` (enforced) | `true` |
| Backend bind | `127.0.0.1` | internal network only | private network behind proxy |
| Origin allow-list | empty (inert) | required HTTPS origins | required |
| Trusted proxy | none | static nginx address | required |
| Session store | in-memory, single node | in-memory, single node | shared store or sticky sessions |
| Rate limit | per-process, in-memory | per-process, in-memory | shared/distributed limiter |
| Seed | enabled for demo data | opt-in only | not applicable |
| Backup | none | manual dump + rehearsal | scheduled, off-host, tested |

No code path disables CSRF for local development.

## Remaining gaps and risks

1. **Not production hardened.** No WAF, IDS/IPS, audit log, MFA, account lockout,
   or independent penetration test. TLS is a local development CA for one host.
2. **Single-node sessions.** Sessions live in backend memory, are lost on restart,
   and are not shared across instances. Redis/Spring Session were deliberately not
   added.
3. **In-memory rate limiting.** Resets on restart and is per instance. On this
   loopback deployment all clients can share one bucket because the proxy sees
   them as `127.0.0.1`.
4. **No password reset or email verification.** A forgotten password requires
   operator intervention.
5. **No account lockout or CAPTCHA.**
6. **No admin UI for role management or user data.** Promotion is operator-only.
7. **No audit trail.** Security-relevant events are not persisted.
8. **No secret manager.** Secrets are plaintext environment values in a
   gitignored, ACL-restricted file; rotation is manual.
9. **Backups are manual and same-host.** No WAL/PITR, encryption at rest,
   off-host copy, or automated schedule.
10. **No CI vulnerability gate.** Phase 10 ran one-off OSV/npm audit scans and
    could not authenticate Docker Scout; that is not continuous monitoring.
11. **No centralized observability.** ECS JSON logs only; no metrics pipeline,
    tracing, or alerting.
12. **Catalog/search/recommendation read surfaces remain public.** This is a
    product decision, but it means catalog data is readable without an account.
13. **Preference text is user-authored.** It is stored, not logged, and never
    shared, but users are warned not to enter sensitive personal data.
14. **CSRF cookie is readable by same-origin JS by design.** That is the
    double-submit pattern; it is not an authentication credential.
15. **No browser end-to-end tests or penetration test.** Security is exercised at
    the HTTP/API layer with MockMvc and Testcontainers, plus frontend unit tests,
    not by a real attacker or a real browser security suite.
16. **Local CA trust is manual.** Users must import/remove `ca.crt`; nothing is
    publicly trusted, and certificate renewal is manual.
17. **The configuration guard is not a database audit.** It validates
    configuration before startup; role attributes are proven separately with SQL.
18. **Docker Scout and vulnerability scanning are not automated.** The Phase 10
    report records exactly which scans ran and which were unavailable.

## Deployment rule

Do not expose this build beyond loopback or a trusted local machine. Before any
shared or public deployment:

1. Obtain publicly trusted TLS and automate certificate renewal.
2. Replace the local CA and all generated deployment secrets; use a secret
   manager.
3. Move sessions and rate limiting to shared infrastructure.
4. Add scheduled off-host backups, PITR, and restore testing.
5. Add audit logging, monitoring/alerting, a dependency gate, and WAF/IDS.
6. Obtain an independent security and penetration review.

The presence of authentication, TLS, and least-privilege roles does **not** make
this production ready or certified.

## Related

- [deployment.md](deployment.md) — deployment runbook, proxy contract, backups
- [auth.md](auth.md) — endpoints, cookies, CSRF, rate limits
- [authorization.md](authorization.md) — route matrix and roles
- [preferences.md](preferences.md) / [feedback.md](feedback.md) / [personalization.md](personalization.md)
- [privacy.md](privacy.md) — data lifecycle
