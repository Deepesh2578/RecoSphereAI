# Phase 4 verification report

- **Date:** 2026-12-13
- **Scope:** Ollama, embedding provider abstraction, deterministic input,
  embedding generation, pgvector persistence, bounded batch workflow, tests,
  documentation
- **Gate:** No semantic search, recommendations, ranking, personalization, LLM
  explanations, chat, authentication, or frontend recommendation work was
  started.

## Result

Phase 4 is implemented and verified. The project-local Ollama server generated
real 768-dimensional embeddings with `nomic-embed-text:v1.5`, every active
catalog item was persisted, reruns skipped unchanged content, changed content
was re-embedded, failures never replaced valid vectors, and all rows survived
application and PostgreSQL restarts.

Backend tests: **59 passed, 0 failed, 0 errors, 0 skipped**. Final live suite:
**25/25 checks passed**. Separate failure-isolation, recovery, and restart checks
also passed.

## 1. Scope compliance

Implemented only the approved Phase 4 scope:

- Official portable Ollama installation on E:
- One embedding model, `nomic-embed-text:v1.5`
- Provider abstraction with single and batch embedding
- Deterministic embedding input and SHA-256 change detection
- Bounded catalog embedding runs
- pgvector persistence with model/version identity
- Failure-safe reruns and re-embedding support
- Tests and documentation

Not implemented: semantic search or similarity queries, vector indexes,
recommendation algorithms, ranking/reranking, user tracking, LLM explanations,
chat, authentication, application containers, additional models, or frontend
recommendation pages. No Git commit or push was made.

## 2. Preflight inventory

| Item | Result |
|---|---|
| C: free | 3.63 GB |
| E: free | 156.41 GB |
| CPU | Intel Core i5-12450H, 8C/12T |
| System RAM | 15.73 GB usable |
| GPU | NVIDIA RTX 3050 Laptop, 4,096 MiB VRAM |
| NVIDIA driver | 537.70 |
| Docker | Engine healthy; PostgreSQL/Redis containers healthy |
| Existing Ollama | Not installed |
| Existing model | None |
| Catalog database | Flyway V1-V3 applied; 12 items, 10 active |
| Host ports | 5432 owned by native PostgreSQL; 5433, 6379, 8081, 11434 free |
| Existing workloads | SecureAuth containers left untouched |

Ollama's Windows documentation lists driver 551.61 or newer. The machine has
537.70. No driver change was made, per the constraints. GPU operation was
verified rather than assumed.

## 3. Official Ollama acquisition and integrity

| Item | Value |
|---|---|
| Release | Official GitHub `v0.40.22` |
| Asset | `ollama-windows-amd64.zip` |
| Downloaded size | 1,770,695,005 bytes (~1.65 GiB) |
| SHA-256 | `8c07d3b7cdc20d8d5a5e129b44f2001e1bd55a06623c448ddcfa91673103f0a8` |
| Verification | Matched the official release asset checksum |
| Retained archive | `E:\RecoSphereAI\.cache\downloads\` |

The portable ZIP was required because C: had only about 3.63 GB free. The
Windows installer and its temporary extraction would have written several GB to
C: before any model download. No third-party mirror or wrapper was used.

## 4. Installation and effective paths

| Item | Effective path |
|---|---|
| Ollama binary | `E:\RecoSphereAI\.tools\ollama\v0.40.22\ollama.exe` |
| Extraction size | ~2.261 GB |
| Model store | `E:\RecoSphereAI\models` |
| Server log | `E:\RecoSphereAI\.cache\logs\ollama-serve.log` |
| Small Ollama home | `C:\Users\shrut\.ollama` (2,535 bytes) |
| Service registration | None |
| Global environment change | None |

The effective model directory was confirmed through `OLLAMA_MODELS`, the
presence of `models\blobs` and `models\manifests`, the reported tag/digest, and
`ollama ps`. The small C: home directory contains only Ollama's SSH identity and
a recommendation cache, not model data.

## 5. Model identity and dimensions

| Field | Value |
|---|---|
| Name | `nomic-embed-text:v1.5` |
| Digest | `0a109f422b47e3a30ba2b10eca18548e944e8a23073ee3f3e947efcf3c45e59f` |
| Size | 274,302,450 bytes (~261.6 MiB) |
| Parameters | 137M, F16 |
| Embedding dimensions | 768 |
| Context reported by Ollama | 2048 tokens |
| Endpoint | `POST /api/embed` |

Exactly one model was pulled. No chat model, reranker, or second embedding model
was downloaded. A direct request returned 768 components, and stored vectors were
verified as 768-dimensional and unit-normalized (`norm = 1.0`).

## 6. Runtime configuration and exposure

The project-local server runs with process-scoped values only:

```text
OLLAMA_MODELS=E:\RecoSphereAI\models
OLLAMA_HOST=127.0.0.1:11434
OLLAMA_KEEP_ALIVE=5m
OLLAMA_NUM_PARALLEL=1
OLLAMA_MAX_LOADED_MODELS=1
TEMP/TMP=E:\RecoSphereAI\.cache\temp
```

- Host listeners reported `127.0.0.1:11434` only.
- The backend listener reported `127.0.0.1:8081` only.
- Only one model is loaded and only one request is processed at a time.
- Start/stop scripts refuse to interfere with a different process on port 11434.
- No unauthenticated Ollama or admin surface is exposed beyond loopback.

## 7. GPU and resource measurements

| Metric | Observation |
|---|---|
| Runtime | `100% GPU` from `ollama ps` after a real embed |
| Loaded model size | 336 MB |
| Context | 2048 |
| VRAM used, loaded | 737-747 MiB |
| VRAM free, loaded | ~3.23 GiB |
| GPU temperature | 41-47 °C |
| GPU utilization | 5-35% idle, 100% during a batch |
| Free RAM before/after a 10-item run | 2.11 GB / 2.08 GB |
| Concurrent models | 1 |
| Parallel requests | 1 |

Measured latency:

| Operation | Observation |
|---|---|
| First embedding after model load | ~10.8 s |
| 10-item batch, warm | 1,986 ms (2.27 s wall including HTTP) |
| 10-item repeat, all skipped | 58 ms |
| 1 new item, warm | 213 ms |
| 1 changed item, warm | 156 ms |
| 1 item after Ollama restart | 3,697 ms |

These are observations, not benchmarks. CPU fallback exists in Ollama but was
not exercised, so no CPU latency is claimed.

## 8. Provider abstraction and validation

`EmbeddingProvider` exposes single embed, batch embed, and a model descriptor.
`OllamaEmbeddingProvider` is the only provider implementation and is confined to
`com.recosherai.embedding.provider`.

The provider:

- Uses the JDK `HttpClient` and Jackson 3, with no new Maven dependency.
- Sends the explicit model tag `nomic-embed-text:v1.5`.
- Applies configurable connect and read timeouts.
- Rejects blank inputs and over-limit batches before HTTP.
- Validates vector count, 768 dimensions, finite components, and non-zero norm.
- Converts HTTP, timeout, malformed JSON, and malformed-vector responses into
  `EmbeddingProviderException`.
- Never fabricates a vector, returns a zero vector, logs input text, or retries
  indefinitely.

LangChain4j was not used, avoiding its unresolved Jackson 2 mediation risk.

## 9. Deterministic input and change detection

Included fields, always in this order:

1. Title
2. Category name
3. Release year, when present
4. Sorted tags, or `(none)`
5. Description, when present

Excluded: item id, active flag, timestamps, category id/slug, request metadata,
and user data. Whitespace runs collapse to one space; missing fields are omitted
safely. Input is capped at 6,000 characters by default, truncated at a word
boundary, and hashed with SHA-256 after final normalization. The hash and the
embedded text therefore always refer to the same input.

## 10. Batch workflow and failure isolation

1. Select at most `limit` candidates, bounded to `1..100`.
2. Prefer missing/failed rows, then stale content, then oldest rows.
3. Build deterministic input and hash in a short read-only transaction.
4. Skip when a READY row has the same hash and dimensions and `force=false`.
5. Embed in chunks of `min(batch-size, provider maximum)`; default batch is 8.
6. Retry only provider exceptions, up to the configured extra attempts; default
   is 0.
7. Upsert each validated vector; a per-item persistence failure is counted as
   failed.
8. Return candidates, embedded, skipped, failed, and duration.

No database transaction is held during HTTP calls. Nothing runs automatically
at startup, and no background full-catalog job exists.

## 11. Flyway migration and schema integrity

`V4__create_catalog_embeddings.sql` is a new forward-only migration. V1-V3 were
not modified. Live history has five successful rows: V1, V2, V3, the repeatable
seed, and V4.

`catalog_item_embeddings` contains:

- `id` UUID primary key
- `catalog_item_id` UUID FK with `ON DELETE CASCADE`
- `model` and `model_version`
- `dimensions`
- `content_hash`
- `embedding vector` (unconstrained width)
- `status` (`READY`/`FAILED`)
- `failure_reason`
- `created_at` and `updated_at`

Integrity controls:

- Unique `(catalog_item_id, model, model_version)`.
- READY requires a 64-character hash, an embedding, no failure reason, and
  `vector_dims(embedding) = dimensions`.
- FAILED requires NULL hash, NULL embedding, and a non-null failure reason.
- Deleting a catalog item cascades to its embedding rows.
- Lookup indexes exist on status and model/version.
- No vector similarity index exists; search belongs to a later phase.

The vector column intentionally has no fixed width. Application configuration and
provider validation enforce 768 dimensions, while the check constraint allows a
future model with different dimensions without changing the table.

## 12. Persistence and re-embedding behavior

- One row exists per item/model/version; duplicate groups verified as **0**.
- Successful writes use `INSERT ... ON CONFLICT DO UPDATE`.
- A failure updates a row only when it is not already READY.
- A failure never clears or replaces an existing READY vector or hash.
- A later success converts FAILED to READY.
- `force=true` re-embeds even when the hash matches.
- Changing content causes a normal run to re-embed.
- Changing model/version creates a separate row and retains old rows for rollback
  comparison.
- No endpoint deletes embeddings in Phase 4.

## 13. Inactive and deleted items

- Normal runs consider only `active = true`.
- `includeInactive=true` includes soft-deleted items.
- Deactivation retains existing embeddings.
- Physical deletion cascades; the normal API only performs soft deletion.
- Final live state: 13 total items, 11 active, 13 READY embeddings, and 2 READY
  embeddings for inactive items.

## 14. API surface and validation

Admin-only, loopback-bound endpoints:

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/v1/admin/embeddings/run` | Bounded embedding pass |
| `GET` | `/api/v1/admin/embeddings/status` | Counts for the configured model |
| `GET` | `/api/v1/admin/embeddings/{itemId}` | Metadata only; never the vector |

Validation verified live:

- `limit=0` and `limit=101` return `400` with field details.
- Unknown item metadata returns `404`.
- A malformed UUID returns `400`.
- Errors use the application's single JSON error shape.
- The embedding endpoint is synchronous, bounded, and never automatic.

## 15. Live functional verification

Final suite: **25/25 checks passed**.

| Area | Result |
|---|---|
| Backend health and phase | UP; `phase-4-embeddings` |
| Flyway V4 and table | Applied; table and columns present |
| Status identity/dimensions | `nomic-embed-text:v1.5`; 768 |
| Status consistency | 13 ready, 0 failed, 0 missing, 13 total |
| Duplicate protection | 0 duplicate item/model/version groups |
| Vector shape | 13/13 READY rows at 768 dimensions; unit norm |
| Metadata | READY, 64-character SHA-256 hash |
| Repeat run | 11 candidates, 0 embedded, 11 skipped, 0 failed |
| Inactive retention | 2 inactive items retain READY embeddings |
| Validation | 404 and three `400` cases as expected |
| Binding | Backend and Ollama on `127.0.0.1` only |
| GPU | Direct embed returned 768 dimensions; model ran `100% GPU` |

Additional live checks:

- Initial run embedded all 10 active items in 1,986 ms.
- A new catalog item was embedded in 213 ms.
- Updating its content produced a new hash and a 156 ms re-embed.
- An `includeInactive` run brought total READY rows to 13.

## 16. Failure preservation and recovery

With Ollama stopped, a forced run returned
`candidates=1, embedded=0, failed=1`. The target item remained `READY`, its
content hash was unchanged, and its existing vector was not cleared.

After restarting Ollama, the same item re-embedded successfully in 3,697 ms and
remained READY. This verifies that transient provider failure does not destroy
valid data and that recovery does not require manual database repair.

One item was re-embedded as part of recovery; it did not create a duplicate row.

## 17. Restart persistence

The backend process was stopped, the PostgreSQL container was restarted to
`healthy`, and the backend was started again.

- Status: 13 total, 13 ready, 0 failed, 0 missing.
- The sample embedding hash was unchanged.
- The next run skipped all 13 candidates.
- Flyway remained at five successful history rows.
- Database count: 13 rows, 13 distinct catalog items.
- No duplicate seed rows or duplicate embeddings appeared.

The model was unloaded by keep-alive after the idle period; this is expected and
does not affect stored vectors. A later request reloaded it on GPU.

## 18. Backend automated tests

Command:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-22'
$env:MAVEN_USER_HOME='E:\RecoSphereAI\.cache\maven-user'
$env:TEMP='E:\RecoSphereAI\.cache\temp'
$env:TMP=$env:TEMP
& 'E:\RecoSphereAI\.tools\apache-maven-3.9.9\bin\mvn.cmd' `
  -B -ntp -f 'E:\RecoSphereAI\backend\pom.xml' test
```

Result:

```text
CatalogIntegrationTest                 5 passed
CatalogServiceSortTest                 5 passed
CatalogServiceTest                     4 passed
SystemControllerTest                   1 passed
RecoSphereAiApplicationTests           1 passed
AdminEmbeddingControllerTest           6 passed
EmbeddingPersistenceIntegrationTest    9 passed
EmbeddingInputBuilderTest              5 passed
OllamaEmbeddingIntegrationTest         2 passed
OllamaEmbeddingProviderTest            9 passed
CatalogEmbeddingServiceTest           12 passed
Total: 59 passed, 0 failures, 0 errors, 0 skipped
```

The real Ollama test was **not skipped**. It made live embedding calls, verified
768-dimensional output, confirmed a repeat run skipped unchanged content, and
confirmed changed content was re-embedded. Testcontainers tests used real
`pgvector/pgvector:1.0.0-pg17` databases, not the Compose database.

Evidence log: `E:\RecoSphereAI\.cache\logs\phase4-tests-2.log`.

## 19. Frontend and infrastructure verification

Frontend (unchanged feature scope, re-verified in Phase 4):

| Check | Result |
|---|---|
| `npm test` | 2 files, 8 tests passed |
| `npm run lint` | Exit 0 |
| `npm run build` | TypeScript + Vite build succeeded |
| API proxy | `/api` targets `127.0.0.1:8081` |

Infrastructure:

- `docker compose config --quiet` exited 0.
- `recosphere-postgres` is running/healthy on `127.0.0.1:5433`.
- `recosphere-redis` is running/healthy on `127.0.0.1:6379`.
- Backend and Ollama are loopback-only.
- Existing SecureAuth and native PostgreSQL were not touched.

## 20. Documentation and storage

Created:

- `docs/ollama.md` - installation, model identity, paths, start/stop, updates
- `docs/embeddings.md` - provider, input, schema, workflow, configuration
- `docs/hardware.md` - GPU/RAM measurements, latency, operating limits
- `docs/troubleshooting.md` - Ollama, dimensions, memory, Flyway, test issues
- `docs/migrations.md` - forward-only rules and model-change procedure
- `docs/adr/0003-local-embeddings.md` - provider, model, storage, and GPU
  decisions

Updated:

- `README.md`
- `docs/architecture.md`
- `docs/setup.md`
- `docs/database.md`
- `docs/api.md`
- `docs/storage.md`
- `docs/security.md`
- `docs/known-issues.md`
- `docs/dependency-matrix.md`
- `docs/adr/0001-foundation-decisions.md` (Phase 4 resolutions noted)
- `.env.example`
- `infrastructure/scripts/env.ps1`
- Added `start-ollama.ps1`, `stop-ollama.ps1`, and `embed-catalog.ps1`

Disk at completion: **C: 3.61 GB free, E: 152.24 GB free**. Phase 4 consumed
about 4.2 GB on E: for the retained ZIP, extraction, and model. No cleanup,
deletion, Docker prune, model deletion, or driver change was performed. Git is
still uncommitted; all current project files are untracked.

## 21. Known limitations

- Embedding admin endpoints are unauthenticated; loopback binding and bounded
  runs are the only controls. Authentication is Phase 6 work.
- No semantic search, vector similarity index, ranking, or recommendation exists.
- Embedding runs are manual and synchronous. There is no queue or scheduler.
- Input limits are character-based (6,000), not tokenizer-accurate. Ollama
  reports a 2,048-token context.
- CPU fallback is supported by Ollama but unmeasured.
- NVIDIA driver 537.70 is below Ollama's documented 551.61 minimum. It works
  here but is unsupported.
- Model changes require manual configuration and re-embedding. Old rows are not
  automatically deleted.
- Retry count defaults to zero; transient failures remain FAILED until the next
  run.
- No embedding deletion or compaction endpoint exists.
- Ollama writes ~2.5 KB to C: even with models on E:.
- Real Ollama tests skip when the model is unavailable; a skipped test is not a
  pass.
- C: is below the 5 GB warning threshold. Review before further large work.

## 22. Gate

Phase 4 is complete and awaiting explicit approval. Phase 5 has not started.
No semantic search query, vector index, recommendation, ranking, tracking, LLM
explanation, chat, authentication, or frontend recommendation page has been
implemented. No commit or push was made.
