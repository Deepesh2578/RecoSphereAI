# Preference profile API (Phase 7)

A signed-in user can store a small, explicit preference profile: preferred
categories and optional free text. Item likes/dislikes/saves live in the
separate [feedback model](feedback.md).

Everything here is user-authored. There is no implicit collection, no profile
embedding, and no inference beyond the documented recommendation bridge.

## Endpoints

All routes require an authenticated session and are scoped to the caller.
User ids are never accepted from the client.

| Method | Path | Body | Result |
|---|---|---|---|
| `GET` | `/api/v1/users/me/preferences` | none | Current profile |
| `PUT` | `/api/v1/users/me/preferences` | categories + text | Replaced profile |
| `DELETE` | `/api/v1/users/me/preferences` | none | `204`, categories/text cleared |

`PUT` is a full replacement: send the complete desired category list and text.
It is idempotent — repeated calls with the same body produce the same state.

`DELETE` clears categories and text only. It does **not** delete item feedback.
Removing item feedback is a separate operation.

## Response shape

```json
{
  "categories": [
    { "slug": "movies", "name": "Movies" },
    { "slug": "series", "name": "Series" }
  ],
  "textPreference": "quiet coastal mysteries with a slow pace",
  "positiveItemIds": [
    "20000000-0000-4000-8000-000000000002"
  ],
  "negativeItemIds": [],
  "updatedAt": "2026-12-13T10:00:00Z"
}
```

| Field | Meaning |
|---|---|
| `categories` | Stored preferred categories, with display names |
| `textPreference` | Stored text, or `null` |
| `positiveItemIds` | Items derived from LIKE or SAVE feedback (bounded) |
| `negativeItemIds` | Items derived from DISLIKE feedback (bounded) |
| `updatedAt` | Last profile-row update, or `null` if none |

`positiveItemIds` and `negativeItemIds` are read-only projections of feedback.
They cannot be set through this endpoint; use the feedback API.

## Update request

```json
{
  "categoryPreferences": ["movies", "series"],
  "textPreference": "quiet coastal mysteries with a slow pace"
}
```

| Field | Rules |
|---|---|
| `categoryPreferences` | Optional list, max 6 entries; duplicate/blank entries removed; lowercased; unknown slugs rejected |
| `textPreference` | Optional, max 500 characters; trimmed and whitespace-collapsed; blank becomes `null` |

An omitted or empty category list clears categories. An omitted or blank text
value clears text.

Responses:

| Status | Meaning |
|---|---|
| `200` | Updated profile |
| `400` | More than 6 categories, text over 500 chars, or unknown category slug |
| `401` | No valid session |
| `403` | Missing/invalid CSRF token |

## Storage

| Table | Purpose |
|---|---|
| `user_preferences` | One optional text row per user |
| `user_preferred_categories` | `(user_id, category_id)` associations |

Category associations reference `categories(id)` and cascade on user or
category deletion. Database checks reject blank stored text.

The text is stored so its owner can retrieve and reuse it. It is never written
to application logs, and sensitive request bodies are not logged. It is user
preference text, not a biography field, and users are warned not to enter
personal data.

## Bounds

| Bound | Default | Config |
|---|---|---|
| Categories | 6 | `PERSONALIZATION_MAX_CATEGORY_PREFERENCES` |
| Text length | 500 | `PERSONALIZATION_MAX_TEXT_LENGTH` |
| Positive signals used | 10 | `PERSONALIZATION_MAX_POSITIVE_ITEMS` |
| Negative signals used | 10 | `PERSONALIZATION_MAX_NEGATIVE_ITEMS` |

Validation exists in the request DTO, the service, and the database. The service
re-validates because a DTO alone is not a security boundary.

## Clearing and deletion

- `DELETE /preferences` clears categories and text immediately.
- `DELETE /api/v1/users/me` deletes the account and cascades all preference and
  feedback rows.
- Catalog items and shared embeddings are unaffected.

See [privacy.md](privacy.md) for the full data lifecycle.
