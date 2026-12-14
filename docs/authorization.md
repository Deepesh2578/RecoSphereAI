# Authorization matrix (Phase 7)

Authorization is deny-by-default. Every route is either explicitly public,
requires an authenticated session, or requires `ROLE_ADMIN`; anything else is
denied by `anyRequest().denyAll()`.

Identity always comes from the authenticated session. No user-facing endpoint
accepts a `userId`, role, or owner id from the client for an authorization
decision.

## Route matrix

| Method | Path | Anonymous | `USER` | `ADMIN` |
|---|---|---|---|---|
| `GET` | `/api/v1/auth/csrf` | ✅ | ✅ | ✅ |
| `POST` | `/api/v1/auth/register` | ✅ (rate-limited) | ✅ | ✅ |
| `POST` | `/api/v1/auth/login` | ✅ (rate-limited) | ✅ | ✅ |
| `POST` | `/api/v1/auth/logout` | ✅ (no-op if signed out) | ✅ | ✅ |
| `GET` | `/api/v1/auth/me` | ❌ `401` | ✅ | ✅ |
| `GET` | `/api/v1/catalog/**` | ✅ | ✅ | ✅ |
| `GET` | `/api/v1/search/**` | ✅ | ✅ | ✅ |
| `GET` | `/api/v1/recommendations/**` | ✅ | ✅ | ✅ |
| `POST` | `/api/v1/recommendations` | ✅ | ✅ | ✅ |
| `GET` | `/api/v1/system/info` | ✅ | ✅ | ✅ |
| `GET` | `/actuator/health/**`, `/actuator/info` | ✅ | ✅ | ✅ |
| `GET` | `/api/v1/users/me/preferences` | ❌ `401` | ✅ own data | ✅ own data |
| `PUT` | `/api/v1/users/me/preferences` | ❌ `401` | ✅ own data | ✅ own data |
| `DELETE` | `/api/v1/users/me/preferences` | ❌ `401` | ✅ own data | ✅ own data |
| `GET` | `/api/v1/users/me/feedback` | ❌ `401` | ✅ own data | ✅ own data |
| `POST` | `/api/v1/users/me/feedback` | ❌ `401` | ✅ own data | ✅ own data |
| `DELETE` | `/api/v1/users/me/feedback/{itemId}` | ❌ `401` | ✅ own data | ✅ own data |
| `GET` | `/api/v1/users/me/recommendations` | ❌ `401` | ✅ own data | ✅ own data |
| `DELETE` | `/api/v1/users/me` | ❌ `401` | ✅ own data | ✅ own data |
| `POST` | `/api/v1/admin/catalog` | ❌ `401` | ❌ `403` | ✅ |
| `PUT` | `/api/v1/admin/catalog/{id}` | ❌ `401` | ❌ `403` | ✅ |
| `DELETE` | `/api/v1/admin/catalog/{id}` | ❌ `401` | ❌ `403` | ✅ |
| `GET` | `/api/v1/admin/embeddings/status` | ❌ `401` | ❌ `403` | ✅ |
| `GET` | `/api/v1/admin/embeddings/{itemId}` | ❌ `401` | ❌ `403` | ✅ |
| `POST` | `/api/v1/admin/embeddings/run` | ❌ `401` | ❌ `403` | ✅ |
| any | anything else | ❌ `404/403` | ❌ | ❌ |

`401` means "no valid session"; `403` means "authenticated but not permitted"
(or a missing/invalid CSRF token on a state-changing request).

## Ownership rules

- `/api/v1/users/me/**` resolves the user id from the session principal. There
  is no `/users/{id}` surface.
- Preferences, feedback, and personalized recommendations are read and written
  only for the authenticated user's id.
- Feedback rows are keyed by `(user_id, catalog_item_id)`; one account cannot
  read or delete another account's row.
- Account deletion verifies the current password and cascades only the caller's
  preferences and feedback.
- Catalog items, categories, tags, and shared embeddings belong to the catalog,
  not to users. Deleting a user never deletes catalog data.

## Admin rules

- Admin endpoints require both the URL rule and `@PreAuthorize("hasRole('ADMIN')")`.
- Registration cannot assign `ADMIN`; a role field in the request body is ignored.
- Role assignment is manual (bootstrap or SQL); there is no role API. A role
  change made while a session is active takes effect on the next login, because
  the principal's role is cached in the session. Restart the backend or have the
  affected user sign out after a manual role change.
- A regular `USER` receives `403` from every `/api/v1/admin/**` route. The
  integration suite asserts this over HTTP (`IdentitySecurityIntegrationTest`).
- The frontend hides admin navigation from non-admins, but that is cosmetic;
  the server is the authority.
- There is no unauthenticated admin fallback or "local bypass" flag.

## Public surfaces

Public catalog, search, and recommendation endpoints are intentionally readable
without an account. They expose catalog summaries and ranking metadata only; they
do not expose user data, embeddings, or admin state. The public recommendation
endpoints remain request-scoped and do not read persisted profiles.

## First administrator

There is no seeded administrator and no hardcoded credential. See
[security.md](security.md#first-administrator-bootstrap) for the two supported
paths: a one-time environment-variable bootstrap and a manual SQL promotion.
