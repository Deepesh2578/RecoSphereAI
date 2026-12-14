# Authenticated personalization (Phase 7, extended in Phase 8)

`GET /api/v1/users/me/recommendations` turns the caller's **explicit, stored**
signals into a recommendation request. It assembles a bounded request from the
owner's own data, adds already-engaged items to the exclusion set, and (Phase 8)
combines the Phase 6 content result with a transparent item-item collaborative
baseline over aggregate explicit feedback from **other** users.

The Phase 6 scorer, candidate generation, thresholds, negative suppression, and
MMR are unchanged. Collaborative evidence is optional: when it is absent, the
Phase 6 content response is returned unchanged.

## Request

```http
GET /api/v1/users/me/recommendations?category=movies&limit=10&diversity=true
```

| Parameter | Default | Rules |
|---|---|---|
| `category` | all | Optional category slug filter |
| `limit` | 10 | `>= 1`; recommendation service caps at its max (50) |
| `diversity` | service default (`true`) | `true`/`false` |

Requires an authenticated session (`401` otherwise). No user id is accepted.

## Signal assembly

| Stored signal | Request field | Bound |
|---|---|---|
| Preferred category slugs | `categoryPreferences` | 6 |
| Text preference | `textPreference` | 500 chars |
| `LIKE` + `SAVE` items | `positiveItemIds` and collaborative seeds | 10 most recent |
| `DISLIKE` items | `negativeItemIds` | 10 most recent |
| Any feedback row | exclusion ids | 200 most recent |

Collaborative seeds are the same bounded positive list, with LIKE weighted `1.0`
and saved-only weighted `0.50`. The collaborative query excludes the requesting
user, so their own feedback can never create evidence for themselves. See
[recommendations.md](recommendations.md#collaborative-and-hybrid-ranking-phase-8).

The exclusion set is passed separately to
`RecommendationService.recommend(request, extraExcludedIds)`. Exclusions remove
items from candidates and discovery without adding negative evidence, so a
liked item is omitted rather than penalized.

Excluding engaged items is configurable
(`PERSONALIZATION_EXCLUDE_ENGAGED_ITEMS`, default `true`). If disabled, liked and
saved items can reappear, and the response notice explains that.

## Response

The response is the same `RecommendationResponse` shape as Phase 6:

```json
{
  "strategy": "hybrid",
  "personalized": true,
  "fallback": false,
  "notice": null,
  "applied": {
    "sourceItemId": null,
    "categoryPreferences": ["movies"],
    "positiveItemIds": ["..."],
    "negativeItemIds": [],
    "textPreference": "quiet coastal mysteries",
    "category": null,
    "diversity": true,
    "negativeSuppressedCount": 0
  },
  "content": [
    {
      "item": { "id": "...", "title": "...", "categorySlug": "movies" },
      "score": 0.7812,
      "signals": {
        "positiveSimilarity": 0.8,
        "textSimilarity": 0.75,
        "negativeSimilarity": null,
        "categoryMatch": true,
        "sources": ["collaborative", "positive_item", "text_preference"],
        "negativePenaltyApplied": false,
        "discovery": false,
        "contentScore": 0.8125,
        "collaborativeScore": 0.41,
        "collaborativeSupport": 2,
        "collaborativeApplied": true
      },
      "reasons": [
        "Similar to selected item “...” (cosine 0.800).",
        "Users with overlapping explicit feedback also preferred this item (2 other users, collaborative score 0.410).",
        "Combined content and collaborative evidence."
      ]
    }
  ],
  "limit": 10,
  "totalElements": 5,
  "diversityApplied": true,
  "diversityMethod": "mmr",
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

`applied` echoes exactly what was used, so the UI can distinguish supplied from
usable signals. `collaborative` exposes aggregate counts only. Reasons remain
grounded in persisted signals and real scores; peer identities are never
returned.

`strategy` is `hybrid` when content and collaborative evidence are both present,
`collaborative` when only collaborative candidates survive, and the Phase 6
strategy (`similar`/`preferences`/`discovery`) otherwise.

## Behavior

- **Empty profile:** deterministic discovery results with
  `personalized: false`, `fallback: true`, a clear notice, and
  `collaborative.reason: "no_positive_seeds"`. No fabricated personalized
  scores.
- **One positive signal:** content scoring runs, but collaboration is skipped
  with `insufficient_seeds`; the reason is reported, not hidden.
- **Two or more positive signals, no supported neighbours:** content scoring
  runs and collaboration reports `no_supported_neighbors`.
- **Supported neighbours exist:** content and collaborative scores are blended,
  MMR runs once over the merged list, and `strategy` becomes `hybrid` (or
  `collaborative` when no content candidate survives).
- **Signals exist but no candidates pass the relevance gates:** an empty result
  with a threshold notice, not weakened results.
- **Negative signals:** penalized and hard-suppressed using the Phase 6
  thresholds, including collaborative-only candidates.
- **Positive signals without embeddings:** Phase 6 fallback behavior applies
  with a notice; collaborative evidence can still contribute if it exists.
- **Older signals beyond the bounds:** notices state which subset was used.
- **Exclusions beyond 200:** a notice states that older feedback items could
  still appear.

The service is deterministic for the same stored data and request.

## What is explicitly not done

- No matrix factorization, precomputed similarity table, or model training.
- No click/view/impression tracking and no implicit signals.
- No user-profile embedding.
- No LLM-generated explanations.
- No social graph or peer identities in responses; only aggregate support counts.
- No "personalized score" invented for discovery fallback.

## Reused Phase 6 pieces

| Piece | Reused as-is |
|---|---|
| Exact-cosine candidate query | Yes |
| Positive/text/category scoring weights | Yes |
| Relevance floor + z-score gate | Yes |
| Negative penalty + hard suppression | Yes (also applied to collaborative-only candidates) |
| MMR diversity | Yes, once after the hybrid merge |
| Grounded deterministic reasons | Yes, extended with aggregate collaborative reasons |
| Discovery ordering and fallback notices | Yes |

Phase 8 adds the collaborative query, normalization, hybrid blend, and the
`collaborative` metadata object. It does not alter the content formula. See
[recommendations.md](recommendations.md),
[recommendation-scoring.md](recommendation-scoring.md),
[recommendation-evaluation.md](recommendation-evaluation.md), and
[privacy.md](privacy.md).

See [recommendations.md](recommendations.md) and
[recommendation-scoring.md](recommendation-scoring.md) for the underlying model,
and [preferences.md](preferences.md) / [feedback.md](feedback.md) for the stored
signals.
