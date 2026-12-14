# Architecture

## Status

Phase 9 adds a test-only multi-dataset evaluation framework, bounded robustness
sweeps, explanation-to-signal contract tests, quality safeguards, and a bounded
performance profile. No production recommendation algorithm, weight, migration,
route, or output field changed. Phase 8's transparent item-item collaborative
baseline over explicit feedback and evidence-aware hybrid ranking remain the
runtime behaviour.

The system is a Spring Boot backend with PostgreSQL 17 + pgvector, Flyway
migrations, BCrypt credentials, server-side sessions, CSRF protection, catalog
CRUD, an Ollama-backed embedding provider, bounded batch generation, persistent
768-dimensional vectors, exact semantic retrieval, PostgreSQL full-text search,
reciprocal rank fusion, calibrated recommendation scoring, item-item
collaborative scoring, hybrid blending, MMR diversification, grounded
explanations, and React catalog, search, account, and recommendation pages.

Matrix factorization, implicit behavior tracking, model training, precomputed
similarity tables, and production operations remain out of scope and are
introduced only by explicit approval. This is not a production-readiness claim.

## Style

Modular monolith, Spring MVC, package-by-feature, with ArchUnit boundaries added
in a later phase. No microservices, Kafka, or Elasticsearch.

```text
React SPA (server-side session cookie, CSRF double-submit)
   |
   v
REST API (Spring Security: public catalog/search/recommendation, authenticated /me, ADMIN /admin)
   |
   +-- identity        users, BCrypt, sessions, CSRF, roles, bootstrap (Phase 7)
   +-- catalog         items, categories, tags, admin CRUD     (Phase 3)
   +-- personalization preferences, feedback, hybrid /me recommendations (Phase 7/8)
   +-- embedding       Ollama client, embedding jobs           (Phase 4)
   +-- search          semantic + lexical hybrid retrieval     (Phase 5)
   +-- recommendation  content scoring, item-item CF,
   |                   hybrid blend, MMR, explanations         (Phase 6/8)
   +-- evaluation      offline metrics, synthetic datasets, robustness
   |                   sweeps, explanation contracts, profiles (Phase 6/8/9, test-only)
   +-- analytics       event aggregates, admin dashboards      (planned)
   +-- common          errors, pagination, config              (Phase 3)
   |
   +--> PostgreSQL 17 + pgvector 1.0.0
   +--> Redis 8.2 (provisioned, unused)
   +--> Ollama v0.40.22 on the Windows host (loopback only)
```

## Implemented packages (Phase 7)

| Package | Responsibility |
|---|---|
| `com.recosherai.identity.config` | Security/personalization properties, filter chain, BCrypt, roles |
| `com.recosherai.identity.domain` | `AppUser`, `Role`, `FeedbackAction` |
| `com.recosherai.identity.persistence` | User, preference, and feedback JDBC repositories |
| `com.recosherai.identity.security` | Principal, user details, JSON auth handlers, rate limiting |
| `com.recosherai.identity.service` | Registration, preferences, feedback, personalization, deletion, bootstrap |
| `com.recosherai.identity.api` | Auth and `/users/me` controllers, DTOs |

| Package | Responsibility |
|---|---|
| `com.recosherai.catalog.domain` | `Category`, `CatalogItem` JPA entities |
| `com.recosherai.catalog.repository` | Spring Data repositories, specifications, candidate query |
| `com.recosherai.catalog.service` | Catalog read/write logic, tag normalization, sorting |
| `com.recosherai.catalog.api` | Public and admin controllers, DTOs |
| `com.recosherai.embedding.config` | Embedding model, timeout, batch, retry properties |
| `com.recosherai.embedding.provider` | Provider interface and Ollama HTTP implementation |
| `com.recosherai.embedding.input` | Deterministic input builder and SHA-256 hashing |
| `com.recosherai.embedding.service` | Candidate selection, batch orchestration, status |
| `com.recosherai.embedding.persistence` | pgvector JDBC repository and stored metadata |
| `com.recosherai.embedding.api` | Local-only admin run/status/metadata endpoints |
| `com.recosherai.search.config` | Fusion constant, candidate/page/query limits |
| `com.recosherai.search.domain` | Candidates, RRF fusion, mode parsing, tie-breaking |
| `com.recosherai.search.persistence` | Exact cosine JDBC and PostgreSQL FTS repositories |
| `com.recosherai.search.service` | Validation, orchestration, fallback, explanations |
| `com.recosherai.search.api` | `GET /api/v1/search`, response DTOs, signals |
| `com.recosherai.recommendation.config` | Content weights/thresholds/limits, collaborative bounds, hybrid weights |
| `com.recosherai.recommendation.domain` | Candidate models, calibrated scorer, MMR, discovery ordering, item-item scorer, hybrid ranker |
| `com.recosherai.recommendation.persistence` | Bounded exact-cosine and collaborative JDBC candidate repositories |
| `com.recosherai.recommendation.service` | Validation, content strategies, hybrid orchestration, cold start, fallback, reasons |
| `com.recosherai.recommendation.api` | Similar, preference, discovery, and hybrid response models |
| `com.recosherai.common.api` | Pagination wrapper, error envelope, system info |
| `db.migration` / `db.seed` | Flyway schema and deterministic demo seed |

## Planned modules

| Module | Responsibility |
|---|---|
| `identity` | Implemented in Phase 7: registration, login, BCrypt, server-side sessions, CSRF, `USER`/`ADMIN` roles, rate limits, bootstrap |
| `personalization` | Implemented in Phase 7: explicit category/text preferences, one-row-per-item feedback, authenticated recommendation bridge |
| `embedding` | Implemented in Phase 4: Ollama client, content hashing, bounded batch indexing, model/version tracking, re-embedding |
| `search` | Implemented in Phase 5: exact pgvector cosine, PostgreSQL full-text search, reciprocal rank fusion, filters |
| `recommendation` | Implemented in Phase 6/8: content candidate generation, calibrated scoring, negative suppression, MMR, cold start, grounded reasons, item-item collaborative baseline, hybrid blending |
| `evaluation` | Temporal splits, Precision/Recall/NDCG/MAP/MRR, coverage, diversity, novelty. Phase 5, Phase 6, and Phase 8 each have a test-only evaluation suite, not a general evaluation module. |
| `analytics` | Daily aggregates, CTR, save rate, latency |
| `admin` | Catalog management and embedding status (implemented); evaluation runs, analytics, audit log (planned) |

## Data model

Implemented by Phase 7:

- `categories`
- `catalog_items` (including generated `search_vector`)
- `catalog_item_tags`
- `catalog_item_embeddings`
- `users`
- `user_preferences`
- `user_preferred_categories`
- `user_item_feedback`

Constraints, checks, foreign keys, timestamps, and indexes are documented in
[database.md](database.md). `catalog_items.active` is the soft-delete flag.

Not implemented: refresh/session token tables (sessions are in-memory), event or
interaction logs, recommendation impressions, and analytics aggregates.
- `recommendation_requests`, `recommendation_results`
- `evaluation_runs`
- `analytics_daily`
- `admin_audit_log`

### Embedding strategy

- `catalog_item_embeddings.embedding` stores pgvector values validated at 768
  dimensions for `nomic-embed-text:v1.5`.
- Unique `(catalog_item_id, model, model_version)` prevents duplicates.
- `content_hash` supports change detection; a failure never overwrites a valid
  READY vector.
- Successful writes use JDBC `ON CONFLICT DO UPDATE`; JPA handles catalog CRUD.
- Search uses an exact cosine scan in Phase 5. No HNSW/IVFFlat index exists,
  which is a measured decision for a 13-item catalog; see
  [performance.md](performance.md).
- Model/version changes create new rows and keep old ones for rollback. Search
  filters on the configured identity and never mixes identities.

See [embeddings.md](embeddings.md).

## Embedding flow (implemented)

```text
POST /api/v1/admin/embeddings/run
  -> bounded candidate query (missing/failed/stale first)
  -> detached snapshots (no DB transaction during HTTP)
  -> deterministic text + SHA-256 hash
  -> skip when READY + same hash + same dimensions
  -> bounded provider batches (default 8)
  -> POST http://127.0.0.1:11434/api/embed
  -> validate count, 768 dimensions, finite components, non-zero norm
  -> pgvector upsert per item
  -> record FAILED without overwriting READY
  -> return candidates/embedded/skipped/failed/duration
```

Nothing runs at startup. The endpoint requires an authenticated `ADMIN`
session and is restricted to loopback for local development.

## Search flow (implemented)

```text
GET /api/v1/search?q=...&mode=hybrid&category=...&active=true&page=0&size=10
  -> normalize query, parse mode, normalize category, validate paging
  -> semantic branch (unless lexical-only):
       verify provider identity (model/version/dimensions)
       embed query once (no writes)
       validate dimension, finite values, non-zero norm
       exact cosine `<=>` over READY + compatible + active + category rows
  -> lexical branch (unless semantic-only):
       websearch_to_tsquery('english', ?)
       generated title(A)/description(B) vector
       + category(C) + tags(D) at query time
       ts_rank_cd ordering, active + category filters
  -> reciprocal rank fusion: 1/(60+rank), dedupe, deterministic ties
  -> bounded page slice
  -> load catalog summaries for the page
  -> attach rank, mode, actual signals, grounded explanation
```

Failure handling is part of the flow:

- one branch fails in hybrid mode -> `degraded=true`, notice, other branch's
  results;
- both branches fail in hybrid mode -> `503`;
- a single-mode request whose branch fails -> `503`;
- no branch ever fabricates candidates or scores.

See [search.md](search.md) for the contract and [search-evaluation.md](search-evaluation.md)
for measured retrieval quality.

## Recommendation flow (implemented)

Public request-scoped endpoints (Phase 6):

```text
request
  -> validate and normalize bounded preferences
  -> load source/positive/negative items and category filters
  -> exact-cosine candidate query over READY, compatible, active embeddings
  -> calibrated weighted score + relevance gates
  -> negative penalty and hard suppression
  -> MMR diversity rerank (optional)
  -> load summaries and attach grounded reasons
  -> return ranked results
```

Authenticated `/users/me/recommendations` (Phase 8) adds one stage:

```text
stored explicit signals
  -> bounded content request + engaged-item exclusions
  -> item-item collaborative query (explicit feedback only):
       LIKE 1.0 / saved-only 0.50 seeds, activity damping
       requester excluded, >= 2 distinct other users
       bounded by candidate limit, feedback guard, statement timeout
  -> normalize + support confidence
  -> apply negative suppression to collaborative-only candidates
  -> evidence-aware hybrid blend (content 0.65 / collaborative 0.35)
  -> MMR once over the merged list
  -> aggregate collaborative metadata + grounded reasons
  -> return ranked results
```

When collaborative evidence is absent, unsupported, over the feedback guard, or
timed out, the Phase 6 content response is returned unchanged with a stable
reason code. Explanations remain template-based; no LLM is used.

### Evaluation framework (Phase 9, test-only)

```text
seed + spec (seed, density, popularity, affinity, noise, cold counts)
  -> deterministic synthetic dataset
       train rows + per-user holdout (holdout is never persisted)
       clustered 768-dim item vectors
  -> disposable Testcontainers PostgreSQL/pgvector schema
       seed categories, items, embeddings, synthetic users, train feedback
  -> real content/collaborative/hybrid services
  -> per-user rankings
  -> shared metrics (P@K, R@K, NDCG@K, MRR, coverage, cold start,
     diversity, Gini, top-decile share, density segments)
  -> bounded robustness sweeps + top-K Jaccard stability
  -> CSV artifacts under E:\RecoSphereAI\.cache\phase9
```

The framework lives under `backend/src/test/java/com/recosherai/evaluation`.
Production packages do not depend on it. Held-out rows are excluded from the
database, request seeds, candidate generation, similarity computation, and
scoring, and a test asserts the persisted feedback set equals the training set
exactly.

## API surface

Implemented through Phase 8:

- catalog reads: `GET /api/v1/catalog`, `/catalog/{id}`, `/catalog/categories`
- `GET /api/v1/search` with `q`, `mode`, `category`, `active`, `page`, `size`
- recommendations: `GET /api/v1/recommendations/similar/{itemId}`,
  `POST /api/v1/recommendations`, `GET /api/v1/recommendations/discover`
- auth: `GET /api/v1/auth/csrf`, `POST /api/v1/auth/register`,
  `/auth/login`, `/auth/logout`, `GET /api/v1/auth/me`
- personalization: `GET/PUT/DELETE /api/v1/users/me/preferences`,
  `GET/POST/DELETE /api/v1/users/me/feedback`,
  `GET /api/v1/users/me/recommendations` (hybrid), `DELETE /api/v1/users/me`
- admin catalog CRUD and embedding run/status/metadata under `/api/v1/admin/**`
- `GET /api/v1/system/info` and `GET /actuator/health`

Planned: evaluation/analytics endpoints, item detail and onboarding pages, and
richer embedding administration. See [api.md](api.md) for request and response
details.

## Frontend

The frontend provides the layout, landing page, read-only catalog browser, a
hybrid search page, recommendation pages, authentication, profile/feedback, and
an authenticated personalized page. The catalog page uses TanStack Query and the
paginated public API. The search page adds a 300 ms debounce, mode/category
selectors, pagination, loading/empty/error states, a degraded-mode notice, and
grounded relevance cards; TanStack Query aborts stale requests. The public
recommendation page offers discovery, similar-item, and explicit preference
modes, bounded item/category pickers, negative selection, an MMR toggle, and
loading/empty/error/fallback states. The authenticated personalized page renders
hybrid/collaborative metadata, support counts, aggregate-only notices, and
per-item feedback controls. Vite proxies `/api` to the backend on port 8081.

Planned pages: onboarding, item detail, feedback history filters, evaluation
runs, analytics.

## Deployment (planned)

- Docker Compose: PostgreSQL + pgvector, Redis, backend, frontend.
- Ollama runs natively on Windows so it can use the RTX 3050.
- A local backend reaches Ollama at `127.0.0.1:11434`; a containerized backend
  would use `host.docker.internal:11434`.
- GitHub Actions: backend tests with Testcontainers, frontend lint/test/build,
  Docker image build. CI uses a deterministic fake embedding provider; real
  Ollama tests skip when the model is unavailable.

## Quality gates

- ArchUnit module-boundary tests (later).
- Testcontainers integration tests for PostgreSQL + pgvector (active now) and
  Redis (later).
- Deterministic fake provider for unit tests; real Ollama tests are explicitly
  skipped when the local model is unavailable.
- Storage guard script in every build/test entry point.
