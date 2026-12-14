# Catalog and embedding API

Base URL for local development:

```text
http://127.0.0.1:8081
```

Phase 7 exposes public catalog reads, hybrid search, and request-scoped
recommendations; session-based registration/login/logout; authenticated
preference, feedback, personalized recommendation, and account-deletion routes;
and `ADMIN`-only catalog/embedding administration. Phase 8 adds a transparent
item-item collaborative baseline and hybrid ranking to the authenticated
personalized route. See [auth.md](auth.md), [authorization.md](authorization.md),
[preferences.md](preferences.md), [feedback.md](feedback.md), and
[personalization.md](personalization.md).

All state-changing requests require a CSRF token (`X-XSRF-TOKEN`) obtained from
`GET /api/v1/auth/csrf` or the `XSRF-TOKEN` cookie.

## Authenticated identity endpoints

| Method | Path | Access | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/auth/csrf` | Public | Bootstrap CSRF cookie |
| `POST` | `/api/v1/auth/register` | Public | Create a `USER` account |
| `POST` | `/api/v1/auth/login` | Public | Form login (`username`, `password`) |
| `POST` | `/api/v1/auth/logout` | Public | Invalidate session |
| `GET` | `/api/v1/auth/me` | Session | Current `{ id, username, role }` |
| `GET` | `/api/v1/users/me/preferences` | Session | Stored profile |
| `PUT` | `/api/v1/users/me/preferences` | Session | Replace categories/text |
| `DELETE` | `/api/v1/users/me/preferences` | Session | Clear categories/text |
| `GET` | `/api/v1/users/me/feedback` | Session | Listed explicit feedback |
| `POST` | `/api/v1/users/me/feedback` | Session | LIKE/DISLIKE/SAVE/REMOVE |
| `DELETE` | `/api/v1/users/me/feedback/{itemId}` | Session | Remove one feedback row |
| `GET` | `/api/v1/users/me/recommendations` | Session | Personalized list |
| `DELETE` | `/api/v1/users/me` | Session | Delete account (password confirmed) |

Admin routes under `/api/v1/admin/**` return `401` without a session and `403`
for a non-admin `USER`.

`GET /api/v1/users/me/recommendations` returns the authenticated hybrid
response: content scoring plus aggregate collaborative evidence over other
users' explicit feedback, with a `collaborative` metadata object. The public
`/api/v1/recommendations/**` routes remain content-only and report
`collaborative.reason: "not_evaluated"`. See
[personalization.md](personalization.md).

## Read endpoints

### `GET /api/v1/catalog`

Returns one page of catalog summaries.

| Parameter | Type | Default | Rules |
|---|---|---|---|
| `q` | string | none | Case-insensitive title substring |
| `category` | string | none | Category slug |
| `tag` | string | none | Exact tag after lowercasing/trimming |
| `active` | boolean | none | `true` or `false` |
| `page` | integer | `0` | `>= 0` |
| `size` | integer | `20` | `1..100` |
| `sort` | string | `createdAt,desc` | Allow-list below |

Sortable fields: `title`, `releaseYear`, `createdAt`, `updatedAt`.
Directions: `asc`, `desc`. Anything else returns `400`.

Example:

```bash
curl "http://127.0.0.1:8081/api/v1/catalog?category=movies&active=true&page=0&size=2&sort=title,asc"
```

```json
{
  "content": [
    {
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
    }
  ],
  "page": 0,
  "size": 2,
  "totalElements": 2,
  "totalPages": 1
}
```

### `GET /api/v1/catalog/{id}`

Returns a full item including `description`. Unknown IDs return `404`;
malformed UUIDs return `400`.

### `GET /api/v1/catalog/categories`

Returns category reference data ordered by name.

## Search

### `GET /api/v1/search`

Returns ranked catalog items from semantic retrieval, PostgreSQL full-text
retrieval, or reciprocal rank fusion of both.

| Parameter | Type | Default | Rules |
|---|---|---|---|
| `q` | string | required | Non-blank; whitespace normalized; max 200 characters |
| `mode` | string | `hybrid` | `hybrid`, `semantic`, `lexical` |
| `category` | string | none | Category slug, case-insensitive |
| `active` | boolean | `true` | `true` = active only, `false` = inactive only |
| `page` | integer | `0` | `>= 0` |
| `size` | integer | `10` | `1..50` |

Example:

```bash
curl "http://127.0.0.1:8081/api/v1/search?q=lighthouse%20town&mode=hybrid&size=2"
```

```json
{
  "query": "lighthouse town",
  "mode": "hybrid",
  "degraded": false,
  "notice": null,
  "content": [
    {
      "item": {
        "id": "20000000-0000-4000-8000-000000000009",
        "title": "Lantern Harbor",
        "categoryId": "10000000-0000-4000-8000-000000000005",
        "categorySlug": "games",
        "categoryName": "Games",
        "releaseYear": 2023,
        "active": true,
        "tags": ["cooperative", "puzzle"],
        "createdAt": "2026-12-12T18:28:04.547927Z",
        "updatedAt": "2026-12-12T18:28:04.547927Z"
      },
      "rank": 1,
      "mode": "hybrid",
      "signals": {
        "semantic": true,
        "lexical": true,
        "semanticRank": 1,
        "lexicalRank": 1,
        "semanticSimilarity": 0.602049,
        "lexicalScore": 1.0
      },
      "explanation": "Matched by both semantic similarity (semantic rank 1) and lexical terms (lexical rank 1)."
    }
  ],
  "page": 0,
  "size": 2,
  "totalElements": 11,
  "totalPages": 6
}
```

Response rules:

- `content` is nested so catalog fields are stable and ranking metadata is
  additive.
- `signals` reports only what the retrievers actually returned. `null` means the
  item was not in that retriever's candidate list; it does not mean zero score.
- `explanation` is generated from those signals, not from an LLM.
- `degraded` is `true` only when hybrid mode served one retriever after the other
  failed. `notice` explains which one is missing.
- `totalElements` is the size of the bounded fused candidate set, not the whole
  catalog.
- Stored vectors, hashes, model internals, and SQL are never returned.
- Ordering is deterministic: fused score, semantic rank, lexical rank, item id.

Failure behavior:

| Situation | Result |
|---|---|
| `semantic` requested, embedding/vector path unavailable | `503` |
| `lexical` requested, full-text path unavailable | `503` |
| hybrid, one retriever unavailable | `200`, `degraded: true`, notice, other list |
| hybrid, both retrievers unavailable | `503` |
| invalid query, mode, page, or size | `400` |

See [search.md](search.md) for retrieval and fusion details.

## Recommendations

Three read-only endpoints share one response envelope. All preferences are
request-scoped and are never persisted or associated with a user.

### `GET /api/v1/recommendations/similar/{itemId}`

| Parameter | Type | Default | Rules |
|---|---|---|---|
| `category` | string | none | Category slug filter |
| `limit` | integer | `10` | `1..50` |
| `diversity` | boolean | config (`true`) | Apply MMR |

The source item must exist (`404`). If it has no compatible `READY` embedding,
the response is `200` with empty `content` and a notice. Results are
item-relative, not user-personalized.

### `POST /api/v1/recommendations`

Body is optional; an empty body is treated as discovery.

```json
{
  "positiveItemIds": ["20000000-0000-4000-8000-000000000009"],
  "negativeItemIds": [],
  "categoryPreferences": ["games"],
  "textPreference": "a quiet coastal mystery",
  "category": "games",
  "limit": 10,
  "diversity": true
}
```

| Field | Rules |
|---|---|
| `positiveItemIds` | Max 10; each must exist |
| `negativeItemIds` | Max 10; each must exist; must not overlap positives |
| `categoryPreferences` | Max 6 known slugs |
| `textPreference` | Max 500 characters; embedded once per request |
| `category` | Optional known result-category slug; supplying it alone yields filtered discovery |
| `limit` | `1..50`, default 10 |
| `diversity` | Optional MMR toggle |

### `GET /api/v1/recommendations/discover`

Non-personalized deterministic discovery. Same `category`, `limit`, and
`diversity` parameters as the similar endpoint. Discovery results have
`score: null` and `personalized: false`; they are not presented as
preference-derived.

### Response envelope

```json
{
  "strategy": "preferences",
  "personalized": true,
  "fallback": false,
  "notice": null,
  "applied": {
    "sourceItemId": null,
    "categoryPreferences": ["games"],
    "positiveItemIds": ["20000000-0000-4000-8000-000000000009"],
    "negativeItemIds": [],
    "textPreference": "a quiet coastal mystery",
    "category": "games",
    "diversity": true,
    "negativeSuppressedCount": 0
  },
  "content": [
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
      "rank": 1,
      "score": 0.362368,
      "signals": {
        "positiveSimilarity": 0.751,
        "textSimilarity": 0.699,
        "negativeSimilarity": null,
        "categoryMatch": false,
        "sources": ["positive_item", "text_preference"],
        "negativePenaltyApplied": false,
        "discovery": false,
        "contentScore": 0.362368,
        "collaborativeScore": null,
        "collaborativeSupport": 0,
        "collaborativeApplied": false
      },
      "reasons": [
        "Similar to selected item “Lantern Harbor” (cosine 0.751).",
        "Relevant to the declared text preference (cosine 0.699)."
      ]
    }
  ],
  "limit": 10,
  "totalElements": 4,
  "diversityApplied": true,
  "diversityMethod": "mmr",
  "collaborative": {
    "applied": false,
    "seedCount": 0,
    "candidateCount": 0,
    "minSupport": 2,
    "maxSupport": 0,
    "reason": "not_evaluated"
  }
}
```

Response rules:

- `strategy` is `similar`, `preferences`, `discovery`, `hybrid`, or
  `collaborative`. The last two appear only on the authenticated personalized
  route.
- `personalized` is `true` for explicit-preference results and for authenticated
  results that use stored signals.
- `fallback` is `true` when usable signals were absent and discovery was
  substituted.
- `notice` explains empty, fallback, suppressed, or non-personalized results.
- `applied` echoes what was actually used. Unknown supplied values are rejected
  before this point.
- `score` is `null` for discovery because no preference relevance was computed.
- `signals` exposes only cosine values from stored embeddings, normalized
  content/collaborative scores, support counts, and source flags. Vectors,
  hashes, peer identities, and model internals are never returned.
- `collaborative` reports aggregate stage status only. Public routes always
  return `applied: false` and `reason: "not_evaluated"`; authenticated routes
  report a stable reason code when the stage is skipped (e.g.
  `insufficient_seeds`, `no_supported_neighbors`, `query_timeout`).
- `reasons` are deterministic and derived from actual scores/signals.
- `negativeSuppressedCount` reports hard suppressions.
- `diversityApplied` is `true` only when MMR actually reordered the candidates.
- Ordering is deterministic; see [recommendation-scoring.md](recommendation-scoring.md).

Failure behavior:

| Situation | Result |
|---|---|
| Unknown positive/negative item or category | `400` |
| Positive and negative lists overlap | `400` |
| Limit outside `1..50` | `400` |
| Unknown source item | `404` |
| Malformed UUID | `400` |
| Text embedding failure or provider identity mismatch | `503` |
| Source item has no compatible embedding | `200`, empty content, notice |
| No candidate passes the threshold | `200`, empty content, notice |

See [recommendations.md](recommendations.md) for strategy and cold-start details.

## Admin endpoints (local development only)

Base path: `/api/v1/admin/catalog`

| Method | Path | Result |
|---|---|---|
| `POST` | `/api/v1/admin/catalog` | `201` with the created item |
| `PUT` | `/api/v1/admin/catalog/{id}` | `200` with the updated item |
| `DELETE` | `/api/v1/admin/catalog/{id}` | `204`, marks the item inactive |

There is no hard-delete endpoint. Deletion is a soft delete: the row remains
with `active = false` so later interaction and history features keep stable
references.

### Create/update body

```json
{
  "title": "The Cartographer's Orbit",
  "description": "A surveyor maps a station that keeps rearranging itself.",
  "categoryId": "10000000-0000-4000-8000-000000000001",
  "releaseYear": 2021,
  "active": true,
  "tags": ["science-fiction", "mystery"]
}
```

Validation:

- `title` required, non-blank, max 200 characters.
- `description` max 4000 characters.
- `categoryId` required and must exist.
- `releaseYear` optional, `1800..2200`.
- `active` optional; create defaults to `true`.
- `tags` optional, max 20; each tag non-blank and max 50 characters.
- Tags are trimmed, lowercased, deduplicated, and sorted.
- Title and description are trimmed.

Example:

```bash
curl -X POST "http://127.0.0.1:8081/api/v1/admin/catalog" \
  -H "Content-Type: application/json" \
  -d '{"title":"Example","categoryId":"10000000-0000-4000-8000-000000000001","releaseYear":2026}'
```

## Embedding endpoints (ADMIN only)

Base path: `/api/v1/admin/embeddings`. These endpoints require an authenticated
`ADMIN` session and a CSRF token for `POST`. They must never be exposed
publicly. The backend binds to `127.0.0.1` by default.

### `POST /api/v1/admin/embeddings/run`

Runs one bounded embedding pass. Nothing runs automatically at startup.

Body is optional:

```json
{
  "limit": 20,
  "includeInactive": false,
  "force": false
}
```

| Field | Default | Rules |
|---|---|---|
| `limit` | `20` | `1..100`; maximum candidates scanned |
| `includeInactive` | `false` | Include soft-deleted catalog items |
| `force` | `false` | Re-embed even when the content hash is unchanged |

Example:

```bash
curl -X POST "http://127.0.0.1:8081/api/v1/admin/embeddings/run" \
  -H "Content-Type: application/json" \
  -d '{"limit":10}'
```

Response:

```json
{
  "model": "nomic-embed-text",
  "modelVersion": "v1.5",
  "dimensions": 768,
  "candidates": 10,
  "embedded": 10,
  "skipped": 0,
  "failed": 0,
  "durationMs": 1986
}
```

- `skipped` counts items whose READY hash and dimensions already match.
- A failed item is counted in `failed`; an existing READY vector is preserved.
- The job is synchronous. Keep `limit` small on this machine.

### `GET /api/v1/admin/embeddings/status`

```json
{
  "model": "nomic-embed-text",
  "modelVersion": "v1.5",
  "dimensions": 768,
  "totalCatalogItems": 13,
  "activeCatalogItems": 11,
  "ready": 13,
  "failed": 0,
  "missing": 0
}
```

`missing = totalCatalogItems - ready - failed` (never below zero). It includes
inactive items that have not been embedded.

### `GET /api/v1/admin/embeddings/{itemId}`

Returns metadata only; the vector is not exposed.

```json
{
  "catalogItemId": "b965585a-1ca0-4c86-a3c3-3c7f152a0733",
  "model": "nomic-embed-text",
  "modelVersion": "v1.5",
  "dimensions": 768,
  "contentHash": "eb79af6a...383cddf87",
  "status": "READY",
  "failureReason": null,
  "createdAt": "2026-12-12T19:23:31.383034Z",
  "updatedAt": "2026-12-12T19:23:31.634703Z"
}
```

Unknown item/model metadata returns `404`; a malformed UUID returns `400`.

### Embedding validation

- `limit` outside `1..100` returns `400`.
- Provider failures produce `failed` counts, not fabricated vectors.
- Dimension mismatches and zero vectors are rejected before persistence.
- No endpoint returns stored vectors or performs similarity search in Phase 4.

## Error shape

All handled errors use the same JSON object:

```json
{
  "timestamp": "2026-12-12T18:28:58.967495900Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/v1/admin/catalog",
  "fieldErrors": [
    { "field": "title", "message": "must not be blank" }
  ]
}
```

| Status | When |
|---|---|
| `400` | Validation, malformed JSON, bad UUID, bad sort, bad page/size, bad search mode, inactive-item feedback, unknown category |
| `401` | Missing/expired session or invalid credentials |
| `403` | Authenticated but not permitted, missing/invalid CSRF token, missing/malformed/disallowed `Origin` (deployment), or wrong deletion password |
| `404` | Item/category not found, unknown route |
| `409` | Database integrity conflict or duplicate username |
| `413` | Request body exceeds the proxy/backend limit |
| `429` | Login/registration rate limit exceeded |
| `500` | Unexpected server error (class logged; details not returned) |
| `503` | Search or recommendation dependency unavailable; the message is generic |

## Security limitations

- Anonymous users can read the catalog, search, and request-scoped
  recommendations. These surfaces are read-only and bounded, but search and
  text-preference requests each call Ollama.
- Admin catalog and embedding endpoints require an authenticated `ADMIN`
  session plus a CSRF token for mutations. There is no unauthenticated fallback.
- `/api/v1/users/me/**` is scoped to the session owner; no user id is accepted
  from the client.
- Login/registration are rate-limited per process. There is no account lockout,
  MFA, audit log, or email reset.
- The backend binds to `127.0.0.1` by default; Ollama binds to
  `127.0.0.1:11434`. The Phase 10 deployment publishes only
  `127.0.0.1:8443` and keeps the backend and database on an internal network.
- Deployment rejects unsafe requests whose `Origin`/`Referer` is missing,
  malformed, or not in `ALLOWED_ORIGINS` (empty allow-list in development, where
  the check is inert).
- Dependency failure responses and logs no longer include exception messages;
  exception class names are logged server-side.
- Sessions are in-memory and single-node. No JWT, refresh token, or shared
  session store exists.
- Search query text can appear in failure logs. Preference text and credentials
  are not logged.
- Authentication is not a production-readiness claim. See
  [security.md](security.md).
