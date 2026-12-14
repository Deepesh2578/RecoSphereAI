# ADR 0003: Local embedding infrastructure

- **Date:** 2026-12-13
- **Status:** Accepted for Phase 4
- **Context:** The catalog needs local item embeddings without exposing an
  unauthenticated model service, using C: for large files, or adding an
  unverified LangChain4j/Jackson dependency mix. The machine has 4 GB VRAM,
  15.73 GB RAM, driver 537.70, and only ~3.6 GB free on C:.

## Decisions

### 1. Portable Ollama on E:

Ollama v0.40.22 is extracted from the official `ollama-windows-amd64.zip` into
`E:\RecoSphereAI\.tools\ollama\v0.40.22`. Models live in
`E:\RecoSphereAI\models`. No installer, service, or global environment variable
is used. The server binds to `127.0.0.1:11434` and runs with one loaded model and
one parallel request.

**Consequence:** the server is not available after a reboot until the
project-local start script is run. About 2.5 KB of Ollama identity/cache data
still lands in the user profile on C:.

### 2. One small embedding model: `nomic-embed-text:v1.5`

The model is 137M parameters, F16, 768 dimensions, and reports a 2048-token
context in Ollama. No chat or reranker model is installed. A 768-dimensional
vector is sufficient for either storage or cosine distance.

**Consequence:** changing model or version requires a new configuration identity
and re-embedding. Old rows are retained rather than deleted automatically.

### 3. Direct JDK HTTP client instead of LangChain4j

The provider uses the JDK `HttpClient`, Jackson 3, and a small `EmbeddingProvider`
interface. This avoids adding a dependency whose Jackson 2 version does not match
the Boot-managed version and keeps provider code replaceable.

**Consequence:** the project owns request/response parsing and vector validation.
The contract is explicitly tested with a fake HTTP server and real Ollama.

### 4. Deterministic, content-only input

Title, category name, release year, sorted tags, and description are included.
Ids, active state, timestamps, and request metadata are excluded. Whitespace is
normalized, missing fields are skipped safely, and the final text is capped at
6,000 characters at a word boundary. A SHA-256 hash records exactly what was
embedded.

**Consequence:** changing the input builder invalidates existing hashes and
causes a normal re-embedding pass. Character limits approximate tokens and are not
tokenizer-accurate.

### 5. Unconstrained pgvector column with a dimension check

`catalog_item_embeddings.embedding` is a `vector` without a fixed width. A check
constraint requires `vector_dims(embedding) = dimensions` for READY rows. The
application and provider enforce 768 today.

**Consequence:** a future model with different dimensions can reuse the table
without DDL. No similarity index exists yet because search is a later phase and
would need a fixed dimension and query plan.

### 6. One row per item/model/version with failure preservation

The unique key is `(catalog_item_id, model, model_version)`. READY stores a hash,
vector, and dimensions; FAILED stores a reason with null hash/vector. Successful
upserts replace a READY row; failed attempts update only non-READY rows.

**Consequence:** reruns are idempotent, a transient provider failure never
destroys a valid vector, and model migration can retain old rows for comparison
and rollback.

### 7. Explicit bounded runs, not startup work

Embedding is triggered by a synchronous, loopback-only admin endpoint with
`limit <= 100`, batch size 8 by default, and zero retries by default. Nothing
embeds at application startup and there is no scheduler or queue.

**Consequence:** an operator must run embedding after catalog changes. The
endpoint is unauthenticated until Phase 6 and must not be publicly exposed.

## Accepted limitations

- NVIDIA driver 537.70 is below Ollama's documented 551.61 minimum. GPU use was
  verified (`100% GPU`, 336 MB model, 737-747 MiB VRAM) but remains an
  unsupported configuration; no driver change was made.
- CPU fallback exists but was not benchmarked.
- Embedding input is character-capped rather than tokenizer-capped.
- No semantic search, vector index, ranking, recommendation, or explanation is
  part of this decision.
