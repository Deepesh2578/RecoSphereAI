# Privacy and data lifecycle (Phase 7/8)

Phase 7 stores the minimum needed for explicit personalization. Phase 8 reuses
that explicit feedback for aggregate collaborative evidence; it adds no new
stored data, no implicit tracking, and no analytics pipeline, behavioral profile,
or click/view history.

## What is stored

| Data | Table | Why |
|---|---|---|
| Username | `users.username` | Login identity |
| BCrypt password hash | `users.password_hash` | Authentication |
| Role | `users.role` | `USER`/`ADMIN` authorization |
| Preferred categories | `user_preferred_categories` | Explicit recommendations |
| Optional preference text | `user_preferences.text_preference` | Explicit recommendations |
| Item like/dislike/save | `user_item_feedback` | Explicit recommendations |
| Timestamps | all three tables | Ordering and display |

Not stored: email, phone, real name, address, birth date, IP history, user agent
history, search history, clicks, views, impressions, dwell time, device ids,
location, profile images, OAuth identities, or password-reset tokens.

## What is derived

`positiveItemIds` / `negativeItemIds` in `GET /preferences` are computed from
feedback rows, not stored separately. Recommendation results are computed per
request and not persisted.

Phase 8 additionally derives aggregate item-item co-preference statistics per
request. These are not stored. The response exposes only the requesting user's
own scores plus aggregate counts (`support`, `candidateCount`, `maxSupport`).
Peer usernames, ids, individual feedback rows, and similarity tables are never
returned, logged, or persisted.

## Collaborative evidence (Phase 8)

- Only **explicit** `LIKE` (weight `1.0`) and saved-only (weight `0.50`)
  feedback is positive evidence. `DISLIKE` is never positive.
- The requesting user is excluded in SQL, so their own feedback cannot create
  collaborative evidence for them.
- A candidate requires positive co-preference from at least **two distinct other
  users**. A single other user is never enough to surface an item through
  collaboration.
- Per-user activity is damped by `1/sqrt(1+n_u)`, so a very active account
  cannot dominate.
- The response says “2 other users” or “3 other users” in aggregate; it never
  says which users.
- The stage is bounded by a positive-feedback population guard (50,000 rows), a
  candidate limit (100), and a statement timeout (2 seconds). If any bound is
  hit, the request falls back to content scoring with a stable reason code.
- Deleting an account removes that user's `user_item_feedback` rows, so their
  contribution to future aggregate evidence disappears immediately. No model or
  precomputed similarity table retains it.

## Explanation and evaluation safeguards (Phase 9)

- Explanations are contract-tested against the same response item's signals. A
  phrase claiming positive, text, category, negative, or collaborative evidence
  must have the corresponding non-null signal and source.
- Collaborative explanations are rejected when the collaborative stage was not
  applied, when support is below the configured minimum, or when the stated
  support count differs from the returned aggregate count.
- Tests reject peer usernames and user identifiers in reasons and notices. They
  also reject unsupported similar-user, consensus, popularity, causal, and
  certainty phrases such as “people like you”, “most users”, “trending”, and
  “because you”.
- Discovery and cold-start fallbacks must use catalog-discovery explanations and
  must not return fabricated scores or collaborative claims.
- All Phase 9 evaluation accounts, feedback, and catalog rows are synthetic and
  are inserted only into a disposable Testcontainers database. They are never
  written to the live database, and integration tests roll back.

## Logging

- Passwords, hashes, session ids, and CSRF tokens are never logged.
- Preference text and sensitive request bodies are not logged.
- Search failure logs can include query text (pre-existing Phase 5 limitation).
- Unexpected server errors log the stack trace server-side; clients receive a
  generic message.

## User controls

| Control | Endpoint | Effect |
|---|---|---|
| Inspect profile | `GET /api/v1/users/me/preferences` | View categories, text, derived item signals |
| Inspect feedback | `GET /api/v1/users/me/feedback` | View liked/disliked/saved items |
| Replace profile | `PUT /api/v1/users/me/preferences` | Overwrite categories/text |
| Clear profile | `DELETE /api/v1/users/me/preferences` | Clear categories/text immediately |
| Remove one signal | `DELETE /api/v1/users/me/feedback/{itemId}` | Delete that item's row immediately |
| Delete account | `DELETE /api/v1/users/me` | Delete account plus all prefs/feedback immediately |

The frontend profile page exposes all of these, including a confirmation step
that requires the current password before deletion.

## Account deletion

`DELETE /api/v1/users/me` requires:

1. an authenticated session,
2. a valid CSRF token,
3. the current password in the JSON body.

It runs in one transaction:

- deletes the `users` row;
- cascades `user_preferences`, `user_preferred_categories`, and
  `user_item_feedback`;
- invalidates the HTTP session;
- clears the security context.

It does **not** delete catalog items, categories, tags, or shared embeddings.
Those are catalog resources, not user-owned data.

Deletion is immediate at the database level. There is no soft-delete window,
trash, or undelete. The backend keeps no application audit or backup copy; any
future database backup would naturally contain historical rows, which is a
documented operational caveat, not a hidden retention policy.

## Access control

- Every `/api/v1/users/me/**` route derives identity from the session.
- There is no endpoint that returns another user's profile or feedback.
- Collaborative support is aggregate-only; no endpoint exposes co-preference
  pairs or peer identities.
- Admin endpoints cannot read user preference/feedback data; there is no admin
  user-data view in Phase 7/8.
- Passwords are hashed with BCrypt; plaintext is never persisted.

## Limits

- Data is stored in the local PostgreSQL instance. Encryption at rest depends on
  the host/volume, not the application.
- Session data is in-memory in one backend process and disappears on restart.
- Backups are not automated yet; see [database.md](database.md).
- The preference text field is user-authored. Users are warned not to enter
  sensitive personal data, and the app never logs it.
