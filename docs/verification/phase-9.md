# Phase 9 verification report

Date: 2026-12-14 (local). Scope: reproducible multi-dataset recommendation
evaluation, bounded ranking robustness analysis, explanation-to-signal contract
tests, quality safeguards, bounded performance profiling, documentation, and this
report.

Phase 9 is evaluation and test work. It changes **no** production ranking
algorithm, weight, index, migration, endpoint, or response field. Phase 8's
hybrid behaviour remains the runtime behaviour.

## Result

Phase 9 is implemented and verified for the local-development scope. All
executed checks passed:

- Backend: **240 passed, 0 failed, 0 errors, 0 skipped, 0 blocked**.
- Frontend: **74 passed, 0 failed, 0 skipped**; ESLint clean, production build
  succeeded.
- Schema: no migration added; live database remains Flyway **V7**, 13 catalog
  items (11 active), 13 READY embeddings.
- Live hybrid HTTP checks: **18/18 passed**.
- Live regression HTTP checks: **17/17 passed**.
- Live database after verification: **0 users, 0 feedback, 0 preferences**.
- Evaluation: five deterministic synthetic datasets × four strategies, bounded
  robustness sweeps, explanation contracts, and a query-count/latency profile,
  all passing.
- Artifacts: `E:\RecoSphereAI\.cache\phase9\quality-metrics.csv`,
  `density-segments.csv`, `robustness.csv`, and `performance.csv`.

Real-data evaluation remains **unavailable**: the live database has no users,
feedback, or preferences. Every reported number comes from deterministic
synthetic data.

This is **not** a production-readiness claim.

## 1. Scope compliance

Implemented:

- a test-only evaluation framework under
  `backend/src/test/java/com/recosherai/evaluation`;
- five deterministic synthetic datasets (small-dense, medium-sparse,
  popularity-skewed, noisy-conflicting, cold-heavy);
- strict holdout separation with a persisted-feedback equality check;
- shared metrics: P@K, R@K, NDCG@K, MRR, catalog/user coverage, cold-user and
  cold-item recall, intra-list diversity, Gini, top-decile share, and
  density-segment metrics;
- bounded robustness sweeps over hybrid weights, collaborative support,
  similarity floor, and MMR lambda, plus top-K Jaccard rank stability;
- explanation-to-signal contract tests, including privacy and overclaim checks;
- quality safeguards for duplicates, inactive items, negative suppression,
  sparse feedback, cold start, and diversity reporting;
- a bounded performance profile with p50/p95 and prepared-statement counts;
- refactoring the Phase 6/8 evaluation tests onto the shared metric helpers;
- a frontend guard so collaborative claims cannot render when the stage was not
  applied;
- documentation and this report.

Not implemented (intentional): production evaluation endpoint or metric store,
popularity penalty, matrix factorization, implicit behavior tracking, LLM
ranking or explanations, new dependencies, database migrations, and Phase 10.

Production defaults are unchanged: hybrid `0.65/0.35`, collaborative
`min-support = 2`, similarity floor `0.05`, smoothing `1.0`, and MMR lambda
`0.70`.

## 2. Preserved baseline

| Item | Observed |
|---|---|
| Database | PostgreSQL 17.12 + pgvector 1.0.0, `127.0.0.1:5433` |
| Live schema | Flyway V1–V7 plus repeatable seed (unchanged) |
| Catalog | 13 items (11 active), 13 READY 768-dim embeddings |
| Live user data before/after | 0 users, 0 feedback, 0 preferences |
| Backend baseline | Phase 8 jar, phase `phase-8-hybrid` |
| Tests before Phase 9 | 224 backend, 72 frontend |
| New dependencies | None |
| New migrations | None |
| C: free | ~3.53 GB (warning active) |
| E: free | ~152 GB |

No model, runtime, Docker setting, cache, or unrelated workload was changed.

## 3. Evaluation framework

| Class | Role |
|---|---|
| `DatasetSpec` | five dataset presets with validated parameters |
| `SyntheticDatasetGenerator` | deterministic users, items, clustered 768-dim vectors, feedback, holdout, cold and conflicting users |
| `SyntheticDataset` / `SyntheticUser` / `SyntheticItem` / `SyntheticCategory` / `SyntheticFeedback` | immutable dataset model |
| `EvaluationHarness` | seeds a disposable Testcontainers schema, runs discovery, content, collaborative, and hybrid through the real services; supports bounded tuning overlays |
| `EvaluationMetrics` | shared P@K, R@K, NDCG@K, MRR, coverage, diversity, Jaccard, Gini, and top-share helpers |
| `StrategyResult` | per-dataset/strategy aggregate, density segments, log line, CSV row |
| `EvaluationArtifacts` | writes CSV artifacts under `E:\RecoSphereAI\.cache\phase9` |
| `DeterministicEmbeddingProvider` | content-derived deterministic vectors for legacy evaluation |
| `AbstractEvaluationIntegrationTest` | lazily starts one shared Testcontainers database |

The production packages do not depend on any of these classes.

### Datasets

All datasets use 768-dimensional unit-normalized vectors clustered around
category centroids, Zipf-like popularity, per-user holdout, and a fixed seed
(`9001`–`9005`).

| Dataset | Users | Items | Categories | Holdout | Cold users | Cold items | Conflicting users |
|---|---|---|---|---|---|---|---|
| small-dense | 24 | 40 | 4 | 0.20 | 0 | 0 | 0 |
| medium-sparse | 40 | 80 | 5 | 0.25 | 3 | 6 | 0 |
| popularity-skewed | 40 | 80 | 5 | 0.20 | 2 | 4 | 0 |
| noisy-conflicting | 40 | 70 | 5 | 0.25 | 3 | 4 | 8 |
| cold-heavy | 36 | 70 | 5 | 0.25 | 12 | 10 | 2 |

### Leakage control

- Held-out ids are disjoint from training likes and dislikes per user.
- The harness inserts only training feedback.
- Request seeds, content candidate scoring, collaborative seed expansion, and
  similarity computation see only training rows.
- A test compares the persisted feedback set with the training set and asserts
  every holdout row is absent.
- A generator test fingerprints each dataset twice and asserts exact equality;
  a different seed must produce a different fingerprint.

## 4. Quality results

`RecommendationQualityEvaluationTest` runs `K = 5` across all five datasets and
four strategies, runs every strategy twice, asserts identical rankings, and
writes `quality-metrics.csv` and `density-segments.csv`.

Headline values (full table in
[recommendation-evaluation.md](../recommendation-evaluation.md)):

| Dataset | Strategy | P@5 | R@5 | NDCG@5 | Catalog cov. | Gini | Top-10% |
|---|---|---|---|---|---|---|---|
| small-dense | content | 0.2167 | 0.3576 | 0.3215 | 0.7500 | 0.4879 | 0.2667 |
| small-dense | collaborative | 0.2250 | 0.3507 | 0.3232 | 0.7000 | 0.5600 | 0.3083 |
| small-dense | hybrid | 0.1917 | 0.3056 | 0.2670 | 0.8000 | 0.4596 | 0.2500 |
| medium-sparse | content | 0.0400 | 0.1238 | 0.0927 | 0.5625 | 0.6998 | 0.4800 |
| medium-sparse | collaborative | 0.0400 | 0.1390 | 0.0892 | 0.4125 | 0.7828 | 0.5676 |
| medium-sparse | hybrid | 0.0286 | 0.0667 | 0.0647 | 0.4625 | 0.7770 | 0.6100 |
| popularity-skewed | content | 0.0368 | 0.1009 | 0.0662 | 0.4375 | 0.7846 | 0.6000 |
| popularity-skewed | collaborative | 0.0947 | 0.2982 | 0.2222 | 0.3000 | 0.8534 | 0.7421 |
| popularity-skewed | hybrid | 0.0316 | 0.0877 | 0.0537 | 0.4500 | 0.8000 | 0.6450 |
| noisy-conflicting | content | 0.0550 | 0.1125 | 0.0902 | 0.5429 | 0.6996 | 0.4600 |
| noisy-conflicting | collaborative | 0.0400 | 0.0896 | 0.0599 | 0.5286 | 0.7122 | 0.4757 |
| noisy-conflicting | hybrid | 0.0250 | 0.0458 | 0.0559 | 0.4143 | 0.8077 | 0.6350 |
| cold-heavy | content | 0.0514 | 0.1095 | 0.0640 | 0.5143 | 0.7622 | 0.5667 |
| cold-heavy | collaborative | 0.0457 | 0.1452 | 0.1357 | 0.2000 | 0.8738 | 0.8083 |
| cold-heavy | hybrid | 0.0514 | 0.1095 | 0.0688 | 0.4429 | 0.7795 | 0.5722 |

Observations:

- Content beat discovery on P@5, R@5, and NDCG@5 on four of five datasets.
  Discovery was slightly better on noisy-conflicting while returning a highly
  concentrated set.
- Collaborative-only had the highest NDCG@5 on every dataset but returned fewer
  items, had lower user coverage when neighbours were missing, and no cold-item
  recall. It is not a strict improvement.
- Hybrid kept full user coverage and usually the best catalog coverage, but its
  NDCG@5 trailed collaborative-only. The blend dilutes collaborative evidence on
  these small synthetic populations. This does not justify retuning on synthetic
  data; defaults stay.
- Cold-user recall is zero for collaborative-only by construction (no seeds).
  Content and hybrid sometimes surfaced cold-item holdout rows; samples are tiny.
- Popularity concentration is highest for discovery (Gini `0.875`–`0.9375`,
  top-decile share `0.80`–`1.00`). No popularity penalty was added.

### Density segments

`density-segments.csv` reports P@K and R@K per dataset, strategy, and user
training-positive bucket (`0-1`, `2-4`, `5-9`, `10+`). Sparse buckets are
uniformly weak and are not hidden in the aggregate. No segment is used to justify
a production change.

## 5. Robustness and rank stability

`RecommendationRobustnessTest` sweeps the real hybrid service on
popularity-skewed and medium-sparse across nine configurations and writes
`robustness.csv`.

Summary (NDCG@5, with mean top-5 Jaccard vs baseline):

| Variant | Popularity-skewed | Medium-sparse |
|---|---|---|
| baseline | 0.0537 / 1.0000 | 0.0647 / 1.0000 |
| content 0.50 | 0.0537 / 0.9917 | 0.0647 / 1.0000 |
| content 0.80 | 0.0537 / 0.9917 | 0.0647 / 1.0000 |
| support 3 | 0.0895 / 0.4699 | 0.0790 / 0.6750 |
| floor 0.00 | 0.0537 / 0.9667 | 0.0647 / 0.9750 |
| floor 0.10 | 0.0537 / 0.9917 | 0.0647 / 0.9917 |
| lambda 0.50 | 0.0757 / 0.6494 | 0.0641 / 0.5379 |
| lambda 0.90 | 0.0274 / 0.4962 | 0.0824 / 0.6289 |

Findings:

- The `0.65/0.35` split is indistinguishable from adjacent splits on these
  datasets; relevance did not move and top-5 membership changed by at most one
  item. This does not falsify the default, but the sweep cannot confirm it
  either.
- Support `3` changed rankings the most consistently and raised NDCG on both
  datasets, at a stability and coverage cost. Two small synthetic datasets are
  not enough to change a production default.
- MMR lambda was the most sensitive knob and did not improve both datasets in the
  same direction.
- Floor changes had negligible ranking effect.

No default was changed. This is a sensitivity report, not a tuning exercise.

## 6. Explanation contracts

`ExplanationContractTest` validates every explanation path against the same
response item's numeric signals:

- any similarity or collaborative score printed in text matches the numeric
  signal;
- a claim is present only when the corresponding source and signal are present;
- collaborative claims appear whenever the collaborative source is applied,
  support matches the aggregate signal, and support is at least the configured
  minimum;
- discovery and cold-start fallbacks keep catalog explanations and null scores;
- reasons and notices contain no peer username or identifier;
- forbidden similar-user, consensus, popularity, causal, and certainty phrases
  are rejected (`people like you`, `most users`, `trending`, `because you`,
  and similar).

The test exercised positive-similarity, category, collaborative, hybrid,
discovery, and cold-fallback responses, and asserted that each path was actually
reached rather than vacuously passing. No text-preference explanation was
exercised because the deterministic evaluation provider has no text direction;
text-preference claims are still covered by the same sentence-level assertions
whenever they appear. No explanation defect was found, so no production
explanation code was changed.

The frontend has a matching guard: a collaborative score or peer-support label
renders only when `collaborativeApplied` is true, so an inconsistent payload
cannot produce a collaborative claim. Three rendering tests cover skipped-stage
copy, inconsistent payloads, and aggregate-only support text.

## 7. Performance profile

`RecommendationPerformanceProfileTest` profiles the medium-sparse dataset in a
disposable database: 14 warm users, 3 warm-up calls, 11 samples, prepared
statement counting via `CountingDataSource`. No latency threshold is asserted.

| Strategy | p50 | p95 | Mean statements | Max statements | Collaborative applied |
|---|---|---|---|---|---|
| Discovery | 24.1 ms | 37.3 ms | 1.00 | 1 | 0% |
| Content | 128.5 ms | 226.6 ms | 3.00 | 3 | 0% |
| Collaborative | 5.3 ms | 6.0 ms | 1.00 | 1 | 0% |
| Hybrid | 195.9 ms | 235.3 ms | 5.55 | 6 | 100% |

Query counts are bounded and do not grow with catalog size in this profile.
The collaborative `0%` applied column is a reporting artifact: the applied flag
is only exposed by the hybrid route, not by the raw collaborative lookup.
The measurements are cold-JVM, single-host, and non-concurrent; they are not
capacity numbers. Exact rows are in `performance.csv`.

## 8. Frontend

- `RecommendationResultsView` now gates collaborative score rendering on
  `signals.collaborativeApplied`, matching the existing peer-support label.
- `RecommendationResultsView.test.tsx` adds:
  - skipped collaborative stage copy for insufficient seeds;
  - a deliberately inconsistent payload with a collaborative score but
    `collaborativeApplied: false`, asserting no collaborative claim renders;
  - a collaborative-only result asserting aggregate support and no usernames or
    identifiers.
- Frontend suite: **74 tests passed** (up from 72). ESLint and production build
  pass.

## 9. Verification commands

Backend:

```powershell
mvn -f E:\RecoSphereAI\backend\pom.xml test
```

Frontend:

```powershell
cd E:\RecoSphereAI\frontend
npm.cmd test
npm.cmd run lint
npm.cmd run build
```

Live checks:

```powershell
powershell -ExecutionPolicy Bypass -File E:\RecoSphereAI\.cache\temp\phase8-live-check.ps1
powershell -ExecutionPolicy Bypass -File E:\RecoSphereAI\.cache\temp\phase8-regression-check.ps1
```

Docker must be running; Testcontainers integration tests are skipped without it,
and the backend test count would then be lower.

## 10. Limitations

1. All evaluation data is synthetic. Real-data evaluation is unavailable.
2. Populations are small (24–40 users, 40–80 items); no confidence intervals or
   significance tests are reported.
3. Relevance is binary and derived from held-out interactions, not human
   judgments.
4. Robustness sweeps cover two datasets and a bounded grid, not an exhaustive
   search.
5. Collaborative-only superiority is measured on constructed co-preference data.
6. Rank stability is top-K Jaccard, not graded rank movement or longitudinal
   stability.
7. The profile is cold-JVM, single-host, and non-concurrent. Latency varied
   across repeated runs (hybrid p50 roughly 148–196 ms); query counts did not.
   The table is an order of magnitude, not a benchmark.
8. `min-z-score = 0.0` remains aggressive and collaborative confidence can still
   favour popular items; both are reported, not changed.
9. No production evaluation module, dashboard, or metric store exists.
10. No popularity penalty or algorithm change was made.

Do not quote these numbers as expected production performance.

## 11. Artifacts

| File | Contents |
|---|---|
| `E:\RecoSphereAI\.cache\phase9\quality-metrics.csv` | 20 rows: 5 datasets × 4 strategies |
| `E:\RecoSphereAI\.cache\phase9\density-segments.csv` | P@K/R@K by density bucket |
| `E:\RecoSphereAI\.cache\phase9\robustness.csv` | 16 data rows: 8 variants × 2 datasets, baseline included |
| `E:\RecoSphereAI\.cache\phase9\performance.csv` | p50/p95 and query counts |

Artifacts are local evidence, not versioned fixtures. Re-running the evaluation
tests regenerates them deterministically.
