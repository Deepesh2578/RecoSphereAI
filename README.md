# RecoSphereAI

Personalized recommendation platform with semantic search, hybrid ranking,
diversity-aware reranking, and explainable results.

**Current status: Phase 10 - local single-host HTTPS deployment hardening.**
PostgreSQL 17 + pgvector, Flyway migrations, catalog CRUD, a local Ollama
embedding pipeline, a read-only catalog browser, hybrid catalog search, an
explainable content-based recommendation engine, session authentication,
explicit preference profiles, explicit feedback, authenticated personalization,
a transparent item-item collaborative baseline with hybrid ranking, a test-only
multi-dataset evaluation framework, and a local single-host HTTPS deployment
(nginx, local development CA, least-privilege database roles, fail-fast
configuration validation, Origin validation, bounded limits, manual
backup/rehearsal) are implemented. Public-internet deployment, Kubernetes/cloud
orchestration, distributed sessions/rate limiting, matrix factorization, implicit
behavior tracking, LLM explanations, model training, production evaluation
dashboards, and Phase 11 work are **not** implemented. Each later phase starts
only after explicit approval.


## What works now

| Area | Phase 10 state |
|---|---|
| Database | PostgreSQL 17.12 + pgvector 1.0.0 in Docker, named volume on E: |
| Schema | Catalog, embeddings, generated `search_vector`, users, preferences, feedback |
| Migrations | Flyway `V1`-`V7` plus a separate repeatable demo seed |
| Catalog API | Paginated/filterable reads, admin create/update/soft-delete |
| Identity | Local accounts, BCrypt strength 12, server-side sessions, CSRF, rate limits |
| Authorization | Deny-by-default, `USER`/`ADMIN` roles, ownership from session |
| Preferences | Stored categories + optional text; inspect, replace, clear |
| Feedback | Explicit LIKE/DISLIKE/SAVE/remove; one normalized row per user/item |
| Personalization | `GET /api/v1/users/me/recommendations` with content + collaborative evidence |
| Collaborative | Item-item cosine over damped explicit feedback; requester excluded; support `>= 2` |
| Hybrid | Evidence-aware `0.65` content / `0.35` collaborative blend, then MMR |
| Embeddings | Local Ollama v0.40.22 + `nomic-embed-text:v1.5`, 768 dimensions |
| Embedding job | Bounded, explicit admin run with hashing, skip, retry, and status |
| Vector storage | pgvector upserts; one row per item/model/version |
| Search | `GET /api/v1/search`: semantic, lexical, and hybrid modes with filters |
| Recommendations | Similar items, explicit preferences, discovery, hybrid, cold-start fallback |
| Scoring | Calibrated components, absolute + z-score gates, negative suppression |
| Diversity | Optional deterministic MMR over real candidate embeddings |
| Explanations | Grounded reasons from actual scores/signals; contract-tested; no LLM |
| Evaluation | Five synthetic datasets × four strategies; P@K, R@K, NDCG, MRR, coverage, cold start, diversity, Gini |
| Robustness | Bounded sweeps over weights/support/floor/lambda + top-K Jaccard stability |
| Performance profile | p50/p95 and prepared-statement counts; descriptive, not an SLA |
| Failure handling | `degraded` search fallback, content fallback, or structured `503` |
| Errors | One JSON error shape with field-level validation details; generic dependency failures |
| Logs | No raw search text, passwords, session ids, CSRF tokens, or exception messages |
| Cache | Redis 8.2.13 runs for development only; intentionally unused and omitted from deployment |
| Deployment | Local single-host HTTPS on `127.0.0.1:8443` via nginx-unprivileged + local CA |
| DB privileges | `recosphere_app` runtime DML only; `recosphere_owner` migrations only |
| Config guard | `deploy` fails fast on placeholder secrets, insecure cookies, bad origins, runtime migrations |
| Health | Liveness (no dependencies), readiness (includes DB), bounded Ollama dependency group |
| Backups | Manual compressed dump + SHA-256 + disposable restore rehearsal |
| Frontend | Catalog, search, account, profile, feedback, and hybrid personalized UIs; nginx static build; 74 tests |
| Tests | 276 backend tests, including real PostgreSQL/pgvector, real Ollama, and deployment guards |

## Stack

| Layer | Technology |
|---|---|
| Backend | Java 21 bytecode, Spring Boot 4.2.0, Maven 3.9.9 |
| Database | PostgreSQL 17.12 + pgvector 1.0.0 |
| Cache | Redis 8.2.13 (development only; not used, not deployed) |
| Embeddings | Ollama v0.40.22, `nomic-embed-text:v1.5`, 768 dimensions |
| Frontend | React 19, TypeScript 5.9, Vite 8, Tailwind CSS 4, React Router, TanStack Query |
| Deployment | Docker Compose + nginx-unprivileged, local CA, PostgreSQL owner/app roles |

## Layout

```text
backend/        Spring Boot application, migrations, tests
frontend/       React + TypeScript SPA
deploy/         Local HTTPS deployment: Compose, nginx, roles, scripts, certs
infrastructure/ PowerShell scripts, local tooling
docs/           Architecture, setup, database, API, storage, security, reports
datasets/       Downloaded datasets (gitignored; no data downloaded)
models/         Ollama model store on E: (gitignored; nomic-embed-text only)
.tools/         Project-local Maven and portable Ollama (gitignored)
.cache/         Maven/npm/temp downloads and logs on E: (gitignored)
```

## Quick start

The Windows execution policy blocks `.ps1` files by default. Load the
project-local environment with a process-scoped bypass; this does not change
machine or user policy:

```powershell
powershell -ExecutionPolicy Bypass -NoExit -Command ". E:\RecoSphereAI\infrastructure\scripts\env.ps1"
```

Verify tools and storage:

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\verify-environment.ps1
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\verify-storage.ps1
```

Start infrastructure (PostgreSQL on `127.0.0.1:5433`, Redis on
`127.0.0.1:6379`):

```powershell
Copy-Item .env.example .env
docker compose up -d postgres redis
docker compose ps
```

Start the project-local Ollama server (models stay on E:):

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\start-ollama.ps1
```

Run the backend (Flyway applies migrations on startup):

```powershell
mvn -f .\backend\pom.xml test
mvn -f .\backend\pom.xml spring-boot:run

# Alternative after packaging. UTC avoids PostgreSQL rejecting this host's
# legacy "Asia/Calcutta" JVM timezone alias.
mvn -f .\backend\pom.xml -DskipTests package
java -Duser.timezone=UTC -jar .\backend\target\recosphere-backend-0.1.0-SNAPSHOT.jar
```

The backend listens on `127.0.0.1:8081`:

- `GET http://127.0.0.1:8081/actuator/health`
- `GET http://127.0.0.1:8081/api/v1/system/info`
- `GET http://127.0.0.1:8081/api/v1/catalog`
- `GET http://127.0.0.1:8081/api/v1/search?q=lighthouse&mode=hybrid`
- `GET http://127.0.0.1:8081/api/v1/recommendations/discover`
- `GET http://127.0.0.1:8081/api/v1/recommendations/similar/{itemId}`
- `POST http://127.0.0.1:8081/api/v1/recommendations`
- `GET http://127.0.0.1:8081/api/v1/auth/csrf`
- `GET http://127.0.0.1:8081/api/v1/auth/me` (signed in)

Search modes are `hybrid` (default), `semantic`, and `lexical`; see
[docs/search.md](docs/search.md) for filters, fallback behavior, and the
response contract. Recommendation strategies, scoring, and cold-start behavior
are in [docs/recommendations.md](docs/recommendations.md).

Generate embeddings explicitly (never at startup):

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\embed-catalog.ps1
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\embed-catalog.ps1 -Status
```

Run the frontend:

```powershell
cd .\frontend
npm.cmd run dev      # http://localhost:5173
npm.cmd run lint
npm.cmd test
npm.cmd run build
```

## Local HTTPS deployment (Phase 10)

The deployment is additive and separate from the development stack above. It
publishes only `127.0.0.1:8443`, runs the backend as `recosphere_app`, runs
migrations once as `recosphere_owner`, and omits Redis.

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\init-deploy-env.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\generate-certs.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\start-deploy.ps1
```

Open <https://localhost:8443>. The generated CA is local-only and **not publicly
trusted**; trust import/removal and the full runbook, proxy contract, database
roles, health model, and backup/restore rehearsal are in
[docs/deployment.md](docs/deployment.md). The development Compose file and its
ports (8081/5433/6379) are unchanged.

## Security warning

Phase 7 added registration, secure login/logout, server-side sessions, CSRF
protection, rate limiting, and `USER`/`ADMIN` authorization. Phase 10 adds a
local single-host HTTPS deployment with nginx, a local-only CA, explicit Origin
validation, trusted-proxy handling, least-privilege database roles, request
limits, and fail-fast configuration validation. This is **still not a production
security posture** and is not a security certification.

Development runs over plain HTTP without TLS. The deployment is loopback-only
(`https://localhost:8443`) with a local CA that is not publicly trusted. Sessions
and rate limiting remain in-memory and single-node; Redis is not used. Public
catalog/search/recommendation reads remain anonymous by design. Ollama listens
only on `127.0.0.1:11434`, deployment PostgreSQL and the backend have no host
ports, and credentials come from ignored environment files with no default admin
or hardcoded credential. See [docs/deployment.md](docs/deployment.md),
[docs/security.md](docs/security.md), and the first-admin bootstrap in
[security.md](docs/security.md#first-administrator-bootstrap). Do not expose this
build to the public internet.

## Verification snapshot

- Backend: **276 tests passed, 0 failures, 0 errors, 0 skipped**, including real
  Testcontainers PostgreSQL/pgvector, real Ollama embedding tests, search,
  identity, collaborative, Phase 9 evaluation/contract/profile suites, and Phase
  10 deployment guards.
- Frontend: **74 tests passed**, ESLint clean, TypeScript + Vite build succeeded.
- Schema: Flyway remains **V1–V7**; no migration was added. The development
  database retains 13 catalog items and 0 users.
- Deployment: Compose config valid; backend/frontend images built from
  digest-pinned bases; only `127.0.0.1:8443` is published; all containers
  healthy; TLS 1.3/1.2 verified with the local CA and TLS 1.1 rejected.
- Database privileges: runtime `recosphere_app` and migration
  `recosphere_owner` are both `NOSUPERUSER/NOCREATEDB/NOCREATEROLE`; Flyway
  history is owner-installed; live JDBC sessions are the app role.
- Fail-fast: empty, placeholder, plain-HTTP, insecure-cookie, and unapproved-seed
  configurations all refused before startup.
- Origin/CSRF/session: missing/malformed/disallowed origins `403`; allowed
  origin without CSRF `403`; allowed origin + CSRF succeeds; cookies are
  `Secure`, `HttpOnly`, `SameSite`; logout and account deletion invalidate.
- Health: readiness `503` while PostgreSQL was stopped, liveness `200`; readiness
  recovered to `200` after restart without restarting the backend.
- Backup: 30,618-byte dump with SHA-256, restored into a disposable database and
  dropped; the live database was not modified.
- Scans: OSV 0 findings across 99 runtime purls; `npm audit` 0 vulnerabilities;
  Docker Scout unavailable without authentication.
- Logs: no search canary, password-like value, or `JSESSIONID=` in backend or
  proxy logs.
- Evaluation: five deterministic synthetic datasets × four strategies, with
  leakage checks, shared metrics, and density segments. Full metrics are
  documented but are synthetic evidence only.
- Robustness: bounded sweeps over hybrid weights, support, floor, and MMR
  lambda; production defaults remain unchanged because no variant improved
  relevance and diversity consistently.
- Explanation contracts: reason/signal agreement, discovery and cold fallbacks,
  aggregate-only collaborative support, no peer identities, no causal or
  consensus overclaims.
- Performance profile: bounded p50/p95 and prepared-statement counts; not an SLA.
- Live hybrid checks: **18/18 passed** over HTTP in Phase 9, covering hybrid
  strategy, aggregate support `>= 2`, requester/seed exclusion, no peer
  identifiers, collaborative scoring, and content-preserving cold-start
  fallback.
- Live regression checks: **17/17 passed** in Phase 9, covering catalog,
  categories, lexical search, discovery/similar/preference requests,
  `not_evaluated` metadata on public routes, and unauthorized `/users/me` access.
- Live API: health groups `UP`; the runtime system-info phase label remains
  `phase-8-hybrid` because Phase 10 changes deployment, not ranking behaviour.
- Full evidence: [docs/verification/phase-9.md](docs/verification/phase-9.md)
  and [docs/verification/phase-10.md](docs/verification/phase-10.md).


This is **not** a production-readiness claim. See
[docs/security.md](docs/security.md) for remaining gaps.

## Storage policy

- All project data lives on **E:**.
- Docker volumes are backed by `E:\docker\wsl\DockerDesktopWSL\disk\docker_data.vhdx`.
- Ollama binary: `E:\RecoSphereAI\.tools\ollama\v0.40.22`
- Ollama models: `E:\RecoSphereAI\models`
- Maven repository: `E:\RecoSphereAI\.cache\maven`
- npm cache: `E:\RecoSphereAI\.cache\npm`
- Temp files: `E:\RecoSphereAI\.cache\temp`
- C: free space is guarded at 5 GB (warning) and 3 GB (failure). At the end of
  Phase 8 C: had about **3.53 GB** free, so the warning is active. No cleanup was
  performed; see [docs/storage.md](docs/storage.md).

## Documentation

- [Architecture](docs/architecture.md)
- [Setup and local development](docs/setup.md)
- [Authentication and sessions](docs/auth.md)
- [Authorization matrix](docs/authorization.md)
- [Preference profile API](docs/preferences.md)
- [Explicit feedback model](docs/feedback.md)
- [Authenticated personalization](docs/personalization.md)
- [Privacy and data lifecycle](docs/privacy.md)
- [Ollama and model storage](docs/ollama.md)
- [Embedding architecture](docs/embeddings.md)
- [Hybrid search](docs/search.md)
- [Recommendation engine](docs/recommendations.md)
- [Recommendation scoring and diversity](docs/recommendation-scoring.md)
- [Recommendation evaluation](docs/recommendation-evaluation.md)
- [Search evaluation](docs/search-evaluation.md)
- [Search performance](docs/performance.md)
- [Database and migrations](docs/database.md)
- [Migration guide](docs/migrations.md)
- [API reference](docs/api.md)
- [Hardware and resource limits](docs/hardware.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Storage](docs/storage.md)
- [Security architecture](docs/security.md)
- [Known issues](docs/known-issues.md)
- [Dependency matrix](docs/dependency-matrix.md)
- [Phase 3 verification report](docs/verification/phase-3.md)
- [Phase 4 verification report](docs/verification/phase-4.md)
- [Phase 5 verification report](docs/verification/phase-5.md)
- [Phase 6 verification report](docs/verification/phase-6.md)
- [Phase 7 verification report](docs/verification/phase-7.md)
- [Phase 8 verification report](docs/verification/phase-8.md)
- [Phase 9 verification report](docs/verification/phase-9.md)
- [ADR 0001: foundation decisions](docs/adr/0001-foundation-decisions.md)
- [ADR 0002: catalog persistence decisions](docs/adr/0002-catalog-persistence.md)
- [ADR 0003: local embedding infrastructure](docs/adr/0003-local-embeddings.md)
