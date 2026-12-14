# Phase 8 verification report

Date: 2026-12-13 to 2026-12-14 (local). Scope: transparent item-item
collaborative filtering over explicit feedback, evidence-aware hybrid ranking,
evaluation, migration, and documentation.

A final validation pass on 2026-12-14 re-ran the Phase 8 backend test classes,
the full frontend suite/lint/build, both live HTTP scripts, and the live schema
queries. Results matched this report: 224 backend tests, 72 frontend tests,
18/18 live checks, 17/17 regression checks, Flyway V7, and 0 live users/feedback
after cleanup.

## Result

Phase 8 is implemented and verified for the local-development scope. All
executed checks passed:

- Backend: **224 passed, 0 failed, 0 errors, 0 skipped, 0 blocked**.
- Frontend: **72 passed, 0 failed, 0 skipped, 0 blocked**; ESLint clean,
  production build succeeded.
- Schema: Flyway applied **V7**; 13 catalog items and 13 READY embeddings
  preserved; live users/feedback returned to 0 after verification.
- Live hybrid HTTP checks: **18/18 passed**.
- Live regression HTTP checks: **17/17 passed**.
- Query-plan evidence captured; the V7 index is used by the collaborative seed
  lookup, and existing feedback queries keep their existing index path.
- Real-data evaluation: **unavailable** — the live database contains 0 users, 0
  feedback rows, and 0 preferences. All evaluation is deterministic synthetic
  data.

This is **not** a production-readiness claim. Deployment is single-node,
loopback-bound, HTTP-only, and session state is in memory.

## 1. Scope compliance

Implemented:

- explicit-feedback-only item-item collaborative baseline;
- activity damping, positive-seed weights, `>= 2` distinct-other-user support,
  and requester exclusion;
- configurable evidence-aware hybrid ranking (`0.65` content / `0.35`
  collaborative);
- forward-only V7 index migration with measured query plans;
- preservation of content-only behaviour when collaborative evidence is absent;
- aggregate-only collaborative metadata and grounded reasons;
- bounded query execution (feedback guard, candidate cap, statement timeout);
- typed frontend rendering and Phase 8 copy;
- synthetic multi-user holdout evaluation;
- documentation and this report.

Not implemented (intentional): matrix factorization, implicit behavior or
click/view tracking, model training, precomputed similarity tables, learned
rankers, LLM explanations, new embedding models, unrelated dependencies, and
Phase 9 work.

## 2. Preserved baseline

| Item | Observed |
|---|---|
| Database | PostgreSQL 17.12 + pgvector 1.0.0, `127.0.0.1:5433` |
| Live schema before | Flyway V1–V6 plus repeatable seed |
| Catalog | 13 items (11 active), 13 READY 768-dim embeddings |
| Live user data before | 0 users, 0 feedback, 0 preferences |
| Backend baseline | Phase 7 jar, phase `phase-7-identity` |
| Existing tests | 188 backend, 69 frontend |
| C: free | ~3.53 GB (warning active) |
| E: free | ~152 GB |
| New dependencies | None |

The Phase 7 backend process was stopped only to release the jar before
repackaging. No model, runtime, Docker setting, or unrelated workload was
changed.

## 3. Collaborative model

### Seeds

| Explicit signal | Weight |
|---|---|
| `LIKE` | `1.0` |
| saved-only | `0.50` |
| `LIKE` + `saved` | `1.0` (max, never summed) |
| `DISLIKE` | never positive |

At least two positive seeds are required to run the stage.

### Item-item score

```text
d(u)     = 1 / sqrt(1 + n_u)
x(u, i)  = d(u) * weight(u, i)
sim(i,j) = cosine(x(·,i), x(·,j))
cfRaw    = Σ_seeds seed_weight * sim(seed, candidate) / Σ_seeds seed_weight
cfNorm   = clamp01((cfRaw - 0.05) / (1 - 0.05))
cf       = cfNorm * support / (support + 1.0)
```

Support is the number of distinct **other** users with positive feedback on both
the seed and the candidate. The requester is excluded in SQL. `min-support` is
validated at configuration, repository, and scorer level and cannot be below 2.

### Hybrid score

```text
H = (w_c * c + w_f * f) / (w_c + w_f)   // available evidence only
```

Defaults: `w_c = 0.65`, `w_f = 0.35`. Content-only and collaborative-only
candidates keep their own score; only candidates with both are blended. The
negative penalty is applied once to collaborative-only candidates, then MMR runs
once over the merged list.

### Metadata and fallback

Authenticated responses include a `collaborative` object with `applied`,
`seedCount`, `candidateCount`, `minSupport`, `maxSupport`, and `reason`. Public
routes always report `not_evaluated`. Stable skip reasons: `no_positive_seeds`,
`insufficient_seeds`, `feedback_volume_limit`, `no_supported_neighbors`,
`all_suppressed`, `query_timeout`, `query_failed`, `not_evaluated`, `no_request`.

## 4. Database (`V7`)

`V7__add_collaborative_feedback_index.sql` is additive:

```sql
CREATE INDEX idx_user_item_feedback_item_user
    ON user_item_feedback (catalog_item_id, user_id);
```

No rows, columns, constraints, or existing indexes were modified. The index
supports resolving seed users item-first so the co-occurrence self-join is
bounded to the seed neighbourhood. Flyway history on the live database shows V7
applied successfully.

## 5. Backend components

New:

- `recommendation.config.CollaborativeProperties`
- `recommendation.config.HybridProperties`
- `recommendation.domain.ItemItemCollaborativeScorer`
- `recommendation.domain.HybridRanker`
- `recommendation.domain.CollaborativeCandidate`
- `recommendation.domain.HybridCandidate`
- `recommendation.domain.RankedCandidate`
- `recommendation.persistence.CollaborativeCandidateRepository`
- `recommendation.persistence.JdbcCollaborativeCandidateRepository`
- `recommendation.persistence.CollaborativeCandidateRow`
- `recommendation.api.CollaborativeMetadata`
- `recommendation.service.HybridRecommendationService`

Extended: `RecommendationSignals`, `RecommendationResponse`,
`CandidateSource` (`COLLABORATIVE`), `MmrReranker` (generic ranked candidate and
public cosine), `FeedbackRepository` (`findPositiveSeeds`,
`countPositiveFeedback`), `RecommendationService`, and
`PersonalizedRecommendationService`.

The collaborative SQL resolves seed users through the V7 index, computes global
item norms once, restricts the self-join to the seed neighbourhood, applies
requester exclusion and the support gate in SQL, then aggregates scores only.
Scores are computed on demand; nothing is persisted.

## 6. Frontend

- `recommendations.ts` types now include `contentScore`,
  `collaborativeScore`, `collaborativeSupport`, `collaborativeApplied`, the
  `collaborative` metadata object, and the `hybrid`/`collaborative` strategies.
- `RecommendationResultsView` labels hybrid and collaborative strategies,
  displays normalized scores and aggregate support, explains skipped stages, and
  states that collaboration uses aggregate feedback from at least the configured
  number of other users.
- `PersonalizedPage` uses Phase 8 copy and shows the collaborative support
  threshold when applied.
- New tests cover hybrid evidence, collaborative-only results, and a skipped
  stage reason. No user identifiers are rendered.

## 7. Synthetic evaluation

`CollaborativeEvaluationIntegrationTest` uses a real Testcontainers
PostgreSQL/pgvector database, the real collaborative SQL, normalizer, hybrid
ranker, and MMR, with a deterministic fake provider. Seven synthetic accounts
and 13 items in three orthogonal themes; one held-out documentary is reachable
only through three bridge users' explicit co-preferences.

One deterministic run (`K = 5`):

| Strategy | Returned | P@5 | R@5 | NDCG@5 | MRR | Coverage |
|---|---|---|---|---|---|---|
| Discovery baseline | 5 | 0.2000 | 1.0000 | 0.6309 | 0.5000 | 0.3846 |
| Content only | 3 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.2308 |
| Collaborative only | 2 | 0.2000 | 1.0000 | 1.0000 | 1.0000 | 0.1538 |
| Hybrid | 5 | 0.2000 | 1.0000 | 0.4307 | 0.2500 | 0.3846 |

Asserted: content-only misses the held-out item; collaborative-only ranks it
first; hybrid returns it and preserves content candidates; the response reports
`strategy: "hybrid"`, `applied: true`, `seedCount: 2`, `maxSupport >= 2`, and no
peer identifiers. A cold requester with no co-preference partners keeps the
content result and reports `no_supported_neighbors`.

This is a constructed sanity check, not evidence of real recommendation
quality. Real-data evaluation was not possible: the live database has no users
and no feedback.

## 8. Query-plan evidence

Captured with `E:\RecoSphereAI\.cache\temp\phase8-plancheck.sql` against a
scratch schema (17,989 synthetic feedback rows, 4,706 active items), rolled
back. Output: `E:\RecoSphereAI\.cache\temp\phase8-plancheck.out`.

| Check | Observed |
|---|---|
| Differential old vs new collaborative result set | **0 differing rows**, 100 vs 100 |
| Seed-user lookup | `Bitmap Index Scan on idx_user_item_feedback_item_user`, 1,000 rows per seed |
| Collaborative query | ~76.6 ms, bounded to seed neighbourhood |
| Existing user feedback list | `Index Scan using idx_user_item_feedback_user_updated`, 0.097 ms |
| Existing negative item ids | `Index Scan using idx_user_item_feedback_user_updated`, 0.062 ms |
| Positive feedback count guard | `Seq Scan`, 2.752 ms (expected: counts the whole table) |
| Live feedback rows after rollback | 0 |

The pre-existing shape and the new shape produce identical candidate ids,
supports, and scores. The new shape is comparable, not faster, on the synthetic
distribution because every user liked the two seeds; its purpose is to use the
V7 access path and keep the self-join bounded as popularity becomes skewed.

## 9. Backend test evidence

Command:

```powershell
mvn -B -ntp -f E:\RecoSphereAI\backend\pom.xml test
```

Result: **224 passed, 0 failed, 0 errors, 0 skipped**. New Phase 8 tests:

| Class | Tests |
|---|---|
| `ItemItemCollaborativeScorerTest` | 8 |
| `HybridRankerTest` | 8 |
| `HybridRecommendationServiceTest` | 10 |
| `JdbcCollaborativeCandidateRepositoryIntegrationTest` | 7 |
| `CollaborativeEvaluationIntegrationTest` | 2 |
| `IdentitySecurityIntegrationTest` (new hybrid case) | 1 of 14 |
| `SystemControllerTest` (phase string) | 1 of 1 |

The integration suites use real Testcontainers PostgreSQL/pgvector and the full
security filter chain. The Mockito agent warning on stderr is pre-existing; the
Maven build reports `BUILD SUCCESS`.

## 10. Frontend test evidence

Commands:

```powershell
npm.cmd test
npm.cmd run lint
npm.cmd run build
```

Result: **72 tests passed** across 11 files, ESLint clean, `tsc -b && vite
build` succeeded. New coverage: hybrid metadata rendering, collaborative-only
labels and support counts, skip-reason text, and typed contract updates in the
personalized/profile fixtures.

## 11. Live HTTP verification

Packaged the backend, stopped the Phase 7 process, started the Phase 8 jar, and
applied V7. Scripts:

- `E:\RecoSphereAI\.cache\temp\phase8-live-check.ps1` — **18/18 passed**.
- `E:\RecoSphereAI\.cache\temp\phase8-regression-check.ps1` — **17/17 passed**.

Hybrid checks created four temporary accounts (requester, two peers, cold
requester), gave the peers explicit LIKEs, and verified:

- `strategy: "hybrid"`, `personalized: true`, `fallback: false`;
- `collaborative.applied: true`, `reason: null`, `minSupport: 2`,
  `seedCount: 2`, `candidateCount > 0`;
- the co-preference item is returned with `collaborativeSupport: 2`,
  `collaborativeApplied: true`, and a bounded score;
- the requester's seed items are excluded;
- no peer username appears anywhere in the response;
- the cold requester keeps content results with
  `collaborative.applied: false`, `reason: "no_supported_neighbors"`, and no
  per-item collaborative flags.

Regression checks verified:

- system phase `phase-8-hybrid`;
- catalog still returns 13 items / 11 active, and categories are intact;
- lexical search returns results;
- discovery and similar endpoints still return items and report
  `collaborative.reason: "not_evaluated"`;
- a preference POST still ranks content-only results with `not_evaluated`;
- anonymous `/users/me` reads return `401` and an anonymous feedback write is
  rejected (`401`/`403`).

Rate limiting (`429`, 5 registrations per 60 s) was observed during script
iteration and is expected Phase 7 behaviour; the final run passed after the
window elapsed.

## 12. Schema and live state

After verification:

- Flyway history shows V7 applied successfully.
- `user_item_feedback` has `idx_user_item_feedback_item_user`.
- 13 catalog items (11 active) and 13 READY embeddings remain.
- `users`, `user_item_feedback`, and `user_preferences` are back to 0.
- `GET /api/v1/system/info` reports `phase-8-hybrid`.
- The packaged jar runs at `127.0.0.1:8081`.

## 13. Regression checks

- Full backend suite: 224 passed.
- Full frontend suite, lint, and production build: passed.
- Public catalog, search, discovery, similar, and preference flows: passed live.
- Existing user-scoped feedback query plans unchanged (`user_updated` index).
- Collaborative SQL is result-identical to the pre-index shape on 17,989
  synthetic rows.
- No new runtime dependency; no Phase 1–7 schema object modified.

## 14. Known limitations

- The collaborative query is on-demand; there is no precomputed similarity
  table or learned model.
- Cold start needs two seeds and two other users; sparse data falls back to
  content scoring.
- `0.65/0.35`, `0.05`, and `1.0` are deliberate baselines, not tuned constants.
- The feedback guard is a hard cutoff at 50,000 positive rows.
- Collaborative evidence depends entirely on explicit LIKE/SAVE actions.
- The evaluation is synthetic with seven users and 13 items; live data is empty.
- No production hardening: HTTP, in-memory sessions, single node.

See [known-issues.md](../known-issues.md), [privacy.md](../privacy.md), and
[recommendation-evaluation.md](../recommendation-evaluation.md).

## 15. Phase gate

Phase 8 is complete for the approved scope. Phase 9 has not been started. Work
stops here pending explicit approval.
