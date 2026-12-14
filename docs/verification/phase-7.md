# Phase 7 verification report

Date: 2026-12-13 (local). Scope: secure identity, persisted explicit
preferences, explicit feedback, and authenticated personalization.

## Result

Phase 7 is implemented and verified for the local-development scope. All
executed checks passed:

- Backend: **188 passed, 0 failed, 0 errors, 0 skipped, 0 blocked**.
- Frontend: **69 passed, 0 failed, 0 skipped, 0 blocked**; ESLint clean,
  production build succeeded.
- Schema: Flyway applied **V6**; catalog and embedding data preserved.
- Live HTTP security checks: **56/56 passed**.
- Storage: all new artifacts remained on E:.

This is **not** a production-readiness claim. The deployment is single-node,
loopback-bound, HTTP-only, and session state is in memory.

## 1. Scope compliance

Implemented:

- local registration and secure login/logout;
- server-side sessions with fixation protection and invalidation;
- CSRF protection and per-IP login/registration rate limiting;
- `USER`/`ADMIN` roles with deny-by-default authorization;
- protection of all existing admin catalog and embedding endpoints;
- persistent category and optional text preferences;
- explicit LIKE/DISLIKE/SAVE/REMOVE feedback with normalized storage;
- authenticated, content-based personalized recommendations;
- privacy controls: inspect, clear, remove feedback, delete account;
- admin bootstrap without committed credentials;
- frontend auth, profile, feedback, and personalized recommendation UI;
- backend/frontend tests, documentation, and this report.

Not implemented (intentional): collaborative filtering, matrix factorization,
implicit click/view tracking, behavioral profiling, LLM explanations, model
training, social features, OAuth, email verification, password-reset email,
external identity providers, and Phase 8 work.

## 2. Preflight and preserved baseline

| Item | Observed |
|---|---|
| Database | PostgreSQL 17.12 + pgvector 1.0.0, `127.0.0.1:5433` |
| Live schema before | Flyway V1–V5 plus repeatable seed |
| Catalog | 13 items (11 active), 13 READY 768-dim embeddings |
| Backend baseline | Phase 6 jar on `127.0.0.1:8081` |
| Frontend baseline | React 19 + Vite 8, no auth state |
| Existing tests | 156 backend, 38 frontend |
| C: free | ~3.57 GB (warning active) |
| E: free | ~150 GB |
| New dependencies | `spring-boot-starter-security`, `spring-boot-starter-security-test` only |

No model, runtime, Docker setting, or unrelated workload was changed. The old
Phase 6 backend process was stopped only to release the jar before repackaging.

## 3. Architecture decision: sessions, not JWT

Server-side Spring Security sessions were chosen because they provide immediate
logout/invalidation, session-fixation rotation, and no browser token storage
with less machinery than JWT. The trade-off is in-memory single-node session
state. JWT was not demonstrated necessary for Phase 7. See [auth.md](../auth.md).

## 4. Database (`V6`)

Forward-only migration `V6__create_identity_and_personalization.sql` adds:

- `users` (UUID key, unique lower-case username, BCrypt hash only, role check);
- `user_preferences` (optional 500-char text, one row per user);
- `user_preferred_categories` (user/category UUID associations);
- `user_item_feedback` (one row per user/item, sentiment + saved check).

All foreign keys, unique keys, checks, timestamps, and indexes are documented in
[database.md](../database.md). V1–V5 were not modified.

## 5. Authentication

- `POST /api/v1/auth/register` creates only `USER` and ignores a supplied role.
- `POST /api/v1/auth/login` uses form encoding, rotates the session id, and
  returns generic `401` on failure.
- `POST /api/v1/auth/logout` invalidates the session and clears the cookie.
- `GET /api/v1/auth/me` returns the session user or `401`.
- Passwords use BCrypt strength 12; plaintext is never stored or logged.
- Session cookie: `HttpOnly`, `SameSite=Lax`, configurable `Secure`, 30-minute
  timeout.

## 6. CSRF, rate limiting, and secure errors

- CSRF is enabled globally (`csrf.spa()`), never disabled.
- Live checks proved missing tokens get `403` and that login itself requires a
  token.
- A live defect was found and fixed: Spring rotates the CSRF token on
  login/logout, so the SPA now re-reads the cookie and retries a mutation once
  after `403`. Unit coverage was added.
- Login/registration are rate-limited per IP; live repeated runs produced `429`
  as expected.
- Security errors use the shared JSON envelope and never include credentials,
  hashes, session ids, or tokens.

## 7. Authorization

- Deny-by-default with `anyRequest().denyAll()`.
- Public: catalog GET, search GET, recommendation GET/POST, auth bootstrap,
  register/login/logout, system info.
- Authenticated: `/api/v1/users/me/**`.
- ADMIN: `/api/v1/admin/**`, enforced by URL rule and
  `@PreAuthorize("hasRole('ADMIN')")`.
- Live checks: anonymous admin `401`, regular user admin `403`, promoted admin
  `200`.
- Ownership is derived from the session; no user id is accepted from clients.

## 8. Administrator bootstrap

- No seeded admin and no hardcoded credentials.
- Optional one-time `RECOSPHERE_BOOTSTRAP_ADMIN_USERNAME` /
  `RECOSPHERE_BOOTSTRAP_ADMIN_PASSWORD`, skipped when an ADMIN exists.
- Manual SQL promotion documented as the alternative.
- Integration tests prove a regular user cannot reach admin endpoints.
- Live verification used a temporary SQL-promoted account and removed it.

## 9. Preferences

- `GET/PUT/DELETE /api/v1/users/me/preferences`.
- PUT replaces categories and text; DELETE clears both but not feedback.
- Validation: max 6 unique categories, max 500 chars, unknown slug `400`.
- Live checks confirmed stored/cleared values and validation.

## 10. Feedback model

- One row per `(user_id, item_id)`; LIKE/DISLIKE mutually exclusive, SAVE
  independent.
- DISLIKE clears saved; SAVE clears sentiment; REMOVE deletes the row.
- Actions are idempotent; inactive/unknown handling is defined.
- Live checks confirmed normalization, idempotent removal, `404` for unknown
  items, and `400`/`403` behavior.

## 11. Personalized recommendations

- `GET /api/v1/users/me/recommendations` builds a bounded Phase 6 request from
  stored categories, text, and feedback.
- Reuses existing scoring, thresholds, negative suppression, MMR, and reasons.
- Excludes engaged items (configurable, bounded to 200).
- Live checks: personalized flag, applied categories, engaged-item exclusion,
  grounded reasons, feedback-only personalization, and empty-profile discovery
  fallback with `personalized=false`.
- No fabricated personalized scores; no collaborative claims.

## 12. Privacy and deletion

- Users can inspect preferences/feedback, clear preferences, remove one signal,
  and delete their account with password confirmation.
- Deletion cascades preferences and feedback in one transaction, invalidates the
  session, and leaves catalog/embeddings untouched.
- Live checks: wrong password `403`, correct deletion `204`, subsequent `/me`
  `401`, zero users and 13 catalog items afterward.
- Preference text is not logged; sensitive bodies are not logged.

## 13. Frontend

- Auth context with loading/authenticated/anonymous/error states.
- Login, registration, profile, admin, and personalized pages.
- Explicit feedback controls on catalog and personalized results.
- Session-expired and authorization error handling.
- Typed API client with same-origin cookies and CSRF handling.
- No credentials/tokens in localStorage.
- Catalog, search, and existing recommendation UIs preserved.

## 14. Backend test evidence

Command:

```powershell
mvn -B -ntp -f E:\RecoSphereAI\backend\pom.xml test
```

Result: **188 passed, 0 failed, 0 errors, 0 skipped**. New Phase 7 tests:

| Class | Tests |
|---|---|
| `IdentitySecurityIntegrationTest` | 13 |
| `RegistrationServiceTest` | 5 |
| `FeedbackServiceTest` | 6 |
| `RateLimitServiceTest` | 4 |
| `RateLimitFilterTest` | 4 |

The integration suite uses real Testcontainers PostgreSQL/pgvector and the full
security filter chain.

## 15. Frontend test evidence

Commands:

```powershell
npm.cmd test
npm.cmd run lint
npm.cmd run build
```

Result: **69 tests passed**, ESLint clean, build succeeded. New coverage includes
the API/CSRF client, auth client and validation, preference/feedback clients,
personalized query building, feedback controls, and per-item action rendering.

## 16. Live HTTP verification

Packaged the backend, stopped the Phase 6 process, started the Phase 7 jar, and
applied V6. A PowerShell HttpClient script exercised 56 checks:

- CSRF bootstrap, cookie presence, missing-token `403`;
- anonymous `401` for preferences/admin;
- registration `201`, forced `USER`, duplicate `409`, weak password `400`;
- generic bad-login `401`, successful login, `/me`;
- user-denied admin `403`, promoted-admin `200`;
- preference PUT/GET/DELETE and validation;
- feedback LIKE/DISLIKE/SAVE normalization and removal idempotency;
- personalized results, engaged exclusion, reasons;
- preference clear preserving feedback, feedback-only personalization;
- empty-profile discovery fallback;
- wrong/correct account deletion password and post-deletion `401`;
- logout session invalidation.

Output: `E:\RecoSphereAI\.cache\temp\phase7-live-results.txt` (56 PASS, 0 FAIL).
Rate limiting was also observed live (`429`) after repeated registration runs.

## 17. Schema/live verification

- Flyway history shows version 6 applied successfully.
- Tables `users`, `user_preferences`, `user_preferred_categories`, and
  `user_item_feedback` exist.
- 13 catalog items remained before and after verification.
- Test accounts were deleted; `users` returned to 0.
- Phase endpoint reports `phase-7-identity`.

## 18. Regression checks

- Catalog integration/controller tests pass after adding ADMIN method security.
- Search, embedding, recommendation, and evaluation suites still pass.
- Frontend catalog/search/recommendation tests still pass.
- The catalog CRUD test now runs with an explicit ADMIN test principal; HTTP
  authorization remains covered by the identity integration suite.

## 19. Known limitations

- No TLS, MFA, audit log, account lockout, or password reset.
- Sessions and rate limits are in-memory and single-node.
- Public catalog/search/recommendation reads remain anonymous.
- No admin user-data or role-management UI.
- Saved-item exclusion is bounded to 200 recent rows.
- No real-browser end-to-end security test.
- Search failure logs can contain query text.

See [security.md](../security.md) and [known-issues.md](../known-issues.md).

## 20. Phase gate

Phase 7 is complete for the approved scope. Phase 8 has not been started. Work
stops here pending explicit approval.
