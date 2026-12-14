# Recommendation scoring and diversity

This page documents the Phase 6 scoring formula, thresholds, negative feedback,
and MMR, plus the additive Phase 8 collaborative and hybrid formulas. All
constants are configurable; none are hidden in code. “Calibration” here means
**affine rescaling into `[0, 1]` relative to the relevance floor**. It is not
probability calibration, and the resulting scores are not calibrated confidence
values.

## Similarity calibration

Every cosine component is rescaled before weighting:

```text
calibrated(similarity) = clamp01((similarity - minSimilarity) / (1 - minSimilarity))
```

With `minSimilarity = 0.60`:

| Cosine | Calibrated |
|---|---|
| `<= 0.60` | `0.0` |
| `0.70` | `0.25` |
| `0.80` | `0.50` |
| `0.90` | `0.75` |
| `1.00` | `1.00` |

Why a floor is needed: `nomic-embed-text:v1.5` is anisotropic on this catalog.
Preflight measured catalog item-to-item cosine similarities of **0.661–0.841**,
related text queries around **0.69–0.76**, and unrelated text around
**0.49–0.55**. Raw cosine values are therefore not directly comparable across
signals, and a low raw value still contains baseline similarity. Subtracting the
floor removes that shared offset so an unrelated value contributes no positive
credit.

## Relevance gates

Two gates run before weighting:

1. **Absolute floor.** The candidate’s strongest evidence (`max` of positive and
   text similarity) must be at least `minSimilarity` (0.60). A candidate with no
   semantic evidence but a category match skips this gate, because category
   preference is a non-cosine signal.
2. **Relative z-score gate.** When at least
   `min-candidates-for-z-score = 3` candidates have evidence and the standard
   deviation is above `1e-9`, the candidate must have
   `z = (evidence - mean) / stdDev >= min-z-score = 0.0`. This drops
   below-average candidates within the current bounded candidate set.

Equal evidence skips the relative gate (`stdDev <= 1e-9`) rather than dividing by
zero. A candidate set smaller than three also skips it. The z-score gate is
relative to the candidate set, not to the whole catalog; it cannot be interpreted
as a global quality score.

Threshold limitations:

- They were chosen after observing this catalog’s similarity distribution, not
  fitted on a labelled training set.
- The absolute floor is conservative. Some genuinely related queries (for
  example a single vague word such as `ocean`) return no items rather than weak
  ones. This is intentional: the API returns fewer results instead of filling.
- A different embedding model, version, corpus, or normalization will require
  rechecking these values.

## Weighted score

For each remaining candidate, only components with actual evidence contribute:

```text
weighted = 0
weightSum = 0

if positiveCalibrated > 0:
    weighted  += 0.55 * positiveCalibrated
    weightSum += 0.55

if textCalibrated > 0:
    weighted  += 0.35 * textCalibrated
    weightSum += 0.35

if categoryMatch:
    weighted  += 0.25
    weightSum += 0.25

if positiveCalibrated > 0 and textCalibrated > 0:
    weighted  += 0.05
    weightSum += 0.05

base  = weighted / weightSum
score = base * (1 - 0.40 * negativeFactor)
```

Consequences:

- A category-only candidate has `base = 1.0`.
- A positive-only candidate has `base = positiveCalibrated`.
- A candidate supported by positive, text, and category divides by the full
  active weight sum, so adding weak signals does not automatically inflate it.
- The multi-source bonus rewards agreement between positive-item and text
  evidence.

The API rounds the score and reported similarities to six decimal places. Reasons
show three decimal places.

## Negative preferences

Negative items are excluded from the candidate set. For remaining candidates,
the best similarity to any negative item produces:

```text
negativeFactor = calibrated(negativeSimilarity)   // floor 0.78
score = base * (1 - 0.40 * negativeFactor)
```

- `negativeSimilarity < 0.78` → factor `0.0`, no penalty.
- `0.78 <= negativeSimilarity < 0.82` → graded penalty up to `0.40 * 0.1818 ≈ 7.3%`.
- `negativeSimilarity >= 0.82` → the candidate is suppressed entirely.

Suppression is counted in `applied.negativeSuppressedCount` and surfaced in the
notice. Negative similarity is never used as positive evidence, so a negative
preference cannot make an unrelated item more relevant. The penalty applies after
the relevance gates, which means strong positive evidence and strong negative
evidence are both visible rather than one silently replacing the other.

## Diversity with MMR

When `diversity=true`, more than one candidate survives, and at least one
candidate vector is available, the service reranks with Maximum Marginal
Relevance:

```text
MMR(c) = lambda * (score(c) / maxScore)
       - (1 - lambda) * max(cosine(c, selected))
```

- `lambda = 0.70` by default: 70% relevance, 30% diversity.
- `maxScore` normalizes relevance into `[0, 1]` so it is comparable with cosine.
- `selected` is the set already chosen; the first choice has no diversity penalty.
- Ties are broken by candidate id ascending.
- A candidate with no stored vector gets a diversity penalty of `0.0`; the code
  does not invent a similarity.
- MMR runs after scoring and before the `limit` truncation, over the bounded
  candidate set only.

`diversityApplied` is `true` only when MMR actually reordered the results. If
diversity is requested but no vectors are available, the response reports
`diversityApplied: false` rather than claiming diversification happened. In the
evaluation, MMR raised intra-list diversity from `0.0000` to `0.7000` on a
category-preference scenario with no change in P@5, R@5, or NDCG@5; see
[recommendation-evaluation.md](recommendation-evaluation.md).

## Collaborative and hybrid scores (Phase 8)

The authenticated endpoint adds a second, independent score. Content scores keep
the formula above; collaborative scores are normalized separately; the hybrid
stage combines them without changing either normalization.

### Collaborative score

```text
d(u)  = 1 / sqrt(1 + n_u)
x(u,i) = d(u) * weight(u,i)          // LIKE 1.0, saved-only 0.50, DISLIKE never
sim(i,j) = cosine(x(·,i), x(·,j))
cfRaw = Σ_seeds seed_weight * sim(seed, candidate) / Σ_seeds seed_weight
cfNorm = clamp01((cfRaw - 0.05) / (1 - 0.05))
confidence = support / (support + 1.0)
cf = cfNorm * confidence
```

- Support is the number of **distinct other users** with positive feedback on
  both the seed and the candidate. It must be at least `2`; this is validated in
  configuration, in the repository, and again in the scorer.
- The requester is excluded in SQL, so self-co-occurrence never counts.
- The `0.05` floor removes the shared baseline cosine between unrelated items.
- The confidence factor prevents a single co-occurrence (support `2`) from
  scoring as strongly as broad agreement (support `10`).
- Activity damping uses each user's total positive feedback count, so one heavy
  user cannot dominate the cosine.

### Hybrid score

```text
H = (w_c * I_c * c + w_f * I_f * f) / (w_c * I_c + w_f * I_f)
```

`I_c` / `I_f` are `1` only when that evidence exists. Missing evidence is omitted
from both the numerator and the denominator:

| Candidate has | Hybrid score |
|---|---|
| content only | `c` (Phase 6 score unchanged) |
| collaborative only | `f` (with the negative penalty applied once) |
| both | `0.65 * c + 0.35 * f` |
| neither | excluded |

The weights are configurable and are not required to sum to `1`, because the
denominator normalizes them. `0.65/0.35` expresses a deliberate preference for
content while leaving collaborative evidence able to reorder the list.

The negative-preference penalty is applied exactly once. Content candidates are
already penalized and suppressed by the Phase 6 pipeline. A collaborative-only
candidate is checked against the same `0.78`/`0.82` thresholds before the merge;
suppressed candidates are dropped. MMR runs after the merge, using the same
lambda and vector cosine as Phase 6.

Hybrid ordering is score descending, then collaborative support descending, then
content score, collaborative score, and id. This is deterministic.

## Deterministic ordering

Scored candidates are sorted by:

1. score descending;
2. positive similarity descending, nulls last;
3. text similarity descending, nulls last;
4. category match first;
5. catalog item id ascending.

Discovery is sorted by category slug, release year descending (nulls last),
title, and id. Categories are then interleaved round-robin so one large category
does not dominate the first page. The same request against the same data
therefore returns the same order.

## Component map

| Source | Positive evidence | Penalty | Can suppress | Reason text |
|---|---|---|---|---|
| Positive items | calibrated best cosine | no | no | “Similar to …” |
| Text preference | calibrated cosine | no | no | “Relevant to the declared text preference …” |
| Category preference | constant `1.0` | no | no | “Matches preferred category …” |
| Negative items | no | calibrated above 0.78 | at 0.82 | “Down-ranked for similarity …” |
| Collaborative (Phase 8) | aggregate co-preference (separate score) | collaborative-only: above 0.78 | at 0.82 | “Users with overlapping explicit feedback …” |
| Discovery | no score (`null`) | no | no | “Catalog discovery …” |

The scoring classes are pure functions with no database or framework
dependencies, which is why they are unit-tested directly.

## Phase 9 robustness evidence

Phase 9 sweeps bounded variants on two synthetic datasets (popularity-skewed and
medium-sparse) through the real hybrid service. The variants are:

- hybrid weights `0.50/0.50` and `0.80/0.20` versus the `0.65/0.35` default;
- collaborative `min-support = 3` versus `2`;
- similarity floor `0.00` and `0.10` versus `0.05`;
- MMR lambda `0.50` and `0.90` versus `0.70`.

Observed on one deterministic run (`K = 5`):

- Changing the hybrid content weight between `0.50` and `0.80` moved NDCG@5 by
  `0.0000` on both datasets and changed top-5 membership by at most one item
  (mean Jaccard `0.9917`). The default split is not falsified, but the sweep also
  cannot distinguish it from adjacent splits.
- Raising support to `3` increased NDCG@5 from `0.0537` to `0.0895` on
  popularity-skewed and from `0.0647` to `0.0790` on medium-sparse, while
  reducing catalog coverage and top-5 overlap. This is a real trade-off between
  stricter evidence and coverage, not proof that `3` is better.
- Floor changes had negligible ranking effect on these datasets; the floor and
  smoothing are corpus-specific calibration choices.
- MMR lambda was the most sensitive knob: `0.50` increased NDCG@5 on the skewed
  dataset but reduced it on medium-sparse; `0.90` reduced NDCG@5 on both. No
  single lambda dominated.

Because no variant improved relevance and diversity consistently across both
datasets, **production defaults are unchanged**: `0.65/0.35`, support `2`,
floor `0.05`, smoothing `1.0`, and MMR lambda `0.70`. The sweep is a sensitivity
report, not a tuning exercise. Exact rows are in
`E:\RecoSphereAI\.cache\phase9\robustness.csv` and summarized in
[recommendation-evaluation.md](recommendation-evaluation.md).
