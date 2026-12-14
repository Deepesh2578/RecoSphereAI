# Hybrid catalog search

Phase 5 adds read-only search over the catalog. It combines an exact pgvector
cosine retriever with PostgreSQL full-text search and fuses both ranked lists
with Reciprocal Rank Fusion (RRF). Results carry only retrieval signals that
were actually produced, plus a short deterministic explanation.

This is not a recommendation system. There is no personalization, no behavior
tracking, no user profile, no LLM, and no cross-encoder or learned reranker.

## Endpoint

```text
GET /api/v1/search
```

| Parameter | Type | Default | Rules |
|---|---|---|---|
| `q` | string | required | Non-blank after whitespace normalization; max 200 characters |
| `mode` | string | `hybrid` | `hybrid`, `semantic`, or `lexical` |
| `category` | string | none | Category slug, case-insensitive |
| `active` | boolean | `true` | `true` = active only; `false` = inactive only |
| `page` | integer | `0` | `>= 0` |
| `size` | integer | `10` | `1..50` (`recosphere.search.max-page-size`) |

Unknown modes, blank or over-long queries, negative pages, and oversized pages
return the standard `400` error envelope. A dependency failure returns `503`
with a message that does not expose internals.

Example:

```bash
curl "http://127.0.0.1:8081/api/v1/search?q=lighthouse%20town&mode=hybrid&size=3"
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
  "size": 3,
  "totalElements": 11,
  "totalPages": 4
}
```

The envelope is stable and always includes `query`, `mode`, `degraded`,
`notice`, `content`, `page`, `size`, `totalElements`, and `totalPages`.

### Why `totalElements` is a candidate count

`totalElements` is the size of the fused candidate set, not the size of the
whole catalog. Semantic mode has no similarity threshold, so a semantic or
hybrid request can return up to `candidate-limit` nearest neighbours even when
the query is unrelated. Lexical mode returns only rows whose document matches
the tsquery.

## Retrieval

### Semantic retrieval

- One query embedding per request through the existing `EmbeddingProvider`
  (`nomic-embed-text:v1.5`, 768 dimensions). Search never calls the embedding
  job and never writes to the database.
- The provider identity (model, version, dimensions) must match
  `recosphere.embedding` configuration before embedding is attempted. A
  mismatch is reported as unavailable, not as an empty result.
- Exact cosine distance `<=>` over all eligible rows. There is deliberately no
  HNSW/IVFFlat index in Phase 5; see [performance.md](performance.md).
- Eligibility is enforced in SQL:
  - `status = 'READY'`
  - `model`, `model_version`, and `dimensions` match the configured identity
  - `vector_dims(embedding)` equals the configured dimensions
  - `embedding IS NOT NULL`
  - `active` matches the request (default `true`)
  - optional category slug match
- Ordering is `embedding <=> query_vector, catalog_item_id ASC`, so ties are
  deterministic. The response exposes `1 - distance` rounded to 6 decimals as
  `semanticSimilarity`.
- Query vectors are validated before use: correct dimension, finite components,
  non-zero norm. Invalid provider output becomes a `503`, never a fake score.

### Lexical retrieval

`V5__add_catalog_search_vector.sql` adds a stored generated `search_vector`:

```text
title       weight A
description weight B
```

Category name (weight C) and tags (weight D) are appended at query time because
they live in related tables. This avoids duplicating catalog text and creating a
second source of truth. The query joins `categories` and aggregates
`catalog_item_tags` through a lateral subquery.

- Query parsing uses `websearch_to_tsquery('english', ?)`. The query text is a
  bind parameter, never concatenated into SQL. Malformed search syntax cannot
  change the statement.
- Ranking uses `ts_rank_cd(document, tsquery)` descending, then item id
  ascending.
- Empty documents and stop-word-only queries produce no lexical matches instead
  of matching everything.
- A GIN index on `search_vector` exists and is usable; at 13 catalog rows the
  planner normally prefers a sequential scan, which is the correct plan for a
  tiny table.

## Fusion

`ReciprocalRankFusion` receives two independently ranked lists. For each item in
each list:

```text
score += 1 / (fusionConstant + rank)
```

- `fusionConstant` defaults to `60` (`SEARCH_FUSION_CONSTANT`).
- Each list is capped at `candidate-limit` (default `50`,
  `SEARCH_CANDIDATE_LIMIT`) before fusion.
- Duplicate ids are merged, contributions are summed, and each item appears
  once.
- A duplicate inside one list is reduced to its best (lowest) rank defensively.
- Ordering: fused score descending, then better semantic rank, then better
  lexical rank, then item id ascending.
- Raw cosine similarity and `ts_rank_cd` are never compared directly; RRF only
  uses ranks, which removes the scale mismatch.

Pagination is applied to the fused, sorted list. The endpoint loads catalog
details for the requested page only, so each request performs one page-sized
entity read.

## Modes and failure behavior

| Mode | Runs | Failure behavior |
|---|---|---|
| `hybrid` (default) | semantic + lexical | one retriever failing returns the other with `degraded=true` and a `notice`; both failing returns `503` |
| `semantic` | semantic only | `503` when embedding or vector retrieval is unavailable |
| `lexical` | lexical only | `503` when full-text retrieval is unavailable |

A degraded hybrid response is never presented as normal fusion. The frontend
shows the notice, and `degraded` is part of the response contract. There is no
silent empty page that looks like "no matches" when a dependency is down.

## Explanations

Each result contains one of three sentence templates derived from the candidate
that fusion actually saw:

- both: "Matched by both semantic similarity (semantic rank N) and lexical terms
  (lexical rank M)."
- semantic only: "Matched by semantic similarity (semantic rank N); no lexical
  term match."
- lexical only: "Matched by lexical terms (lexical rank M); no semantic match."

No LLM, no generated prose, and no claim about why a user would like an item.
`signals` contains the raw ranks and scores used by those sentences. Nulls mean
the retriever did not return that item, not "score zero".

## Filters and ordering

- `active` defaults to `true`. `active=false` returns inactive items only, which
  is useful for administration and verification.
- `category` is matched against `categories.slug` and normalized to lowercase.
- Both filters are applied inside each retriever before fusion, so a filtered
  hybrid request cannot leak an out-of-category item from the other list.
- Ordering is deterministic across repeated requests for the same query and
  filters.

## Security and privacy

- Only catalog summary fields, rank, mode, signals, and the explanation are
  returned. Stored vectors, content hashes, failure reasons, model internals,
  and SQL are never exposed.
- `q` is bound as a parameter for both retrievers. Injection-shaped strings are
  treated as literal query text.
- The search endpoint is read-only and unauthenticated, like the rest of Phase
  5. It is loopback-bound and local-development-only. See
  [security.md](security.md).
- Query text is not logged on success. Failure logs include the query string and
  exception type, so do not search for secrets in a shared log environment.

## Configuration

```yaml
recosphere:
  search:
    fusion-constant: ${SEARCH_FUSION_CONSTANT:60}
    candidate-limit: ${SEARCH_CANDIDATE_LIMIT:50}
    default-page-size: ${SEARCH_DEFAULT_PAGE_SIZE:10}
    max-page-size: ${SEARCH_MAX_PAGE_SIZE:50}
    max-query-length: ${SEARCH_MAX_QUERY_LENGTH:200}
```

Properties are validated at startup: positive constants and limits, and
`default-page-size <= max-page-size`.

## Measured behavior

On the 13-item live catalog with 13 READY embeddings, repeated warm requests for
the same query measured roughly:

| Mode | Mean | Maximum |
|---|---|---|
| Lexical | 54 ms | 290 ms (first request) |
| Semantic | 120 ms | 143 ms |
| Hybrid | 90 ms | 103 ms |

The semantic mean is dominated by the local Ollama embedding call and varies
with model load. The deterministic evaluation run measured different absolute
numbers (semantic 423 ms mean, hybrid 80 ms mean) because each query was new.
See [performance.md](performance.md) for plans and caveats, and
[search-evaluation.md](search-evaluation.md) for quality metrics.

## Known limitations

- No approximate vector index. Exact scans are fine here but do not scale to a
  large catalog without a deliberate index decision.
- No similarity threshold. Semantic and hybrid modes return nearest neighbours
  even for unrelated or low-information queries; lexical mode returns nothing.
  The scores make this visible but the UI does not hide weak matches.
- Lexical search is English-configured (`'english'` dictionary) and uses
  `websearch_to_tsquery`, so stemming, stop words, and operator behavior are
  English-specific.
- Category and tag text are weighted at query time, so the generated vector and
  the query-time document can differ until a future migration materializes
  related text.
- No fuzzy/typo matching beyond PostgreSQL stemming.
- No learned reranker, no personalization, and no click feedback.
- `totalElements` counts the bounded candidate set, not all matching catalog
  rows.
- Query embedding uses the same local model as indexing. Changing the model
  requires re-embedding and a coordinated configuration change; search never
  re-embeds automatically.
