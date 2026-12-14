# Phase 6 verification report

Date: 2026-12-13 (local), 2026-12-12 UTC for service timestamps.

## Result

Phase 6 content-based recommendations are implemented and verified for the
local-development scope. All executed checks passed:

- Backend: **156 tests passed, 0 failed, 0 errors, 0 skipped**.
- Frontend: **38 tests passed**, ESLint clean, production build succeeded.
- Schema: **no migration added**; Flyway remains at version 5.
- Live: discovery, similar-item, explicit-preference, negative-suppression,
  category-only, unrelated-text, and validation requests behaved as designed.
- Evaluation: deterministic 16-item synthetic run comparing discovery, content
  scoring, and MMR.
- Storage: all new artifacts stayed on E:; C: warning is unchanged.

This is **not** a production-readiness claim. The service is single-node,
loopback-bound, unauthenticated, and evaluated on a synthetic catalog with
hand-built vectors.

## 1. Scope compliance

Implemented:

- content-based similar-item recommendations;
- explicit, request-scoped preference recommendations;
- deterministic non-personalized discovery;
- bounded SQL candidate generation over stored embeddings;
- calibrated modular scoring with relevance gates;
- negative preference penalty and hard suppression;
- optional deterministic MMR diversity;
- cold-start and fallback handling;
- deterministic grounded reasons;
- offline evaluation;
- recommendation API and minimal frontend;
- backend unit/integration, controller, evaluation, and frontend tests;
- documentation.

Not implemented (intentionally): collaborative filtering, matrix factorization,
deep-learning recommenders, click/view/behaviour tracking, authentication, user
profiles, persistent preferences, LLM explanations, chat, scraping, agents,
automated training, new models/dependencies, and Phase 7 work.

## 2. Preflight inventory

| Item | Observed |
|---|---|
| Database | PostgreSQL 17.12, pgvector 1.0.0, `127.0.0.1:5433` |
| Backend | packaged jar, `127.0.0.1:8081` |
| Ollama | `127.0.0.1:11434`, `nomic-embed-text:v1.5`, 768 dimensions |
| Catalog | 13 items, 11 active |
| Embeddings | 13 READY, all 768 dimensions, 0 FAILED |
| Existing migrations | `V1`-`V5` plus repeatable seed |
| Existing indexes | catalog listing/tag/embedding lookup indexes; no ANN index |
| Frontend | React 19 + Vite; `/recommendations` was a placeholder |
| C: free | ~3.57 GB (warning active) |
| E: free | ~152.2 GB |

Embedding preflight found anisotropic similarities: catalog item-to-item
`0.661–0.841`, related text `~0.69–0.76`, unrelated text `~0.49–0.55`. This drove
the `0.60` absolute floor plus candidate-set z-score gate, rather than reusing
search defaults blindly.

## 3. Design and configuration

New package `com.recosherai.recommendation` with `api`, `config`, `domain`,
`persistence`, and `service` subpackages. No new dependency or migration.

Default configuration:

| Property | Value |
|---|---|
| `candidate-limit` | 100 |
| `default-limit` / `max-limit` | 10 / 50 |
| `positive-weight` / `text-weight` / `category-weight` | 0.55 / 0.35 / 0.25 |
| `multi-source-bonus` | 0.05 |
| `negative-penalty-weight` | 0.40 |
| `negative-similarity-threshold` / suppression | 0.78 / 0.82 |
| `min-similarity` / `min-z-score` | 0.60 / 0.0 |
| `min-candidates-for-z-score` | 3 |
| `mmr-lambda` | 0.70 |
| `default-diversity` | true |

## 4. Candidate generation

`JdbcRecommendationCandidateRepository` uses parameterised SQL with:

- active-item filter;
- matching model, version, `READY` status, configured dimension, and
  `vector_dims(embedding)`;
- positive and negative preference vectors read in the same statement;
- best positive and best negative cosine per candidate;
- optional text similarity;
- source, positive, negative, category, and result-category exclusion/filters;
- SQL `LIMIT` at `candidate-limit`;
- deterministic ordering.

The application never loads the full catalog for scoring. No ANN index was
added.

## 5. Scoring and gates

- Cosine components are rescaled by
  `clamp01((similarity - 0.60) / 0.40)`.
- Absolute gate drops evidence below 0.60.
- Relative gate drops below-mean candidates when at least 3 candidates have
  evidence and standard deviation is non-zero.
- Weighted average uses only active components.
- Negative similarity above 0.78 multiplies the score by
  `1 - 0.40 * negativeFactor`; at 0.82 or above the candidate is suppressed.
- Ordering: score, positive similarity, text similarity, category match, id.

Unit tests cover calibration, gates, weighting, multi-source evidence,
contradictory evidence, suppression, and deterministic ties.

## 6. Cold start and fallback

Verified by unit, integration, and live checks:

| Situation | Observed |
|---|---|
| No preferences | discovery, `personalized=false`, explicit notice |
| Negative only | discovery with those IDs excluded, `fallback=true` |
| Positive without usable embedding | discovery, `fallback=true`, notice |
| Category only | `preferences` strategy, no Ollama call, score 1.0 |
| Text only | one embedding call, then content scoring |
| No candidate passes | `200`, empty content, threshold notice |
| Source item without embedding | `200`, empty content, no-embedding notice |
| Provider mismatch/failure | structured `503` |

## 7. MMR and diversity

MMR uses
`lambda * (score / maxScore) - (1 - lambda) * max cosine to selected` over the
bounded candidate set with real stored vectors. Ties break by id. Missing
vectors produce a zero diversity penalty rather than fabricated similarity.
`diversityApplied` is true only when reranking actually ran with vectors.

Evaluation on the category-preference scenario:

| Strategy | P@5 | R@5 | NDCG@5 | Diversity |
|---|---|---|---|---|
| Content, no MMR | 1.0000 | 0.4167 | 1.0000 | 0.0000 |
| Content, MMR | 1.0000 | 0.4167 | 1.0000 | 0.7000 |

This shows MMR working on synthetic geometry; it does not prove MMR will never
trade relevance for diversity on real data.

## 8. Explanations

Reasons are deterministic and derived only from actual signals:

- source/positive cosine;
- text cosine;
- category match;
- negative penalty;
- discovery category/year.

No LLM, vectors, hashes, or internal metadata are exposed. Similar-item reasons
name the source title; preference reasons name the best positive item.

## 9. API contract and validation

Live checks against the packaged backend:

| Request | Result |
|---|---|
| `GET /recommendations/discover?limit=5` | `200`, discovery, `personalized=false`, null scores |
| `GET /recommendations/similar/{id}` | `200`, similar, grounded cosine reasons |
| `POST /recommendations` with positive + category | `200`, preferences |
| empty `POST` / `{}` | `200`, discovery |
| text `a quiet documentary about the ocean` | `200`, 3 results, text similarities 0.700/0.618/0.604 |
| text `quantum welding for satellites` | `200`, 0 results, threshold notice |
| positive + negative near-duplicate | `200`, 3 results, 1 suppressed, notice |
| category `documentaries` | `200`, 2 results, score 1.0 |
| `category=nope` | `400`, unknown slug |
| `limit=51` | `400`, max 50 |
| `limit=0` | `400`, field validation |
| malformed UUID | `400` |
| unknown source ID | `404` |
| unknown positive ID | `400` |
| overlapping positive/negative | `400` |
| 11 positive IDs | `400`, size validation |

The response envelope is consistent across strategies. Discovery results carry
`score: null`; no personalized score is invented.

## 10. Failure and provider handling

Covered by unit/integration tests:

- provider descriptor mismatch -> `503` before any embedding call;
- text embedding provider failure -> `503`;
- rejected/zero/wrong-dimension/non-finite text vector -> `503`;
- database access failure -> `503`;
- missing source embedding -> `200` empty with notice;
- no threshold-passing candidates -> `200` empty with notice.

`ApiExceptionHandler` maps `RecommendationUnavailableException` to a structured
`503`; no fabricated results are returned.

## 11. Evaluation

Deterministic 16-item synthetic catalog (5 categories, orthogonal unit vectors),
real service/scorer/MMR/repository, fake provider, Testcontainers pgvector. K=5.

Selected results:

| Scenario | Strategy | P@5 | R@5 | NDCG@5 | MRR | Diversity |
|---|---|---|---|---|---|---|
| Similar | discovery | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| Similar | content | 1.0000 | 1.0000 | 1.0000 | 1.0000 | 0.0000 |
| Text | discovery | 0.2000 | 0.3333 | 0.2346 | 0.3333 | 0.0000 |
| Text | content | 0.6000 | 1.0000 | 1.0000 | 1.0000 | 0.0000 |
| Category | discovery | 0.6000 | 0.2500 | 0.5148 | 0.5000 | 1.0000 |
| Category | content | 1.0000 | 0.4167 | 1.0000 | 1.0000 | 0.0000 |
| Category | content + MMR | 1.0000 | 0.4167 | 1.0000 | 1.0000 | 0.7000 |
| Unrelated text | content | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| Sparse similar | content | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| Sparse category | content | 0.2000 | 1.0000 | 1.0000 | 1.0000 | 0.0000 |

The full table, definitions, and limitations are in
[../recommendation-evaluation.md](../recommendation-evaluation.md). These are not
benchmark metrics.

## 12. Live latency

Seven sequential warm requests after one warm-up, packaged backend:

| Request | Median | Min | Max |
|---|---|---|---|
| Discovery | 39.4 ms | 36.1 ms | 51.6 ms |
| Similar | 46.2 ms | 40.5 ms | 51.0 ms |
| Category preferences | 40.0 ms | 36.0 ms | 71.7 ms |
| Text preference (one Ollama call) | 227.2 ms | 102.4 ms | 403.1 ms |

Single host, loopback, no concurrency, 13-item catalog. Not a capacity plan.

## 13. Backend automated tests

Command:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-22'
$env:MAVEN_USER_HOME='E:\RecoSphereAI\.cache\maven-user'
$env:TEMP='E:\RecoSphereAI\.cache\temp'
E:\RecoSphereAI\.tools\apache-maven-3.9.9\bin\mvn.cmd -B -ntp `
  -f E:\RecoSphereAI\backend\pom.xml test
```

Result: **156 tests, 0 failures, 0 errors, 0 skipped** (about 1 minute).

New Phase 6 coverage (55 tests):

| Test class | Tests | Focus |
|---|---|---|
| `RecommendationScorerTest` | 10 | calibration, gates, weighting, negative suppression, ties |
| `MmrRerankerTest` | 6 | first pick, demotion, ties, missing vectors, cosine, lambda |
| `DiscoveryOrderingTest` | 2 | round-robin, empty input |
| `RecommendationServiceTest` | 14 | strategies, cold start, fallback, validation, explanations, MMR |
| `RecommendationControllerTest` | 7 | HTTP contract, bounds, error envelope, 503 |
| `RecommendationIntegrationTest` | 10 | real SQL, exclusions, preferences, negative, discovery, HTTP, search regression |
| `RecommendationEvaluationIntegrationTest` | 6 | deterministic comparison and metrics |

Existing suites were retained (catalog, embeddings, provider, search, system).
The real Ollama tests and search evaluation ran rather than skipping.

## 14. Issues found and fixed during verification

- JDBC argument ordering for embedding filters in the positive/negative CTEs.
- Positive items were not excluded from preference candidates.
- Ranked preference results needed a deterministic recency/id tie-break after
  category-only scoring.
- Integration expectations were corrected to match the intended discovery
  ordering and the synthetic similarity geometry.

These were implementation/test issues, not scope changes. The final suite is
green.

## 15. Frontend automated tests

Result: **38 tests passed across 7 files**.

New coverage (15 tests):

- recommendation client query construction for similar/discovery;
- POST body and JSON content type;
- error message/status extraction and non-JSON fallback;
- client-side preference validation (bounds, overlap, text length);
- static rendering of idle, loading, error, empty, populated, fallback, and
  non-personalized recommendation states;
- grounded reasons, cosine signals, sources, score, and MMR labels.

Commands:

```powershell
cd E:\RecoSphereAI\frontend
E:\NOde\npm.cmd test     # 38 passed
E:\NOde\npm.cmd run lint # clean
E:\NOde\npm.cmd run build # tsc + vite, success
```

## 16. Frontend implementation

- `/recommendations` now renders `RecommendationsPage` instead of a placeholder.
- Modes: discovery, similar-to-item, explicit preferences.
- Category filter, result limit (1–50), MMR toggle.
- Category preference chips; positive/negative item pickers; optional text.
- Positive/negative overlap is blocked in the UI and re-validated on submit.
- Discovery, similar, and preference responses share one results component.
- Loading, idle, error, empty, fallback, and non-personalized states.
- Cards show rank, score (when present), title, category, year, tags, grounded
  reasons, cosine signals, source chips, and discovery/unranked labels.
- Catalog and search pages were preserved; navigation and footer were updated.

## 17. Security review

- Recommendation SQL uses bind parameters and bounded `IN` lists.
- Limits: 100 SQL candidates, 10 positive IDs, 10 negative IDs, 6 categories,
  500 text characters, 50 results.
- Similar/discovery paths make no Ollama calls; text costs one call per request.
- No vectors, hashes, SQL, or internal metadata are returned.
- Read-only transaction; no preferences are persisted.
- Endpoints are unauthenticated, loopback-bound, no rate limit, no TLS, no
  audit log. The POST surface is unlimited per client and must not be exposed.
- Request-body logging would expose preference text; do not send personal data.

See [../security.md](../security.md).

## 18. Storage, caches, and cleanup

- All new artifacts, logs, and test output stayed on E:.
- No models downloaded, no runtimes installed, no global Docker/WSL changes.
- No caches cleaned, no models deleted, no Docker prune/reset.
- C: free was ~3.57 GB before and after (warning remains).
- E: free was ~152.2 GB.
- Compose database retained 13 items, 11 active, 13 READY 768-d embeddings,
  schema version 5, size 8,334 kB.
- Testcontainers databases were disposable.

## 19. Live functional verification

- `GET /actuator/health` -> `UP`
- `GET /api/v1/system/info` -> phase `phase-6-recommendations`
- discovery -> 11 eligible, category-first order, null scores, notice
- similar Lantern Harbor -> 4 results, top cosine 0.751
- preferences with Lantern Harbor -> 4 results, personalized
- text `a quiet documentary about the ocean` -> 3 results, text sim 0.700/0.618/0.604
- unrelated text -> 0 results with threshold notice
- positive + negative -> 3 results, 1 suppressed, MMR applied by default
- category-only -> 2 documentaries, score 1.0
- empty POST -> discovery, 10 results, total 11
- validation cases -> `400`/`404` as listed
- search `lantern` hybrid -> Lantern Harbor #1, 11 candidates, not degraded

## 20. Documentation and gate

Created or updated:

- `docs/recommendations.md`
- `docs/recommendation-scoring.md`
- `docs/recommendation-evaluation.md`
- `docs/api.md`
- `docs/architecture.md`
- `docs/database.md`
- `docs/performance.md`
- `docs/known-issues.md`
- `docs/security.md`
- `README.md`
- this report

No production-readiness, scale, calibration, or benchmark claim is made. Phase 6
stops here. Phase 7 requires explicit approval.
