# Recommendation engine

Phase 6 adds a local, explainable, content-based recommendation engine. It uses
the embeddings produced in Phase 4 and the catalog produced in Phase 3. Phase 8
adds a transparent item-item collaborative baseline over **explicit** feedback
and an evidence-aware hybrid stage on the authenticated personalization
endpoint. Phase 9 adds test-only evaluation, explanation contracts, robustness
sweeps, and safeguards; it changes no runtime ranking behaviour. There is still
no behaviour tracking and no LLM explanation.

## Scope

Implemented:

- item-to-item similar recommendations;
- explicit, request-scoped preference recommendations (positive items, negative
  items, categories, optional text);
- deterministic, non-personalized catalog discovery;
- bounded SQL candidate generation over stored embeddings;
- modular, calibrated scoring with negative suppression;
- optional Maximum Marginal Relevance (MMR) diversification;
- cold-start and fallback paths;
- deterministic, grounded reasons;
- a transparent item-item collaborative baseline over explicit LIKE/SAVE
  feedback (Phase 8);
- evidence-aware hybrid ranking with configurable content/collaborative weights
  (Phase 8);
- an offline evaluation suite;
- three public HTTP endpoints, one authenticated endpoint, and a small frontend.

Not implemented (by design):

- matrix factorization, embedding-based recommenders, or deep-learning
  recommenders;
- implicit click/view/dwell tracking;
- LLM-generated explanations;
- precomputed similarity tables, model training, or periodic batch jobs;
- scraping, agents, automated training, or new models;
- new embedding models or unrelated dependencies.

## Strategies

| Strategy | When | Embedding calls | Personalized |
|---|---|---|---|
| `similar` | `GET /similar/{itemId}` | none (source + candidates read from storage) | no (item-relative) |
| `preferences` | `POST /recommendations` with usable signals | one for `textPreference` only | yes (this request) |
| `discovery` | empty POST, discovery endpoint, or no usable signals | none | no |
| `hybrid` | authenticated endpoint; content **and** supported collaborative evidence | one only if stored text preference exists | yes (stored explicit signals) |
| `collaborative` | authenticated endpoint; supported collaborative evidence and no content candidates | none | yes (stored explicit signals) |

For the three public endpoints, “personalized” means “derived from the
preferences in this request”. Nothing is stored and no user identity is involved.
The authenticated `/api/v1/users/me/recommendations` endpoint is different: it
derives a bounded request from the owner's stored explicit signals. The public
endpoints never read feedback and report `collaborative.reason:
"not_evaluated"`.

## Architecture

```text
recommendation/
  api/          controller + request/response records
  config/       RecommendationProperties, CollaborativeProperties,
                HybridProperties (validated configuration)
  domain/       CandidateSource, CandidateRow, RecommendationCandidate,
                RecommendationScorer, MmrReranker, DiscoveryOrdering,
                ItemItemCollaborativeScorer, HybridRanker, CollaborativeCandidate,
                HybridCandidate, RankedCandidate
  persistence/  CandidateQuery, repository interfaces, JDBC implementations
  service/      RecommendationService, HybridRecommendationService,
                RecommendationUnavailableException
```

Pipeline:

1. Validate and normalize the request.
2. Load the source/positive/negative catalog items (`404`/`400` when unknown).
3. Generate a bounded candidate set in PostgreSQL using exact pgvector cosine
   against stored `nomic-embed-text:v1.5` vectors.
4. Score candidates with calibrated, weighted components.
5. Apply absolute and relative relevance gates.
6. Apply the negative-similarity penalty and hard suppression.
7. Optionally reorder with MMR using real candidate embeddings.
8. Load summary rows for the returned page and build deterministic reasons.
9. Return one response envelope.

The service is `@Transactional(readOnly = true)`. It never writes, never
persists preferences, and never generates embeddings at startup.

## Candidate generation

`JdbcRecommendationCandidateRepository` executes parameterised SQL:

- Only active catalog rows are eligible.
- Only embeddings with the configured model, model version, `READY` status,
  configured dimension, and matching `vector_dims(embedding)` are eligible.
- Positive and negative preference vectors are read in the same statement.
- Each candidate receives:
  - the best cosine similarity to any positive item;
  - the best cosine similarity to any negative item;
  - the cosine similarity to the text preference vector, when supplied.
- Excluded IDs (the source item, positive items, negative items) are removed in
  SQL.
- A category filter and category-restricted candidate generation are supported.
- The result is limited to `candidate-limit` (default **100**) in SQL.
- Ordering is deterministic: best positive/text similarity, release year, title,
  id.

Discovery uses a separate bounded query that requires only a `READY` compatible
embedding, ordered by category slug, release year descending (nulls last),
title, and id. It does not require a query vector.

No full catalog is loaded into application memory for scoring, and there is no
ANN index. Exact scans are appropriate at this catalog size; see
[performance.md](performance.md).

## Similar items

`GET /api/v1/recommendations/similar/{itemId}`

- The source item must exist (`404` otherwise).
- If the source has no compatible `READY` embedding, the response is `200` with
  empty content and an explicit notice. It does not fabricate neighbours.
- The source item, inactive items, incompatible/missing embeddings, and
  duplicates are excluded.
- An optional `category` filter is applied.
- Results are item-relative, not user-personalized (`personalized: false`).

## Explicit preferences

`POST /api/v1/recommendations`

```json
{
  "positiveItemIds": ["20000000-0000-4000-8000-000000000009"],
  "negativeItemIds": ["20000000-0000-4000-8000-000000000002"],
  "categoryPreferences": ["games"],
  "textPreference": "a quiet coastal mystery",
  "category": "games",
  "limit": 10,
  "diversity": true
}
```

Rules:

- `positiveItemIds` and `negativeItemIds`: max 10 each; an ID cannot appear in
  both; unknown IDs return `400`.
- `categoryPreferences`: max 6 known category slugs; unknown slugs return `400`.
- `textPreference`: trimmed, whitespace-normalized, max 500 characters. It is
  embedded **once per request**.
- `category`: optional result category filter; unknown slugs return `400`.
- `limit`: `1..50`, default 10.
- `diversity`: optional; defaults to the configured
  `recommendation.default-diversity` (currently `true`).
- Everything is request-scoped. Nothing is persisted or associated with a user.

## Collaborative and hybrid ranking (Phase 8)

This stage runs **only** on `GET /api/v1/users/me/recommendations`. It reads the
owner's explicit feedback and aggregate co-preference counts. It never reads
another user's identity, never accepts a user id from a client, and never writes
feedback.

### Positive seeds

| Stored signal | Seed weight |
|---|---|
| `LIKE` (with or without `saved`) | `1.0` |
| saved-only | `0.50` (`collaborative.save-weight`) |
| `DISLIKE` | not a positive seed |

LIKE and SAVE are never summed. At least two positive seeds are required
(`min-seeds = 2`); otherwise the collaborative stage is skipped with
`insufficient_seeds` or `no_positive_seeds`.

### Item-item score

Every positive feedback row is damped per user:

```text
d(u) = 1 / sqrt(1 + n_u)          // n_u = user's positive feedback rows
x(u, i) = d(u) * weight(u, i)
sim(i, j) = cosine(x(·, i), x(·, j))
```

Activity damping prevents a single very active account from dominating the
neighbourhood. Similarity is computed on demand in SQL; there is no precomputed
similarity table.

Support for a candidate is the number of **distinct other users** who have
positive feedback on both the seed and the candidate. The requesting user is
excluded in SQL, so their own feedback cannot create evidence for themselves.
`min-support` must be at least **2**; a single other user is never enough.

```text
cfRaw     = Σ_seeds seed_weight * sim(seed, candidate) / Σ_seeds seed_weight
cfNorm    = clamp01((cfRaw - similarityFloor) / (1 - similarityFloor))
confidence = support / (support + supportSmoothing)
cf        = cfNorm * confidence
```

Defaults: `similarityFloor = 0.05`, `supportSmoothing = 1.0`. The similarity
floor removes the small baseline cosine that unrelated items share.

### Hybrid score

Only evidence that exists for a candidate contributes to the denominator:

```text
H = (w_c * c + w_f * f) / (w_c + w_f)     // over available evidence only
```

- `w_c = 0.65` (`hybrid.content-weight`), `w_f = 0.35`
  (`hybrid.collaborative-weight`).
- A content-only candidate keeps its Phase 6 score.
- A collaborative-only candidate keeps its collaborative score, with the Phase 6
  negative penalty applied once.
- A candidate with both signals is blended. Because the denominator omits missing
  evidence, a collaborative-only candidate is not unfairly halved.
- The existing Phase 6 relevance gates and negative suppression still prune
  content candidates before the merge. Collaborative candidates are checked
  against negative preferences with the same thresholds.
- MMR runs after the hybrid merge, over the merged candidate set, when
  diversity is requested.

### Response metadata

The envelope gains a `collaborative` object:

```json
{
  "collaborative": {
    "applied": true,
    "seedCount": 2,
    "candidateCount": 7,
    "minSupport": 2,
    "maxSupport": 3,
    "reason": null
  }
}
```

| Field | Meaning |
|---|---|
| `applied` | At least one returned candidate used collaborative evidence |
| `seedCount` | Positive seeds considered (bounded by 10) |
| `candidateCount` | Supported candidates before suppression |
| `minSupport` | Configured gate |
| `maxSupport` | Highest aggregate support among usable candidates |
| `reason` | Stable code when the stage did not apply; `null` when it did |

Reason codes: `no_positive_seeds`, `insufficient_seeds`,
`feedback_volume_limit`, `no_supported_neighbors`, `all_suppressed`,
`query_timeout`, `query_failed`, `not_evaluated`, `no_request`. Public
endpoints always report `not_evaluated`. A personalized request with no stored
signals keeps `no_positive_seeds` and the existing discovery fallback.

Per-item `signals` add `contentScore`, `collaborativeScore`,
`collaborativeSupport`, and `collaborativeApplied`. Reasons never include user
identifiers:

- `Users with overlapping explicit feedback also preferred this item (2 other
  users, collaborative score 0.408).`
- `Combined content and collaborative evidence.`

### Bounds and privacy

- `max-feedback-rows = 50000`: when the positive feedback population exceeds the
  guard, collaborative scoring is skipped with `feedback_volume_limit`.
- `candidate-limit = 100`: SQL result cap.
- `query-timeout-seconds = 2`: statement timeout; a timeout falls back to
  content scoring with `query_timeout` rather than failing the request.
- The V7 index `user_item_feedback (catalog_item_id, user_id)` resolves seed
  users item-first and bounds the co-occurrence self-join to that neighbourhood.
- Only aggregate counts and scores leave the database. Individual feedback rows
  and peer identities are never serialized. See [privacy.md](privacy.md) and
  [recommendation-scoring.md](recommendation-scoring.md).

## Cold start and fallback

| Situation | Behaviour |
|---|---|
| No preference signals (an optional result `category` filter alone also qualifies) | `discovery`, `personalized: false`, non-personalized notice |
| Only negative preferences | `discovery` with those items excluded, `fallback: true` |
| Positive items exist but none has a compatible embedding | `discovery`, `fallback: true`, explanatory notice |
| Category preferences only | `preferences` strategy using category matches; no Ollama call |
| Text preference only | one embedding call, then content scoring |
| No candidate passes the threshold | `200` with empty content and a threshold notice |
| Source item has no embedding | `200` with empty content and a no-embedding notice |
| Provider identity mismatch or embedding failure | structured `503`; no fabricated results |

Discovery is deterministic and not presented as personalized. The frontend
labels fallback and non-personalized results explicitly.

## Explanations

Reasons are generated only from actual signals and scores:

- `Similar to “<title>” (cosine 0.751).`
- `Similar to selected item “<title>” (cosine 0.733).`
- `Relevant to the declared text preference (cosine 0.700).`
- `Matches preferred category “Games”.`
- `Down-ranked for similarity to a negative preference.`
- `Catalog discovery: first item in category “Games” by release year (2023).`
- `Users with overlapping explicit feedback also preferred this item (3 other users, collaborative score 0.412).`
- `Combined content and collaborative evidence.`

Explanations are generated from the same candidate that produced the score, so a
reason and its signal cannot drift apart silently. Phase 9 adds a contract test
(`ExplanationContractTest`) that asserts, for every returned item:

- any similarity or collaborative score printed in text matches the numeric
  signal;
- a claim is present only when the corresponding source and signal are present;
- collaborative claims are present whenever the collaborative source is applied,
  and support counts match the aggregate signal and are at least the configured
  minimum;
- discovery fallbacks keep catalog explanations and a null score;
- no peer username or identifier, no unsupported similar-user/consensus claim,
  and no causal or certainty language appears in any reason or notice.

No LLM is used. Embeddings, vectors, content hashes, SQL, and internal metadata
are never returned.

## Configuration

All values are environment-overridable in `application.yml`:

| Property | Default | Meaning |
|---|---|---|
| `candidate-limit` | 100 | SQL candidate cap |
| `default-limit` | 10 | Default results |
| `max-limit` | 50 | Maximum results |
| `max-positive-items` | 10 | Positive ID cap |
| `max-negative-items` | 10 | Negative ID cap |
| `max-text-length` | 500 | Text preference cap |
| `positive-weight` | 0.55 | Positive-item weight |
| `text-weight` | 0.35 | Text preference weight |
| `category-weight` | 0.25 | Category match weight |
| `multi-source-bonus` | 0.05 | Positive + text bonus |
| `negative-penalty-weight` | 0.40 | Maximum penalty multiplier |
| `negative-similarity-threshold` | 0.78 | Penalty start |
| `negative-suppression-threshold` | 0.82 | Hard suppression |
| `min-similarity` | 0.60 | Absolute relevance floor |
| `min-z-score` | 0.0 | Relative gate |
| `min-candidates-for-z-score` | 3 | Gate population |
| `mmr-lambda` | 0.70 | Relevance/diversity balance |
| `default-diversity` | true | MMR default |
| `collaborative.min-support` | 2 | Minimum distinct other users (hard floor) |
| `collaborative.min-seeds` | 2 | Minimum positive seeds to run CF |
| `collaborative.save-weight` | 0.50 | Saved-only seed weight |
| `collaborative.similarity-floor` | 0.05 | Raw cosine floor for normalization |
| `collaborative.support-smoothing` | 1.0 | Support confidence smoothing |
| `collaborative.max-feedback-rows` | 50000 | Positive feedback guard |
| `collaborative.query-timeout-seconds` | 2 | Statement timeout |
| `collaborative.candidate-limit` | 100 | Collaborative SQL cap |
| `hybrid.content-weight` | 0.65 | Content weight in the hybrid average |
| `hybrid.collaborative-weight` | 0.35 | Collaborative weight in the hybrid average |

See [recommendation-scoring.md](recommendation-scoring.md) for the formulas and
calibration rationale, and [recommendation-evaluation.md](recommendation-evaluation.md)
for measured behaviour and limitations.

## Commands

```powershell
# Backend
$env:JAVA_HOME='C:\Program Files\Java\jdk-22'
$env:MAVEN_USER_HOME='E:\RecoSphereAI\.cache\maven-user'
$env:TEMP='E:\RecoSphereAI\.cache\temp'
E:\RecoSphereAI\.tools\apache-maven-3.9.9\bin\mvn.cmd -B -ntp `
  -f E:\RecoSphereAI\backend\pom.xml test

# Live checks
curl.exe "http://127.0.0.1:8081/api/v1/recommendations/discover?limit=5"
curl.exe "http://127.0.0.1:8081/api/v1/recommendations/similar/20000000-0000-4000-8000-000000000009?limit=5"
curl.exe -X POST "http://127.0.0.1:8081/api/v1/recommendations" `
  -H "Content-Type: application/json" `
  -d '{\"textPreference\":\"a quiet documentary about the ocean\",\"limit\":5}'

# Frontend
cd E:\RecoSphereAI\frontend
E:\NOde\npm.cmd test
E:\NOde\npm.cmd run lint
E:\NOde\npm.cmd run build
```
