# Troubleshooting

## Ollama is unreachable

Symptom: embedding run returns `failed` and the log says "Embedding provider is
unreachable at http://127.0.0.1:11434", or `/actuator/health` is fine but
`/api/v1/admin/embeddings/status` cannot advance.

```powershell
Invoke-RestMethod http://127.0.0.1:11434/api/version
Get-NetTCPConnection -LocalPort 11434 -State Listen
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\start-ollama.ps1
```

The start script refuses to interfere if another process owns port 11434. Stop
that process yourself only if you know what it is.

Check the server log:

```powershell
Get-Content .\.cache\logs\ollama-serve.log -Tail 100
Get-Content .\.cache\logs\ollama-serve.log.err -Tail 50
```

## Model is not installed

```powershell
Invoke-RestMethod http://127.0.0.1:11434/api/tags |
  Select-Object -ExpandProperty models |
  Select-Object name
```

If `nomic-embed-text:v1.5` is absent, pull exactly that model. Do not pull
alternatives unless the storage/resource plan is re-approved.

```powershell
& .\.tools\ollama\v0.40.22\ollama.exe pull nomic-embed-text:v1.5
```

## Embedding run reports failures

```powershell
Invoke-RestMethod http://127.0.0.1:8081/api/v1/admin/embeddings/status
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select catalog_item_id, status, failure_reason, updated_at from catalog_item_embeddings where status='FAILED'"
```

A failure does not overwrite a READY vector. Fix the provider, then rerun.
`force` is not required for FAILED rows; they are retried on a normal run.

## Search returns 503

`503` means the requested retriever could not run. The message is deliberately
generic; the backend log has the cause.

| Mode | Usual cause |
|---|---|
| `semantic` | Ollama down, model missing, provider identity mismatch, malformed vector |
| `lexical` | PostgreSQL unavailable or SQL error |
| `hybrid` | both of the above; one failure alone returns `200` with `degraded: true` |

Check the provider and configuration:

```powershell
Invoke-RestMethod http://127.0.0.1:11434/api/tags
Invoke-RestMethod http://127.0.0.1:8081/api/v1/admin/embeddings/status
Invoke-RestMethod "http://127.0.0.1:8081/api/v1/search?q=lantern&mode=semantic"
```

If the identity mismatch message appears in the log, `EMBEDDING_MODEL`,
`EMBEDDING_MODEL_VERSION`, and `EMBEDDING_DIMENSIONS` do not match the running
provider. Search never re-embeds to "fix" this.

## Hybrid search shows a degraded notice

One retriever failed and the response contains only the other. This is expected
behavior, not a silent partial result: `degraded` is `true` and `notice` names
the missing signal. Fix the dependency and retry. Do not treat a degraded
response as a full hybrid ranking.

## Semantic results look unrelated

There is no similarity threshold in Phase 5 search. Semantic mode returns the
nearest candidates even for an unrelated or low-information query. Inspect
`signals.semanticSimilarity`; low scores (for example below ~0.55 in the local
model) are weak matches. Lexical mode may correctly return nothing for the same
query. This is a documented search limitation, not a crash.

Phase 6 recommendations do have a similarity floor and can return zero results.
If similar items or a text preference return empty, check the `notice`: the
source may lack a compatible `READY` embedding, or no candidate may have passed
the configured relevance threshold. See
[recommendations.md](recommendations.md).

## Lexical search misses a word I expected

- The dictionary is `'english'`; stemming and stop-word behavior are
  English-specific.
- Query parsing is `websearch_to_tsquery`: quoted phrases, `or`, and `-` have
  web-search semantics.
- Very short or stop-word-only queries produce no lexical matches.
- The generated vector covers title and description; category and tags are
  added at query time. Confirm the tag or category actually exists.
- At 13 rows the planner uses a sequential scan. That is not a broken GIN index;
  see [performance.md](performance.md).

## Search query is rejected with 400

- `q` must be non-blank and at most 200 characters after whitespace
  normalization.
- `mode` must be `hybrid`, `semantic`, or `lexical`.
- `page >= 0`; `size` must be `1..50`.
- A non-numeric `page` or `size` returns a parameter-type error.

## Search page does not update as I type

The frontend debounces input by 300 ms and TanStack Query aborts stale requests.
If results never appear, check the browser network panel and the backend log. A
`503` shows a dependency message rather than an empty result set. Confirm the
Vite proxy still targets `http://127.0.0.1:8081` (IPv4, not `localhost`).


## Dimension mismatch

Symptom: "has N dimensions; expected 768".

The stored model must match `EMBEDDING_DIMENSIONS`. If you changed models,
update model, version, and dimensions together. Existing rows for the old model
remain and are not reused.

## Timeout

The default read timeout is 120 seconds. First model load on CPU or a very cold
start can exceed a shorter value. Do not raise it blindly; check Ollama load
time and free RAM first. Override only for a controlled run:

```powershell
$env:OLLAMA_READ_TIMEOUT = '180s'
```

## Out of memory or GPU errors

- Confirm only one model is loaded: `ollama ps`.
- Restart the project-local server to unload it.
- Lower `EMBEDDING_BATCH_SIZE` (for example 4) and `limit`.
- Free RAM by stopping unrelated local workloads you own.
- Do not change the NVIDIA driver or GPU settings as part of routine
  troubleshooting.

## C: free space is low

The storage guard warns below 5 GB and fails below 3 GB.

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\verify-storage.ps1
```

Do not delete caches, models, containers, or volumes without approval. Check
`docs/storage.md` first.

## PostgreSQL connection or timezone errors

This host's JVM exposes the legacy `Asia/Calcutta` alias, which PostgreSQL 17
rejects. The application pins UTC in `main`, and Surefire uses
`-Duser.timezone=UTC`. If you launch the jar directly, include:

```powershell
java -Duser.timezone=UTC -jar .\backend\target\recosphere-backend-0.1.0-SNAPSHOT.jar
```

PostgreSQL is on host port **5433**, not 5432.

## Flyway checksum or migration error

Do not edit an applied migration. Add a new forward-only migration. If a local
database has a failed migration, inspect `flyway_schema_history` and repair it
deliberately; there is no automatic rollback.

## pgvector extension missing

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select extname, extversion from pg_extension where extname='vector'"
```

`V1` enables it. Tests use the same `pgvector/pgvector:1.0.0-pg17` image.

## Integration tests skip

Testcontainers tests are skipped when Docker is unavailable. Ollama tests are
skipped when `/api/tags` does not contain `nomic-embed-text:v1.5`. Start Docker
and the project-local Ollama, then rerun:

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\test.ps1
```

A skipped Ollama test is not a pass; check the surefire output.

## Mockito warning on JDK 22

"Mockito is currently self-attaching..." is a future-JDK warning. Tests pass on
JDK 22. Configure Mockito as a test agent when the toolchain is revisited.

## Frontend cannot reach the API

Vite proxies `/api` to `http://127.0.0.1:8081`. The backend binds IPv4 loopback
only. Confirm the backend is running and that the proxy target was not changed
to `localhost`, which can resolve to IPv6 first.
