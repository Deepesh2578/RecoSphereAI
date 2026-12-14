# Recommendation evaluation

This page records the Phase 6 offline evaluation, the Phase 8 collaborative
comparison, and the Phase 9 multi-dataset evaluation, and what they do **not**
prove. All evaluation is deterministic and synthetic. It is a regression and
sanity-check suite, not a benchmark, not a user study, and not evidence of
production quality.

## Purpose

The suite answers five concrete questions:

1. Does content scoring beat deterministic discovery when a preference exists?
2. Does MMR improve intra-list diversity without damaging relevance metrics?
3. Do negative preferences suppress near-duplicates instead of promoting
   unrelated items?
4. Do cold-start, unrelated-text, and sparse-catalog paths fail honestly?
5. (Phase 8) Does the collaborative path recover a co-preference that content
   scoring cannot, and does the hybrid keep content behaviour when collaborative
   evidence is absent?
6. (Phase 9) How do the strategies behave across density, popularity skew, noise,
   dislikes, conflicting holdouts, and cold start, and how sensitive is hybrid
   ranking to bounded parameter changes?

## Test setup

`RecommendationEvaluationIntegrationTest` starts a real Testcontainers
`pgvector/pgvector:1.0.0-pg17` database, applies the real Flyway migrations, and
uses the real `RecommendationService`, scorer, MMR reranker, discovery ordering,
and JDBC candidate repository. Only the embedding provider is replaced by a
deterministic fake so no Ollama call is needed.

Synthetic catalog: **16 active items** in 5 categories.

| Group | Items | Category | Vectors |
|---|---|---|---|
| A | A1–A6 | movies | identical unit vector |
| B | B1–B3 | documentaries | identical unit vector |
| C | C1–C3 | books | identical unit vector |
| D | D1–D3 | games | identical unit vector |
| E | E1 | audio | identical unit vector |

Groups are mutually orthogonal. This deliberately makes ground truth crisp: if
the engine works, A-items should match A-items, and unrelated groups should not
match. It also means the numbers are **not** representative of real embedding
geometry.

## Judgments

Judgments are hand-specified and binary:

| Scenario | Request | Relevant set |
|---|---|---|
| Similar | positive item A1 | A2–A6 |
| Text preference | text mapped to group B | B1–B3 |
| Category preference | movies, documentaries, books | A1–A6, B1–B3, C1–C3 |
| Negative | positive A1, negative A2 | A2–A6 (all suppressed in practice) |
| Sparse similar | source E1 | none (E1 is orthogonal to everything) |
| Sparse category | category audio | E1 |
| Cold start | discovery | no relevance judgment |
| Unrelated text | “quantum welding for satellites” | none (should return nothing) |

A discovery baseline is reported for the scenarios where a ranking exists, so
the content strategies are compared against a non-personalized order.

## Metrics

At `K = 5`:

- **P@K** = relevant returned / `K`.
- **R@K** = relevant returned / all judged relevant.
- **NDCG@K** = DCG@K / ideal DCG@K with binary gains. `K` is used for recall, so
  R@K can exceed what a larger K would show.
- **MRR** = 1 / rank of the first relevant item.
- **Coverage** = unique returned items / 16 eligible catalog items.
- **Intra-list diversity** = mean pairwise `1 - cosine` over returned items, when
  vectors are available.

These definitions are appropriate for this synthetic set. They do not capture
graded relevance, novelty, serendipity, business value, or user satisfaction.

## Results

One deterministic run on the verification host:

| Scenario | Strategy | Returned | P@5 | R@5 | NDCG@5 | MRR | Coverage | Diversity |
|---|---|---|---|---|---|---|---|---|
| Similar | discovery baseline | 5 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.3125 | 0.0000 |
| Similar | content, no MMR | 5 | 1.0000 | 1.0000 | 1.0000 | 1.0000 | 0.3125 | 0.0000 |
| Similar | content, MMR | 5 | 1.0000 | 1.0000 | 1.0000 | 1.0000 | 0.3125 | 0.0000 |
| Text preference | discovery baseline | 5 | 0.2000 | 0.3333 | 0.2346 | 0.3333 | 0.3125 | 0.0000 |
| Text preference | content, no MMR | 3 | 0.6000 | 1.0000 | 1.0000 | 1.0000 | 0.1875 | 0.0000 |
| Category preference | discovery baseline | 5 | 0.6000 | 0.2500 | 0.5148 | 0.5000 | 0.3125 | 1.0000 |
| Category preference | content, no MMR | 5 | 1.0000 | 0.4167 | 1.0000 | 1.0000 | 0.3125 | 0.0000 |
| Category preference | content, MMR | 5 | 1.0000 | 0.4167 | 1.0000 | 1.0000 | 0.3125 | 0.7000 |
| Negative preference | content, no MMR | 0 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| Sparse similar | content, no MMR | 0 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| Sparse category | content, no MMR | 1 | 0.2000 | 1.0000 | 1.0000 | 1.0000 | 0.0625 | 0.0000 |
| Cold start | discovery baseline | 5 | n/a | n/a | n/a | n/a | 0.3125 | 0.0000 |
| Unrelated text | content, no MMR | 0 | n/a | n/a | n/a | n/a | 0.0000 | 0.0000 |

Observations that follow directly from the run:

- Content scoring beat discovery on every scenario that had a preference and a
  meaningful ground truth.
- MMR changed the category-preference ranking from five same-group items
  (diversity `0.0000`) to a mixed list (diversity `0.7000`) with identical P@5,
  R@5, NDCG@5, and MRR. In this synthetic geometry, diversity did not damage the
  measured relevance metrics. This is **not** a guarantee for real data.
- The negative scenario returned nothing: four same-group candidates were
  suppressed and the negative item itself was excluded. The suppression count is
  reported rather than hidden.
- The unrelated text query returned nothing instead of weak results.
- Sparse data was handled without fabricating neighbours: some paths returned
  zero items, and category matching still worked.

## Latency

The evaluation prints one-shot latency per scenario inside a cold test JVM. Those
numbers (tens to hundreds of milliseconds, including first-call class loading and
JIT) are **not** steady-state service latency. Live warm-API measurements are in
[performance.md](performance.md).

## Phase 8 synthetic multi-user holdout

Phase 8 adds `CollaborativeEvaluationIntegrationTest`. It uses a real
Testcontainers PostgreSQL database, the real collaborative SQL, normalizer,
hybrid ranker, and MMR, with a deterministic fake embedding provider. No live
user data is used, and the test rolls back.

### Population

Seven synthetic accounts and 13 active items in three themes:

- requester: LIKE on movie 1 and movie 2;
- three bridge users: LIKE on both movie seeds and documentaries 1–2;
- two documentary users: LIKE on documentaries 1–4;
- one cold requester: LIKE on books 1–2.

The held-out item is documentary 1. In the synthetic embedding geometry, movie
and documentary vectors are orthogonal, so content-only scoring cannot recover
it. It is reachable only through the explicit co-preference bridge. This
constructs the separation deliberately and is **not** evidence about real
embedding geometry.

### Results

One deterministic run (`K = 5`, 13 active items):

| Strategy | Returned | P@5 | R@5 | NDCG@5 | MRR | Coverage |
|---|---|---|---|---|---|---|
| Discovery baseline | 5 | 0.2000 | 1.0000 | 0.6309 | 0.5000 | 0.3846 |
| Content only | 3 | 0.0000 | 0.0000 | 0.0000 | 0.0000 | 0.2308 |
| Collaborative only | 2 | 0.2000 | 1.0000 | 1.0000 | 1.0000 | 0.1538 |
| Hybrid | 5 | 0.2000 | 1.0000 | 0.4307 | 0.2500 | 0.3846 |

Observed, and asserted by the test:

- content-only ranked none of the held-out item (recall `0.0000`);
- collaborative-only ranked it first (recall `1.0000`, MRR `1.0000`);
- hybrid returned it while keeping three content movie candidates, so recall
  stayed `1.0000`; MRR fell to `0.2500` because the content candidates ranked
  ahead of the held-out item;
- the hybrid response reported `strategy: "hybrid"`, `collaborative.applied:
  true`, `minSupport: 2`, `seedCount: 2`, and at least two supporting users;
- the response contained no peer username or identifier;
- a second scenario with a cold requester and no co-preference partners kept the
  content result and reported `no_supported_neighbors` with
  `collaborativeApplied: false` on every item.

One-shot in-test latencies were roughly 0.36 s discovery, 0.09 s content,
0.02 s collaborative, and 0.08 s hybrid. These include first-call class loading
and JIT in a cold test JVM and are not service latency.

### What this does and does not show

It shows that the implementation can combine two independent evidence sources,
that the support gate and requester exclusion work, that metadata is aggregate
only, and that the content path is preserved when collaboration is unavailable.
It does **not** show that hybrid ranking improves real recommendations. The
population, vectors, and relevance judgment are constructed.

## Limitations

1. **Synthetic vectors.** Orthogonal unit vectors make the task easier than real
   embeddings and exaggerate separation.
2. **Binary, incomplete judgments.** Relevance is defined by construction, not
   by annotators or users.
3. **Small and single-domain.** 16 items, five categories, `K = 5`, one run.
4. **One host.** No concurrency, contention, or cold-start model behaviour.
5. **No real-data baseline.** Only discovery, content, collaborative, and hybrid
   paths are compared, and only on synthetic data. There is no learned ranker or
   real-user baseline. Live data is empty (0 users, 0 feedback), so real-data
   evaluation is unavailable.
6. **No significance testing.** Differences are deterministic, not sampled.
7. **Coverage denominator is the eligible catalog size.** It is not catalog-wide
   exposure over time.
8. **MMR diversity is geometric.** Low cosine diversity is not the same as
   user-perceived variety.
9. **The evaluation proves the implementation matches its design.** It does not
   prove that the design is optimal.
10. **The Phase 8 holdout is a single constructed item.** One relevant item and
    hand-built co-preference structure cannot estimate ranking quality, cold-start
    behaviour, or the 0.65/0.35 weight trade-off on real data.

Do not quote these metrics as expected production performance. A real evaluation
would need representative catalog embeddings, graded judgments, multiple
queries, held-out data, and a pre-registered protocol.

## Reproduce

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-22'
$env:MAVEN_USER_HOME='E:\RecoSphereAI\.cache\maven-user'
$env:TEMP='E:\RecoSphereAI\.cache\temp'

E:\RecoSphereAI\.tools\apache-maven-3.9.9\bin\mvn.cmd -B -ntp `
  -f E:\RecoSphereAI\backend\pom.xml `
  -Dtest=RecommendationEvaluationIntegrationTest,CollaborativeEvaluationIntegrationTest,`
  SyntheticDatasetGeneratorTest,RecommendationQualityEvaluationTest,`
  RecommendationRobustnessTest,ExplanationContractTest,`
  RecommendationPerformanceProfileTest test
```

The `[recommendation-eval]`, `[phase8-eval]`, `[phase9-eval]`,
`[phase9-eval-segment]`, `[phase9-robustness]`, `[phase9-perf]`, and
`[phase9-safeguard]` lines in the Maven output contain the exact numbers. Docker
must be running; the integration tests are skipped without it. Phase 9 tests
write CSV artifacts under `E:\RecoSphereAI\.cache\phase9`.

## Phase 9 multi-dataset evaluation

Phase 9 adds five deterministic synthetic datasets and a shared test-only
framework under `backend/src/test/java/com/recosherai/evaluation`. The Phase 6
and Phase 8 hand-built populations remain; they now use the shared metric
helpers:

| Class | Role |
|---|---|
| `SyntheticDatasetGenerator` | deterministic users, items, clustered 768-dim vectors, feedback, holdout |
| `DatasetSpec` | dataset presets and parameter validation |
| `EvaluationHarness` | seeds a real Testcontainers schema and runs discovery, content, collaborative, and hybrid through real services |
| `EvaluationMetrics` | shared P@K, R@K, NDCG@K, MRR, diversity, Jaccard, Gini, top-share helpers |
| `StrategyResult` | per-dataset/strategy aggregate and CSV row |
| `EvaluationArtifacts` | writes CSV artifacts under `E:\RecoSphereAI\.cache\phase9` |

No production module, route, model, index, or dependency was added. The two
existing Phase 6/8 evaluation tests now use the shared metric definitions, which
were checked against their previous exact outputs.

### Datasets

All datasets use seed `9001`–`9005`, 768-dimensional unit-normalized vectors
clustered around category centroids, a Zipf-like popularity weight, and a
per-user holdout fraction. “Noise” mixes uniform item sampling into the
interaction process.

| Dataset | Users | Items | Categories | Pop. α | Affinity | Noise | Dislike | Holdout | Cold users | Cold items | Conflicting users | Train likes/user |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| small-dense | 24 | 40 | 4 | 0.8 | 5.0 | 0.03 | 0.05 | 0.20 | 0 | 0 | 0 | 12–22 |
| medium-sparse | 40 | 80 | 5 | 1.0 | 3.0 | 0.08 | 0.08 | 0.25 | 3 | 6 | 0 | 4–12 |
| popularity-skewed | 40 | 80 | 5 | 1.4 | 2.0 | 0.05 | 0.05 | 0.20 | 2 | 4 | 0 | 5–15 |
| noisy-conflicting | 40 | 70 | 5 | 1.0 | 2.5 | 0.25 | 0.20 | 0.25 | 3 | 4 | 8 | 5–14 |
| cold-heavy | 36 | 70 | 5 | 1.1 | 3.0 | 0.10 | 0.08 | 0.25 | 12 | 10 | 2 | 4–9 |

Cold users have no training feedback. Cold items have no training feedback;
a small number of held-out interactions are attached to warm users so cold-item
recall is measurable. Conflicting users have held-out items drawn from a
different category than their observed preference.

### Leakage control

For each user, held-out item ids are disjoint from that user's training likes and
dislikes. The harness inserts only training feedback. Request positive seeds,
content scoring, collaborative seed expansion, and candidate generation therefore
cannot see a held-out item. A test compares the complete persisted feedback set
with the training set and asserts every holdout row is absent. A second test
fingerprints each generated dataset twice and asserts exact equality.

### Metrics

`K = 5` throughout.

| Metric | Definition |
|---|---|
| P@K | relevant returned in top K / K |
| R@K | relevant returned in top K / all held-out items for the user |
| NDCG@K | binary-gain DCG@K / ideal DCG@K |
| MRR | reciprocal rank of the first relevant item |
| Catalog coverage | unique returned items / all dataset items |
| User coverage | users with at least one result / all users |
| Cold-user recall@K | mean R@K over cold users with holdout items |
| Cold-item recall@K | mean R@K over holdout items that are cold items |
| Intra-list diversity | mean pairwise `1 - cosine` over returned vectors |
| Popularity Gini | inequality of item recommendation frequency |
| Top-decile share | share of all slots taken by the 10% most-recommended items |
| Density segment | user train-positive count in `0-1`, `2-4`, `5-9`, `10+` |

Coverage, Gini, and top-share are descriptive. A high Gini can mean a
concentrated but accurate ranking, and a low Gini can mean broad but weak
results; neither is a quality score on its own.

### Aggregate results

One deterministic run; exact rows and more precision are in
`E:\RecoSphereAI\.cache\phase9\quality-metrics.csv`.

| Dataset | Strategy | P@5 | R@5 | NDCG@5 | MRR | Cat. cov. | User cov. | Cold user R@5 | Cold item R@5 | Diversity | Gini | Top-10% | Collab. rate |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| small-dense | discovery | 0.1250 | 0.2049 | 0.2042 | 0.3507 | 0.1250 | 1.0000 | 0.0000 | 0.0000 | 0.9083 | 0.8750 | 0.8000 | 0.0000 |
| small-dense | content | 0.2167 | 0.3576 | 0.3215 | 0.4576 | 0.7500 | 1.0000 | 0.0000 | 0.0000 | 0.8221 | 0.4879 | 0.2667 | 0.0000 |
| small-dense | collaborative | 0.2250 | 0.3507 | 0.3232 | 0.4889 | 0.7000 | 1.0000 | 0.0000 | 0.0000 | 0.7763 | 0.5600 | 0.3083 | 1.0000 |
| small-dense | hybrid | 0.1917 | 0.3056 | 0.2670 | 0.4056 | 0.8000 | 1.0000 | 0.0000 | 0.0000 | 0.9001 | 0.4596 | 0.2500 | 1.0000 |
| medium-sparse | discovery | 0.0286 | 0.0771 | 0.0636 | 0.0843 | 0.0625 | 1.0000 | 0.0000 | 0.0000 | 0.9972 | 0.9375 | 1.0000 | 0.0000 |
| medium-sparse | content | 0.0400 | 0.1238 | 0.0927 | 0.1048 | 0.5625 | 1.0000 | 0.0000 | 0.1250 | 0.8343 | 0.6998 | 0.4800 | 0.0000 |
| medium-sparse | collaborative | 0.0400 | 0.1390 | 0.0892 | 0.1081 | 0.4125 | 0.9250 | 0.0000 | 0.0000 | 0.8547 | 0.7828 | 0.5676 | 0.9250 |
| medium-sparse | hybrid | 0.0286 | 0.0667 | 0.0647 | 0.0857 | 0.4625 | 1.0000 | 0.0000 | 0.1875 | 0.8330 | 0.7770 | 0.6100 | 0.9250 |
| popularity-skewed | discovery | 0.0368 | 0.1118 | 0.1085 | 0.1382 | 0.0625 | 1.0000 | 0.2500 | 0.0000 | 0.9892 | 0.9375 | 1.0000 | 0.0000 |
| popularity-skewed | content | 0.0368 | 0.1009 | 0.0662 | 0.0732 | 0.4375 | 1.0000 | 0.2500 | 0.2857 | 0.8891 | 0.7846 | 0.6000 | 0.0000 |
| popularity-skewed | collaborative | 0.0947 | 0.2982 | 0.2222 | 0.2368 | 0.3000 | 0.9500 | 0.0000 | 0.0000 | 0.8918 | 0.8534 | 0.7421 | 0.9500 |
| popularity-skewed | hybrid | 0.0316 | 0.0877 | 0.0537 | 0.0623 | 0.4500 | 1.0000 | 0.2500 | 0.4286 | 0.8974 | 0.8000 | 0.6450 | 0.9500 |
| noisy-conflicting | discovery | 0.0650 | 0.1438 | 0.1088 | 0.1404 | 0.0714 | 1.0000 | 0.3333 | 0.0000 | 1.0093 | 0.9286 | 1.0000 | 0.0000 |
| noisy-conflicting | content | 0.0550 | 0.1125 | 0.0902 | 0.1283 | 0.5429 | 1.0000 | 0.3333 | 0.1429 | 0.8663 | 0.6996 | 0.4600 | 0.0000 |
| noisy-conflicting | collaborative | 0.0400 | 0.0896 | 0.0599 | 0.0746 | 0.5286 | 0.9250 | 0.0000 | 0.0000 | 0.8957 | 0.7122 | 0.4757 | 0.9250 |
| noisy-conflicting | hybrid | 0.0250 | 0.0458 | 0.0559 | 0.1050 | 0.4143 | 1.0000 | 0.3333 | 0.1429 | 0.8613 | 0.8077 | 0.6350 | 0.9250 |
| cold-heavy | discovery | 0.0171 | 0.0571 | 0.0437 | 0.0429 | 0.0714 | 1.0000 | 0.0833 | 0.0000 | 1.0238 | 0.9286 | 1.0000 | 0.0000 |
| cold-heavy | content | 0.0514 | 0.1095 | 0.0640 | 0.0662 | 0.5143 | 1.0000 | 0.0833 | 0.1154 | 0.8669 | 0.7622 | 0.5667 | 0.0000 |
| cold-heavy | collaborative | 0.0457 | 0.1452 | 0.1357 | 0.1738 | 0.2000 | 0.6667 | 0.0000 | 0.0000 | 0.8018 | 0.8738 | 0.8083 | 0.6667 |
| cold-heavy | hybrid | 0.0514 | 0.1095 | 0.0688 | 0.0786 | 0.4429 | 1.0000 | 0.0833 | 0.1154 | 0.8729 | 0.7795 | 0.5722 | 0.6667 |

Observations that follow directly from the run:

- Relevance is much lower than in the crisp Phase 6 orthogonal-vector set. This
  is expected: clustered vectors, popularity skew, noise, and dislikes make the
  task harder and more realistic in shape. The numbers are still synthetic.
- Content beat discovery on P@5, R@5, and NDCG@5 on four of five datasets. On
  noisy-conflicting, discovery had slightly higher P@5 and NDCG@5 while
  returning one dominant item set (Gini `0.9286`, top-decile share `1.0000`).
  Content did not win everywhere.
- Collaborative-only produced the highest NDCG@5 on all five datasets, but it
  returned fewer items (mean returned `3.33`–`4.75`), had lower user coverage
  when some users had no supported neighbours, and had no cold-item recall. It
  is not a strict improvement over content or hybrid.
- Hybrid preserved full user coverage and usually the best catalog coverage, but
  its NDCG@5 trailed collaborative-only on every dataset. The `0.65/0.35` blend
  dilutes collaborative evidence on these small synthetic populations. This is a
  reason to keep the default only as a documented baseline, not a reason to
  re-tune on synthetic data.
- Cold-user recall was zero for collaborative-only because cold users have no
  seeds by construction. Content and hybrid sometimes surfaced cold-user holdout
  items through category and vector evidence, but the sample is tiny.
- Popularity concentration is high for discovery (Gini `0.875`–`0.9375`,
  top-decile share `0.80`–`1.00`) and lower for content and hybrid. Collaborative
  concentration varied with the dataset. No popularity penalty was added.

### Density-segment results

Segment rows are written to
`E:\RecoSphereAI\.cache\phase9\density-segments.csv`. Each row is the mean over
users with that many training positives. Segments with no users are omitted.

### Bounded robustness and rank stability

`RecommendationRobustnessTest` runs the real hybrid service on the
popularity-skewed and medium-sparse datasets under nine configurations. It
reports NDCG@5, R@5, catalog coverage, Gini, top-decile share, and mean top-5
Jaccard overlap against the baseline. It does not select a “best” configuration.

| Dataset | Variant | NDCG@5 | R@5 | Cat. cov. | Gini | Top-10% | Jaccard vs baseline |
|---|---|---|---|---|---|---|---|
| popularity-skewed | baseline | 0.0537 | 0.0877 | 0.4500 | 0.8000 | 0.6450 | 1.0000 |
| popularity-skewed | content 0.50 | 0.0537 | 0.0877 | 0.4375 | 0.8020 | 0.6450 | 0.9917 |
| popularity-skewed | content 0.80 | 0.0537 | 0.0877 | 0.4500 | 0.7993 | 0.6450 | 0.9917 |
| popularity-skewed | support 3 | 0.0895 | 0.1360 | 0.5125 | 0.7754 | 0.6150 | 0.4699 |
| popularity-skewed | floor 0.00 | 0.0537 | 0.0877 | 0.4250 | 0.8026 | 0.6450 | 0.9667 |
| popularity-skewed | floor 0.10 | 0.0537 | 0.0877 | 0.4375 | 0.8020 | 0.6450 | 0.9917 |
| popularity-skewed | lambda 0.50 | 0.0757 | 0.1404 | 0.5375 | 0.7710 | 0.6500 | 0.6494 |
| popularity-skewed | lambda 0.90 | 0.0274 | 0.0351 | 0.4500 | 0.7615 | 0.5500 | 0.4962 |
| medium-sparse | baseline | 0.0647 | 0.0667 | 0.4625 | 0.7770 | 0.6100 | 1.0000 |
| medium-sparse | content 0.50 | 0.0647 | 0.0667 | 0.4625 | 0.7770 | 0.6100 | 1.0000 |
| medium-sparse | content 0.80 | 0.0647 | 0.0667 | 0.4625 | 0.7770 | 0.6100 | 1.0000 |
| medium-sparse | support 3 | 0.0790 | 0.0952 | 0.5875 | 0.7004 | 0.4950 | 0.6750 |
| medium-sparse | floor 0.00 | 0.0647 | 0.0667 | 0.4750 | 0.7704 | 0.6000 | 0.9750 |
| medium-sparse | floor 0.10 | 0.0647 | 0.0667 | 0.4625 | 0.7770 | 0.6100 | 0.9917 |
| medium-sparse | lambda 0.50 | 0.0641 | 0.0667 | 0.4875 | 0.7508 | 0.5450 | 0.5379 |
| medium-sparse | lambda 0.90 | 0.0824 | 0.0905 | 0.5625 | 0.7215 | 0.5600 | 0.6289 |

Interpretation:

- The default `0.65/0.35` split is not distinguishable from `0.50/0.50` or
  `0.80/0.20` on these datasets. Weight changes barely moved relevance and left
  top-5 membership almost identical.
- `min-support = 3` changed rankings the most consistently and increased NDCG@5
  on both datasets, at a cost in top-5 stability and, on medium-sparse, a large
  coverage increase. Stricter support is a plausible direction, but two small
  synthetic datasets are not enough to change the production default.
- MMR lambda is the most sensitive parameter. `0.50` helped the skewed dataset
  and slightly hurt medium-sparse; `0.90` hurt both. The default `0.70` was the
  more stable middle choice.
- Floor changes had negligible effect, confirming that other gates dominated
  these datasets.

Production defaults are therefore unchanged. The sweep is documented as a
sensitivity measurement, not an optimization result. The full-precision table is
in `E:\RecoSphereAI\.cache\phase9\robustness.csv`.

### Determinism and safeguards

- `RecommendationQualityEvaluationTest` runs every strategy twice per dataset and
  asserts identical per-user rankings and collaborative flags.
- The dataset generator test produces the same fingerprint for the same seed and
  a different fingerprint for a different seed.
- Duplicate positive ids, negative ids, and category preferences are collapsed
  before scoring; returned item lists contain no duplicates.
- Inactive items are excluded even when they have a READY embedding. A sentinel
  inactive item inserted next to an active seed never appears in any strategy.
- Negative suppression is checked per returned item: no item above the
  suppression threshold is returned.
- Isolated co-preference groups produce `no_supported_neighbors` and a
  content-only fallback instead of fabricated collaborative evidence.
- One seed produces `insufficient_seeds` and no collaborative claims.
- Cold users retain discovery results, null scores, and no collaborative claims.
- MMR is reported with diversity on and off; the test asserts bounded sizes,
  dataset membership, and no duplicates rather than assuming MMR improves
  relevance.

### Phase 9 limitations

1. All data is synthetic; real-data evaluation is unavailable because the live
   database has 0 users, 0 feedback, and 0 preferences.
2. Populations are small (24–40 users, 40–80 items); no confidence intervals or
   significance tests are computed.
3. Relevance is binary and derived from held-out interactions, not human
   judgments.
4. Robustness sweeps cover two datasets and a bounded grid; they are not an
   exhaustive hyperparameter search.
5. Collaborative-only superiority on NDCG@5 is measured on constructed
   co-preference data and does not establish real-world superiority.
6. The profile is cold-JVM, single-host, and not a capacity benchmark.
7. No production evaluation endpoint, dashboard, or metric store exists.

Do not quote these numbers as expected production performance.


