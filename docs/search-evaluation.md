# Search evaluation

This is a small, deterministic evaluation of the Phase 5 retrievers. It exists
to make retrieval behavior and its weak spots visible, not to claim benchmark
quality. The dataset is synthetic, the relevance judgments are binary and
incomplete, and the catalog is tiny.

## What was evaluated

Three modes over the same query set and the same catalog:

- `lexical`: PostgreSQL `websearch_to_tsquery` + `ts_rank_cd`
- `semantic`: exact pgvector cosine with the real `nomic-embed-text:v1.5` model
- `hybrid`: RRF fusion of both candidate lists

Parameters used: `fusionConstant = 60`, `candidateLimit = 50`, `active = true`,
`K = 5`.

## Dataset

20 fictional catalog items across movies, series, documentaries, books, games,
and audio, inserted into a throwaway `pgvector/pgvector:1.0.0-pg17`
Testcontainers database. The catalog was embedded by the real local Ollama model
through the normal embedding job (20 candidates, 20 embedded, 0 failed,
4.6 s).

The items contain titles, one-sentence descriptions, and tags. They were written
for this evaluation; they are not MovieLens, not a public benchmark, and not the
demo seed.

## Queries and judgments

15 queries were defined. 13 have at least one relevant item; 2 are controls with
no relevant item.

| # | Query | Category filter | Relevant items |
|---|---|---|---|
| 1 | `Lantern Harbor` (exact title) | none | Lantern Harbor |
| 2 | `Mapping the Deep` (exact title) | none | Mapping the Deep |
| 3 | `Lantern` (partial title) | none | Lantern Harbor |
| 4 | `Frequency` (partial title) | none | Midnight Frequency |
| 5 | `lighthouse` (keyword) | none | Lantern Harbor |
| 6 | `cozy` (tag-like keyword) | none | The Clockwork Garden |
| 7 | `a game where you repair a seaside beacon` (paraphrase) | none | Lantern Harbor |
| 8 | `researchers studying the darkest parts of the sea` (paraphrase) | none | Mapping the Deep |
| 9 | `instrumental songs for the early morning hours` (paraphrase) | none | Midnight Frequency |
| 10 | `memory` | `books` | The Salt Archive |
| 11 | `ocean` | `documentaries` | Mapping the Deep |
| 12 | `puzzle` | none | Lantern Harbor, The Clockwork Garden, Night at the Museum of Glass |
| 13 | `mystery` | none | Signal at Low Tide, The Cartographer's Orbit, Night at the Museum of Glass |
| 14 | `submarine warfare in the arctic` (no-match control) | none | none |
| 15 | `the` (low-information control) | none | none |

The judgments are the author's intent for a synthetic catalog. An item not
listed as relevant is treated as non-relevant by the metric code even if it is
arguably related. That makes precision a conservative lower bound, not a
complete assessment.

## Metrics

For each judged query, with the top 5 ranked results:

- **Precision@5** = relevant retrieved / 5.
- **Recall@5** = relevant retrieved / total relevant for the query.
- **MRR** = 1 / rank of the first relevant result, or 0 if none.
- **NDCG@5** = DCG@5 / ideal DCG@5 with binary gains.
- **Latency** = wall-clock time around `SearchService.search`, including the
  Ollama call for semantic and hybrid modes.

Metrics are macro-averaged over the 13 judged queries. The two control queries
are excluded from the averages and reported separately.

## Results

Run on 2026-12-12 against the local model and a Testcontainers database:

| Mode | Judged queries | P@5 | Recall@5 | MRR | NDCG@5 | Mean latency | p95 latency |
|---|---|---|---|---|---|---|---|
| Lexical | 13 | 0.2154 | 0.7692 | 0.7692 | 0.7692 | 10.8 ms | 31 ms |
| Semantic | 13 | 0.2615 | 1.0000 | 1.0000 | 0.9928 | 423.2 ms | 2,339 ms |
| Hybrid | 13 | 0.2615 | 1.0000 | 1.0000 | 1.0000 | 79.6 ms | 173 ms |

### How to read these numbers

- **P@5 is structurally low.** Most queries have exactly one relevant item, so
  the maximum possible P@5 is 0.2 for those queries. Values above 0.2 come from
  the two multi-relevance queries. This metric is not comparable to P@K on a
  dense, fully judged benchmark.
- **Recall@5 = 1.0 is not impressive on 20 items.** With K = 5 and 20 items,
  many retrievers can find one relevant item. It does show that the semantic and
  hybrid modes never missed the judged item in this set.
- **Lexical recall is lower** because paraphrases and tag-like queries
  (`cozy`, `memory`) do not share surface terms with the documents. Exact and
  partial title queries worked.
- **Hybrid NDCG@5 = 1.0** means the relevant item was ranked first for every
  judged query in this set. The semantic-only run had one query where a relevant
  item was not first, giving 0.9928. This is a small, favorable sample, not
  evidence that hybrid always wins.
- **The semantic latency is the Ollama call.** PostgreSQL cosine retrieval
  itself was under 1 ms in the inspected plan. The p95 includes a slow model
  response; it is not a stable service-level target.
- **Hybrid being faster than semantic in this run is noise**, not an algorithmic
  advantage. Both embed the query once.

## Control queries

### No-match: `submarine warfare in the arctic`

| Mode | Results | Observation |
|---|---|---|
| Lexical | 0 | Correctly returns nothing; no document shares the terms. |
| Semantic | 5 | Returns nearest neighbours with similarities around 0.44-0.55. |
| Hybrid | 5 | Same nearest neighbours, semantically matched only. |

This is the clearest limitation of the current design: semantic retrieval has no
similarity floor, so an unrelated query still produces a ranked list. The
response exposes `semanticSimilarity` and `signals.semanticRank`, so a caller
can apply its own threshold, but the default API and UI do not.

### Low-information: `the`

| Mode | Results | Observation |
|---|---|---|
| Lexical | 0 | The English dictionary treats `the` as a stop word; no match. |
| Semantic | 5 | Nearest neighbours, effectively arbitrary. |
| Hybrid | 5 | Degrades to semantic-only results. |

Neither control crashes or returns a misleading "empty" success. They do show
that low-information queries are not rejected or filtered.

## Limitations

- Synthetic 20-item catalog with short descriptions; real catalogs are larger,
  noisier, and multilingual.
- Binary, incomplete judgments by one author. No inter-annotator agreement and
  no graded relevance.
- Unjudged items are counted as non-relevant, which penalizes precision for
  plausible-but-unlisted results.
- One fixed K = 5; no sweep over K, fusion constant, or candidate limit.
- No confidence intervals and no repeated trials; latency is a single local run.
- The model and database ran on the same workstation with no concurrent load.
- The evaluation does not test failure injection, concurrency, or large-catalog
  scaling. Those are covered by integration tests or documented as deferred.
- Absolute numbers must not be compared with public retrieval benchmarks. The
  only defensible comparison is between the three modes on this dataset.

## Reproduce

Prerequisites: Docker running and the project-local Ollama serving
`nomic-embed-text:v1.5`.

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-22'
$env:MAVEN_USER_HOME='E:\RecoSphereAI\.cache\maven-user'
$env:TEMP='E:\RecoSphereAI\.cache\temp'
$env:TMP='E:\RecoSphereAI\.cache\temp'

E:\RecoSphereAI\.tools\apache-maven-3.9.9\bin\mvn.cmd -B -ntp `
  -f E:\RecoSphereAI\backend\pom.xml `
  -Dtest=SearchEvaluationIntegrationTest test
```

The test prints the dataset size, query count, model tag, per-mode metrics, and
the control-query result counts. It uses `assumeTrue` and skips if Ollama or the
model is unavailable; a skip is not a pass. It does not touch the Compose
database.
