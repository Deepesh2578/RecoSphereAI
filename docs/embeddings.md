# Embedding architecture

## Scope

Phase 4 provides local embedding generation and persistence only. It does not
provide semantic search, vector similarity queries, recommendations, ranking,
personalization, or AI explanations.

## Components

```text
Admin API (loopback only)
  POST /api/v1/admin/embeddings/run
        |
        v
CatalogEmbeddingService
  - bounded candidates
  - SHA-256 change detection
  - bounded batches
  - configured retries
  - per-item failure handling
        |
        +--> CatalogEmbeddingCandidateReader
        |      short read-only transaction, detached snapshots
        |
        +--> EmbeddingInputBuilder
        |      deterministic text + content hash
        |
        +--> EmbeddingProvider (interface)
        |      OllamaEmbeddingProvider -> POST /api/embed
        |
        +--> CatalogEmbeddingRepository (JDBC)
               pgvector upserts / failure rows / metadata
```

Provider-specific code is confined to `com.recosherai.embedding.provider`.
Application services depend on the `EmbeddingProvider` interface only.

## Provider contract

```java
float[] embed(String input);
List<float[]> embedBatch(List<String> inputs);
EmbeddingModelDescriptor descriptor();
```

`EmbeddingModelDescriptor` exposes model, version, Ollama tag, dimensions,
maximum batch size, and maximum input characters.

The Ollama provider:

- Calls the documented `POST /api/embed` endpoint.
- Uses a JDK `HttpClient` with configurable connect/read timeouts.
- Sends an explicit model tag (`nomic-embed-text:v1.5`).
- Rejects empty/blank inputs and over-limit batches before the HTTP call.
- Validates vector count, dimensions (768), finite components, and non-zero
  norm.
- Converts HTTP, timeout, malformed-JSON, and malformed-vector responses into
  `EmbeddingProviderException`.
- Does not log input text, silently truncate at the provider boundary, return
  zero vectors, or retry indefinitely.

LangChain4j is **not** used. The direct client avoids the unresolved
LangChain4j/Jackson 2.21.8 runtime risk and adds no Maven dependency.

## Deterministic input

Included, in this fixed order:

1. Title
2. Category name
3. Release year, when present
4. Sorted tags, or `(none)`
5. Description, when present

Excluded: item id, active flag, timestamps, category id/slug, request metadata,
and any user data. Those are unstable or irrelevant to content similarity.

Normalization:

- All whitespace runs collapse to one space.
- Leading/trailing whitespace is removed.
- Missing values are omitted safely.
- Tags come from the sorted tag set.

The input is capped at `recosphere.embedding.max-input-characters` (default
6,000). If it is longer, it is cut at the nearest word boundary after the
halfway point, stripped of trailing whitespace, and marked as truncated. The
SHA-256 hash is computed over the **final** text, so hashing and embedding
always refer to the same input.

## Persistence model

Migration `V4__create_catalog_embeddings.sql` adds
`catalog_item_embeddings`:

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` | Primary key, `gen_random_uuid()` |
| `catalog_item_id` | `uuid` | FK to `catalog_items`, `ON DELETE CASCADE` |
| `model` | `varchar(120)` | Model identity |
| `model_version` | `varchar(60)` | Model version/tag identity |
| `dimensions` | `integer` | Must equal `vector_dims(embedding)` for READY |
| `content_hash` | `varchar(64)` | SHA-256 for READY; NULL for FAILED |
| `embedding` | `vector` | pgvector, no fixed dimension in the column |
| `status` | `varchar(16)` | `READY` or `FAILED` |
| `failure_reason` | `varchar(500)` | Required for FAILED, NULL for READY |
| `created_at` | `timestamptz` | Creation time |
| `updated_at` | `timestamptz` | Last write time |

Constraints:

- Unique `(catalog_item_id, model, model_version)` prevents duplicates.
- A check enforces the READY/FAILED shape, including hash presence and vector
  dimension equality.
- Deleting a catalog item cascades to its embeddings.

JDBC is used instead of JPA because pgvector needs `CAST(? AS vector)` and a
provider-specific type. Successful writes use `INSERT ... ON CONFLICT DO
UPDATE`, so repeated runs update one row instead of adding rows.

### Why the vector column is unconstrained

`embedding vector` has no fixed dimension in the DDL. The check constraint
compares `vector_dims(embedding)` with the row's `dimensions`. The application
still enforces 768 through configuration and provider validation. This lets a
future model with different dimensions reuse the table; it does **not** let a
malformed vector through.

## Status and failure behavior

- No row = never attempted or no successful/failed record.
- `FAILED` = an attempt failed and there is no valid vector for that
  item/model/version.
- `READY` = a validated vector is stored.
- A failure updates `FAILED` only when the existing row is not `READY`.
- A failure never clears or replaces an existing READY vector or hash.
- A later success changes `FAILED` to `READY`.
- Successful writes always replace the previous READY vector and hash.

## Batch workflow

1. Select up to `limit` candidates (bounded 1..100).
2. Order missing/failed rows first, then rows whose item changed after their
   last successful embedding, then oldest rows.
3. Build input and hash for each candidate in memory.
4. Skip a candidate when `force=false` and a READY row has the same hash and
   dimensions.
5. Send chunks of `min(batch-size, provider max)` to the provider.
6. Retry only `EmbeddingProviderException`, up to `retry-attempts` extra
   attempts (default 0).
7. Upsert each validated vector; a per-item persistence failure is recorded
   without counting the item as embedded.
8. Return counts for candidates, embedded, skipped, failed, and duration.

The read transaction closes before HTTP calls, so slow embedding requests do
not hold a database connection. Nothing runs automatically at application
startup.

## Inactive and soft-deleted items

- Default runs consider only `catalog_items.active = true`.
- `includeInactive=true` includes soft-deleted items.
- Existing embeddings are retained when an item is deactivated.
- Deleting a catalog row physically removes its embeddings through the foreign
  key cascade; the normal API only performs soft deletion.

## Model identity and re-embedding

- Model identity is part of the unique key.
- Changing model or version creates a separate row on the next run.
- Old model rows are retained until explicitly removed; this supports
  comparison and rollback.
- `force=true` re-embeds even when the content hash matches.
- Normal runs re-embed changed content without operator intervention.
- No endpoint deletes embeddings in Phase 4.

## Configuration

| Property | Env var | Default |
|---|---|---|
| `recosphere.embedding.model` | `EMBEDDING_MODEL` | `nomic-embed-text` |
| `recosphere.embedding.model-version` | `EMBEDDING_MODEL_VERSION` | `v1.5` |
| `recosphere.embedding.dimensions` | `EMBEDDING_DIMENSIONS` | `768` |
| `recosphere.embedding.base-url` | `OLLAMA_BASE_URL` | `http://127.0.0.1:11434` |
| `recosphere.embedding.connect-timeout` | `OLLAMA_CONNECT_TIMEOUT` | `5s` |
| `recosphere.embedding.read-timeout` | `OLLAMA_READ_TIMEOUT` | `120s` |
| `recosphere.embedding.max-input-characters` | `EMBEDDING_MAX_INPUT_CHARACTERS` | `6000` |
| `recosphere.embedding.batch-size` | `EMBEDDING_BATCH_SIZE` | `8` |
| `recosphere.embedding.max-batch-inputs` | `EMBEDDING_MAX_BATCH_INPUTS` | `16` |
| `recosphere.embedding.retry-attempts` | `EMBEDDING_RETRY_ATTEMPTS` | `0` |
| `recosphere.embedding.default-run-limit` | `EMBEDDING_DEFAULT_RUN_LIMIT` | `20` |

## Tests

- Input construction, normalization, hashing, truncation, and missing fields.
- Provider request shape, response parsing, dimension checks, zero-vector
  rejection, HTTP errors, malformed JSON, and timeouts.
- Skip/force/changed-content behavior, failure isolation, retry limits, batch
  boundaries, duplicate prevention, status transitions, and API errors.
- Real pgvector persistence, migration, cascade, duplicate rejection, and
  failure preservation.
- Real Ollama generation, 768-dimensional output, repeated-run skipping, and
  changed-content re-embedding.
