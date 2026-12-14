# Phase 5 verification report

Date: 2026-12-13 (local), 2026-12-12 UTC for service timestamps.

## Result

Phase 5 hybrid semantic catalog search is implemented and verified for the
local-development scope. All executed checks passed:

- Backend: **101 tests passed, 0 failed, 0 skipped**.
- Frontend: **23 tests passed**, ESLint clean, production build succeeded.
- Flyway: `V5` applied successfully; schema is at version 5.
- Live: hybrid, semantic, and lexical requests returned ranked results with
  grounded explanations, filters, pagination, and validation.
- Evaluation: deterministic 20-item / 15-query run completed against the real
  local model.

This is **not** a production-readiness claim. The service is single-node,
loopback-bound, unauthenticated, and evaluated on a synthetic 20-item dataset.

## 1. Scope compliance

Implemented:

- exact pgvector cosine semantic retrieval
- PostgreSQL full-text lexical retrieval
- reciprocal rank fusion with deterministic ordering and dedupe
- category and active filters, pagination, query/mode validation
- grounded result explanations from actual retrieval signals
- `GET /api/v1/search`
- frontend search page
- deterministic search evaluation
- unit, integration, controller, and frontend tests
- documentation

Not implemented (intentionally): personalized recommendations, collaborative
filtering, behavior tracking, recommendation feeds, AI/LLM explanations, chat,
profiles, authentication, new embedding models, LangChain4j, HNSW/IVFFlat, and
Phase 6 work.

## 2. Preflight inventory

| Item | Observed |
|---|---|
| Database | PostgreSQL 17.12, pgvector 1.0.0, `127.0.0.1:5433` |
| Backend | packaged jar, `127.0.0.1:8081` |
| Ollama | `127.0.0.1:11434`, model `nomic-embed-text:v1.5` |
| Catalog | 13 items, 11 active |
| Embeddings | 13 READY, all 768 dimensions, 0 FAILED |
| Existing migrations | `V1`-`V4` plus repeatable seed |
| Existing indexes | catalog listing/tag/embedding lookup indexes |
| Frontend | React 19 + Vite; `/search` was a placeholder before this phase |
| C: free | ~3.59 GB (warning active) |
| E: free | ~152 GB |

No auth, recommendation, interaction, or evaluation tables existed. No vector
similarity index existed. No Phase 6 work was started.

## 3. V5 migration and schema

`V5__add_catalog_search_vector.sql` adds:

- `catalog_items.search_vector tsvector GENERATED ALWAYS AS (...) STORED`
- title weight A, description weight B, English dictionary
- GIN index `idx_catalog_items_search_vector`
- a column comment explaining query-time category/tag weighting

Category and tag text stay in their tables and are weighted at query time
(weight C and D). This avoids duplicating catalog text.

Verification:

```text
flyway_schema_history:
  1 enable vector extension
  2 create catalog schema
  3 create catalog indexes
  (repeatable) seed demo catalog
  4 create catalog embeddings
  5 add catalog search vector     <- success = t
```

```text
search_vector | tsvector | is_generated = ALWAYS
idx_catalog_items_search_vector | USING gin (search_vector)
```

`V1`-`V4` were not modified. The migration is forward-only and additive.

## 4. Semantic retrieval

Verified behavior:

- Query embedding is one provider call per request; search never writes.
- Provider identity (model, model version, dimensions) must match configuration.
- Only `status = 'READY'`, matching model/version/dimensions,
  `vector_dims(embedding) = 768`, non-null embeddings, and active rows are
  eligible.
- Category and active filters are applied in SQL.
- Ordering is exact cosine distance then item id; similarity is
  `1 - distance`, rounded to 6 decimals.
- Invalid vectors (wrong size, non-finite, zero norm) fail as unavailable.

Live example (`q=lighthouse town`, semantic, size 3):

```text
#1 Lantern Harbor          sim=0.602049
#2 Signal at Low Tide      sim=0.483818
#3 The Cartographer's Orbit sim=0.434612
```

Integration tests also excluded an inactive item, a FAILED embedding, an item
embedded by another model, a 3-dimensional row, and an item with no embedding
row.

## 5. Lexical retrieval

Verified behavior:

- `websearch_to_tsquery('english', ?)` with bound parameters.
- title(A)+description(B) generated vector plus category(C)+tags(D) at query
  time.
- `ts_rank_cd` descending, item id ascending.
- Stop-word-only queries return no lexical matches instead of everything.
- Adversarial query strings are treated as text and cannot alter the statement.

Live example (`q=lantern`, lexical, size 3):

```text
mode=lexical total=1
#1 Lantern Harbor lexRank=1 score=1.0
```

Category, tag, title, and description matches were exercised in
`SearchIntegrationTest`; a multi-word description phrase matched the expected
item.

## 6. Hybrid fusion

Verified behavior:

- RRF contribution `1 / (60 + rank)` per retriever.
- Candidate lists capped at 50 before fusion.
- Dedupe by item id; contributions summed; emitted once.
- Deterministic order: score desc, semantic rank, lexical rank, item id.
- Pagination is applied after fusion.
- Raw cosine and `ts_rank_cd` are never compared directly.

Live example (`q=lantern harbor`, hybrid, page 1, size 3):

```text
total=11 totalPages=4 itemsOnPage=3
#4 The Salt Archive
#5 Mapping the Deep
#6 The Last Analog Cinema
```

The first page ranked Lantern Harbor #1 with both signals true and the grounded
"both" explanation.

## 7. Filters and pagination

- `active` defaults to `true`.
- `active=false` returns inactive items only; live check returned the inactive
  `Phase Three Verification Item Updated` item.
- `category=documentaries` live check returned only documentaries from hybrid
  mode.
- Filters are applied inside each retriever before fusion.
- `page=0..n`, `size=1..50`; deep pages return stable slices.
- Integration test paginated a 3-item fused set one item at a time and observed
  ranks 1, 2, 3 with consistent totals.

## 8. Explanations

Explanations are fixed templates derived from the fused candidate:

- both signals -> both sentence with semantic and lexical ranks
- semantic only -> semantic sentence plus "no lexical term match"
- lexical only -> lexical sentence plus "no semantic match"

No LLM, no generated recommendation rationale, no unsupported claim. `signals`
carries the ranks/scores used by the sentence; nulls mean the item was absent
from that retriever's list.

## 9. API contract and validation

Live validation checks:

| Request | Result |
|---|---|
| `?q=` | `400`, "q must not be blank" |
| 201-character query | `400`, "q must be at most 200 characters" |
| `mode=fuzzy` | `400`, allowed modes listed |
| `size=51` | `400`, "size must be at most 50" |
| `page=-1` | `400`, validation field error |
| valid hybrid request | `200`, stable envelope |

Response envelope fields: `query`, `mode`, `degraded`, `notice`, `content`,
`page`, `size`, `totalElements`, `totalPages`. Each result has `item`, `rank`,
`mode`, `signals`, `explanation`. No vectors, hashes, or internal fields are
returned.

`totalElements` is the bounded fused candidate count, not the whole catalog.

## 10. Failure and degradation

Covered by unit/integration tests with fake providers:

- semantic failure in semantic mode -> `503`
- lexical failure in lexical mode -> `503`
- one retriever failing in hybrid -> `200`, `degraded=true`, notice, other list
- both retrievers failing in hybrid -> `503`
- provider identity mismatch -> unavailable, no embedding call, no empty result
- provider outage -> unavailable, no fabricated vectors
- malformed/short/zero query vector -> unavailable

`ApiExceptionHandler` maps `SearchUnavailableException` to `503` with a generic
message; details are logged. The frontend displays the degraded notice and
surfaces `503` as an error state, not an empty result.

## 11. Search evaluation

Deterministic dataset: 20 synthetic items, embedded by the real model. Queries:
15 total, 13 judged, 2 controls. K = 5.

| Mode | P@5 | Recall@5 | MRR | NDCG@5 | Mean latency | p95 |
|---|---|---|---|---|---|---|
| Lexical | 0.2154 | 0.7692 | 0.7692 | 0.7692 | 10.8 ms | 31 ms |
| Semantic | 0.2615 | 1.0000 | 1.0000 | 0.9928 | 423.2 ms | 2,339 ms |
| Hybrid | 0.2615 | 1.0000 | 1.0000 | 1.0000 | 79.6 ms | 173 ms |

Control observations:

- `submarine warfare in the arctic`: lexical 0; semantic 5 (similarity
  ~0.44-0.55); hybrid 5.
- `the`: lexical 0; semantic 5; hybrid 5.

Interpretation is constrained: most queries have one relevant item, so P@5 is
capped at 0.2 for them; unjudged results count as non-relevant; 20 items and one
author's judgments are not a benchmark. Full methodology and limitations:
[../search-evaluation.md](../search-evaluation.md).

## 12. Query plans and indexes

Lexical, 13-row table:

- normal plan: sequential scan -> sort -> limit, ~0.1 ms
- this is correct at 13 rows
- forcing seqscan off produced a Bitmap Index Scan on
  `idx_catalog_items_search_vector`, ~0.2 ms, proving the GIN index is usable

Semantic:

- index scan on `idx_catalog_item_embeddings_model`
- nested-loop join to active items
- exact `<=>` sort over 11 eligible 768-d vectors
- ~0.9 ms

No HNSW/IVFFlat was added. The decision, trade-offs, and scaling notes are in
[../performance.md](../performance.md).

## 13. Latency and resources

Repeated warm live requests (`lighthouse town`, size 10, 8 samples):

| Mode | Mean | Max |
|---|---|---|
| Lexical | 54.0 ms | 290 ms (first call) |
| Semantic | 119.8 ms | 143 ms |
| Hybrid | 89.9 ms | 103 ms |

Semantic/hybrid latency is dominated by the local Ollama call. No load test was
run. Database size was 8,334 kB; no new container, model, or runtime was
installed.

## 14. Live functional verification

Against the packaged backend, Compose PostgreSQL, and project-local Ollama:

- `GET /actuator/health` -> `UP`
- `GET /api/v1/system/info` -> phase `phase-5-search`
- hybrid `lantern harbor` -> Lantern Harbor #1, both signals, grounded sentence
- semantic `lighthouse town` -> Lantern Harbor #1, similarity 0.602049
- lexical `lantern` -> Lantern Harbor only, lexical score 1.0
- category filter -> documentaries only
- `active=false` -> inactive item only
- page 1 of hybrid -> ranks 4-6, totals stable
- validation cases -> `400` as listed above
- V5 applied on startup; 13 READY embeddings still present

## 15. Backend automated tests

Command:

```powershell
mvn -f E:\RecoSphereAI\backend\pom.xml test
```

Result: **101 tests, 0 failures, 0 errors, 0 skipped** (about 1 minute).

New Phase 5 coverage (42 tests):

| Test class | Tests | Focus |
|---|---|---|
| `ReciprocalRankFusionTest` | 7 | scoring, dedupe, ties, input limits |
| `SearchServiceTest` | 14 | validation, modes, fallback, model identity, pagination |
| `SearchControllerTest` | 7 | HTTP contract, defaults, errors |
| `SearchIntegrationTest` | 13 | real PostgreSQL/pgvector FTS, filters, exclusions, injection, fallback |
| `SearchEvaluationIntegrationTest` | 1 | real-model deterministic metrics |

Existing suites were retained (catalog, embeddings, provider, system). The real
Ollama test ran rather than skipping; the evaluation test also ran against the
real model on a Testcontainers database.

## 16. Frontend automated tests

Result: **23 tests passed across 5 files**.

New coverage:

- search query-string construction and allow-listed parameters
- abort signal and error-message extraction
- abort-error detection without a DOMException global
- debouncer latest-value, cancel, and flush semantics
- static rendering of idle, loading, error, empty, degraded, and populated states
- rank, signals, explanation, category, and pagination rendering

Commands:

```powershell
npm.cmd test     # 23 passed
npm.cmd run lint # clean
npm.cmd run build # tsc + vite, success
```

## 17. Frontend implementation

- `/search` route now renders `SearchPage` instead of a placeholder.
- Query input (search type), mode selector (`hybrid`/`semantic`/`lexical`),
  category selector from the public category API.
- 300 ms debounce; TanStack Query aborts stale requests when the key changes.
- Loading, idle, error, empty, degraded, and result states.
- Result cards show rank, title, category, year, tags, grounded explanation, and
  semantic/lexical rank labels plus similarity when present.
- Pagination controls use the backend `page`/`totalPages`.
- Catalog page and its behavior were preserved.
- No vectors or internal fields are displayed because the API does not return
  them.

## 18. Security review

- Search SQL uses bind parameters in both retrievers.
- `websearch_to_tsquery` handles malformed search syntax safely.
- Query, mode, page, and size are validated; page size is capped at 50.
- Only catalog summary fields and retrieval signals are returned.
- Search is read-only and never triggers re-embedding.
- The endpoint is unauthenticated and has no rate limit; it is loopback-bound
  and local-development-only.
- Failure logs can include the normalized query string.
- No TLS, CORS policy, audit log, or abuse controls exist.

These are documented gaps, not resolved controls. See [../security.md](../security.md).

## 19. Storage, caches, and cleanup

- All new artifacts, logs, and test output stayed on E:.
- No models were downloaded, no runtimes installed, no global Docker/WSL
  settings changed.
- No caches were cleaned, no models deleted, no Docker prune/reset performed.
- C: free was ~3.59 GB before and after verification (warning remains).
- E: free was ~152 GB.
- Testcontainers databases were disposable; the Compose database retained its
  13 items and 13 embeddings.

## 20. Documentation and gate

Created or updated:

- `docs/search.md`
- `docs/search-evaluation.md`
- `docs/performance.md`
- `docs/api.md`
- `docs/architecture.md`
- `docs/database.md`
- `docs/migrations.md`
- `docs/troubleshooting.md`
- `docs/known-issues.md`
- `docs/security.md`
- `README.md`
- this report

No production-readiness, scale, or benchmark claim is made. Phase 5 stops here.
Phase 6 (identity/authentication/authorization per the roadmap) requires explicit
approval.
