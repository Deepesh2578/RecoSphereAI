# Explicit feedback model (Phase 7)

Feedback is **explicit only**. A user presses Like, Dislike, or Save. There is no
click, view, hover, dwell, scroll, or search-history tracking anywhere in the
application.

## Endpoints

| Method | Path | Body | Result |
|---|---|---|---|
| `GET` | `/api/v1/users/me/feedback` | none | All feedback rows (max 500, newest first) |
| `POST` | `/api/v1/users/me/feedback` | `{ itemId, action }` | `200` feedback entry, or `204` when removed |
| `DELETE` | `/api/v1/users/me/feedback/{itemId}` | none | `204` |

All routes require an authenticated session and operate only on the caller's
rows.

## Actions

| Action | Effect |
|---|---|
| `LIKE` | Set `sentiment = 'LIKE'`; keep saved flag if already set |
| `DISLIKE` | Set `sentiment = 'DISLIKE'` **and clear the saved flag** |
| `SAVE` | Set `saved = true` **and clear any LIKE/DISLIKE sentiment** |
| `REMOVE_FEEDBACK` | Delete the row; returns `204` |

Actions are idempotent: applying `LIKE` twice leaves one row whose `updated_at`
advances. Reapplying a terminal state is safe.

## Normalized storage

There is **one row per `(user_id, catalog_item_id)`** in `user_item_feedback`:

| Column | Type | Notes |
|---|---|---|
| `user_id` | `uuid` | FK to `users`, cascade delete |
| `catalog_item_id` | `uuid` | FK to `catalog_items`, cascade delete |
| `sentiment` | `varchar(8)` | `LIKE`, `DISLIKE`, or `NULL` |
| `saved` | `boolean` | Independent save flag |
| `created_at` | `timestamptz` | First interaction |
| `updated_at` | `timestamptz` | Last interaction |

Database constraints:

- `sentiment IS NULL OR sentiment IN ('LIKE','DISLIKE')`.
- `sentiment IS NOT NULL OR saved` — a row must carry at least one signal.
- Primary key `(user_id, catalog_item_id)` prevents duplicates.

### Why one row

The alternative was an append-only event log. For Phase 7 the requirement is an
explicit, current preference state, not a behavioral timeline. Normalization
makes these guarantees simple and testable:

- one item cannot be both liked and disliked;
- one item cannot be simultaneously negative and saved/positive;
- removal actually deletes the signal rather than appending a tombstone;
- no historical behavior is retained beyond `created_at`.

`DISLIKE` clears `saved`, and `SAVE` clears `sentiment`, so "positive item"
(`LIKE` or `saved`) and "negative item" (`DISLIKE`) sets are disjoint by
construction.

## Response shape

```json
{
  "item": {
    "id": "20000000-0000-4000-8000-000000000002",
    "title": "Signal at Low Tide",
    "categoryId": "10000000-0000-4000-8000-000000000001",
    "categorySlug": "movies",
    "categoryName": "Movies",
    "releaseYear": 2019,
    "active": true,
    "tags": ["drama", "mystery"],
    "createdAt": "2026-12-12T18:28:04.500000Z",
    "updatedAt": "2026-12-12T18:28:04.500000Z"
  },
  "sentiment": "LIKE",
  "saved": true,
  "createdAt": "2026-12-13T10:00:00Z",
  "updatedAt": "2026-12-13T10:01:00Z"
}
```

## Validation

| Condition | Result |
|---|---|
| Unknown `itemId` | `404` |
| Malformed UUID | `400` |
| Missing `itemId` or `action` | `400` |
| Invalid action value | `400` |
| Adding LIKE/DISLIKE/SAVE to an inactive item | `400` |
| Removing feedback for an inactive or deleted item | `204` (idempotent no-op/delete) |
| No session | `401` |
| Missing CSRF token | `403` |

Inactive items are rejected for new feedback because they are not recommendable.
Removal is allowed so a user can always clear old signals, including after an
admin deactivates an item.

An item deleted from the catalog cascades its feedback rows; listing simply
omits missing items.

## How feedback becomes preferences

| Feedback | Recommendation signal | Collaborative seed |
|---|---|---|
| `LIKE` | Positive item | Yes, weight `1.0` |
| `SAVE` | Positive item (and normally excluded from results as already engaged) | Yes, weight `0.50` if no LIKE |
| `DISLIKE` | Negative item, penalized and suppressed | Never positive |
| Any row | Item is excluded from the personalized result list (configurable) | Excluded from candidates |

LIKE and SAVE are never summed for collaboration; a LIKE wins. Only the most
recent bounded sets are used: 10 positive and 10 negative by default. The API
response includes notices when older signals are omitted. Phase 8 uses the same
positive rows as collaborative seeds, with the requesting user excluded from
support. See
[recommendations.md](recommendations.md#collaborative-and-hybrid-ranking-phase-8).

## Privacy

- No text is stored with feedback; only the item reference and flags.
- Feedback is visible only to its owner.
- Removing feedback deletes the row immediately.
- Deleting the account cascades every feedback row.
- Collaborative support is aggregate-only: the API can report “2 other users”
  but never identifies them or exposes their feedback rows.
- There is no analytics pipeline or behavioral event log.

See [personalization.md](personalization.md) and [privacy.md](privacy.md).
