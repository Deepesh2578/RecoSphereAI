# Setup and local development

## Prerequisites (existing, no download)

| Tool | Location | Version |
|---|---|---|
| Oracle JDK | `C:\Program Files\Java\jdk-22` | 22.0.2 |
| Maven (project-local copy) | `E:\RecoSphereAI\.tools\apache-maven-3.9.9` | 3.9.9 |
| Node.js | `E:\NOde` | 24.14.0 |
| npm | via `E:\NOde\npm.cmd` | 10.2.0 |
| Git | `C:\Program Files\Git` | 2.46.2 |
| Docker CLI / Compose | `C:\Program Files\Docker` | 29.4.1 / 5.1.3 |
| Ollama (portable) | `E:\RecoSphereAI\.tools\ollama\v0.40.22` | 0.40.22 |
| Embedding model | `E:\RecoSphereAI\models` | `nomic-embed-text:v1.5` |

The JDK, Maven, Node.js, Git, and Docker were already installed. Maven was
copied from the existing VS Code Java extension pack to E: so builds do not
depend on the C: extension cache. Ollama was added in Phase 4 as an official
portable release on E:; see [ollama.md](ollama.md).

## Java decision

- **Compiler/runtime: Oracle JDK 22.0.2.**
- **Target: Java 21 bytecode** using `maven.compiler.release=21`.
- Verified: `javac --release 21` produces class file major version **65**.
- `JAVA_HOME` is set only inside project scripts. The global value is not
  modified.

## Environment

The default Windows execution policy blocks `.ps1` files. Load the environment
with a process-scoped bypass:

```powershell
powershell -ExecutionPolicy Bypass -NoExit -Command ". E:\RecoSphereAI\infrastructure\scripts\env.ps1"
```

This sets the current process only:

| Variable | Value |
|---|---|
| `JAVA_HOME` | `C:\Program Files\Java\jdk-22` |
| `MAVEN_HOME` | `E:\RecoSphereAI\.tools\apache-maven-3.9.9` |
| `MAVEN_USER_HOME` | `E:\RecoSphereAI\.cache\maven-user` |
| `MAVEN_OPTS` | Local repository + temp dir on E: |
| `npm_config_cache` | `E:\RecoSphereAI\.cache\npm` |
| `TEMP` / `TMP` | `E:\RecoSphereAI\.cache\temp` |
| `OLLAMA_MODELS` | `E:\RecoSphereAI\models` (when the portable binary exists) |
| `OLLAMA_HOST` | `127.0.0.1:11434` |

Cache pinning also works without the environment script:

- `backend/.mvn/maven.config` sets `maven.repo.local` to the E: cache.
- `frontend/.npmrc` sets `cache=../.cache/npm`.

## Infrastructure (Docker Compose)

`docker-compose.yml` defines only PostgreSQL and Redis. Application containers
arrive in a later phase.

```powershell
Copy-Item .env.example .env   # first run only; .env is gitignored
docker compose config --quiet
docker compose up -d postgres redis
docker compose ps
```

| Service | Image | Host binding | Purpose |
|---|---|---|---|
| `postgres` | `pgvector/pgvector:1.0.0-pg17` | `127.0.0.1:5433` | Catalog + embeddings |
| `redis` | `redis:8.2.13-alpine` | `127.0.0.1:6379` | Reserved cache; unused in Phase 4 |

PostgreSQL uses host port **5433** because another local project already uses
5432. Redis is intentionally ephemeral (`--save "" --appendonly no`); it is a
future cache, so persistence is not justified yet.

PostgreSQL data is stored in the named volume `recosphere-postgres-data`, which
lives inside the E:-backed Docker VHDX. Do not run `docker compose down -v`,
`docker system prune`, or any volume deletion without explicit approval.

Health and logs:

```powershell
docker compose ps
docker inspect --format '{{.State.Health.Status}}' recosphere-postgres
docker compose logs --tail=100 postgres redis
```

## Backend

```powershell
mvn -f .\backend\pom.xml test          # requires Docker for Testcontainers
mvn -f .\backend\pom.xml -DskipTests package
mvn -f .\backend\pom.xml spring-boot:run
```

- `GET http://127.0.0.1:8081/actuator/health`
- `GET http://127.0.0.1:8081/api/v1/system/info`
- `GET http://127.0.0.1:8081/api/v1/catalog`
- `GET http://127.0.0.1:8081/api/v1/auth/csrf`
- `GET http://127.0.0.1:8081/api/v1/admin/embeddings/status` (ADMIN session)

Flyway runs automatically on startup and enables the `vector` extension.
Hibernate uses `ddl-auto: validate`, so entity/schema drift fails fast instead
of modifying the database.

### Identity configuration

Phase 7 reads these environment variables (defaults in brackets):

| Variable | Default | Purpose |
|---|---|---|
| `SESSION_TIMEOUT` | `30m` | Idle session timeout |
| `SESSION_COOKIE_SECURE` | `false` | Set `true` behind HTTPS |
| `SECURITY_BCRYPT_STRENGTH` | `12` | BCrypt cost (10–16) |
| `SECURITY_LOGIN_RATE_LIMIT` | `10` | Login attempts per IP per window |
| `SECURITY_REGISTRATION_RATE_LIMIT` | `5` | Registrations per IP per window |
| `SECURITY_RATE_LIMIT_WINDOW` | `60s` | Rate-limit window |
| `SECURITY_RATE_LIMIT_MAX_KEYS` | `10000` | Bounded limiter key set |
| `RECOSPHERE_BOOTSTRAP_ADMIN_USERNAME` | unset | One-time first-admin username |
| `RECOSPHERE_BOOTSTRAP_ADMIN_PASSWORD` | unset | One-time first-admin password |
| `PERSONALIZATION_MAX_POSITIVE_ITEMS` | `10` | Positive signals used |
| `PERSONALIZATION_MAX_NEGATIVE_ITEMS` | `10` | Negative signals used |
| `PERSONALIZATION_MAX_CATEGORY_PREFERENCES` | `6` | Category bound |
| `PERSONALIZATION_MAX_TEXT_LENGTH` | `500` | Text bound |
| `PERSONALIZATION_EXCLUDE_ENGAGED_ITEMS` | `true` | Exclude liked/saved/disliked items |

### Collaborative and hybrid configuration

Phase 8 reads these environment variables (defaults in brackets):

| Variable | Default | Purpose |
|---|---|---|
| `COLLABORATIVE_MIN_SUPPORT` | `2` | Distinct other users required; hard floor `2` |
| `COLLABORATIVE_MIN_SEEDS` | `2` | Positive seeds required to run collaboration |
| `COLLABORATIVE_SAVE_WEIGHT` | `0.50` | Saved-only seed weight |
| `COLLABORATIVE_SIMILARITY_FLOOR` | `0.05` | Raw item-item cosine floor |
| `COLLABORATIVE_SUPPORT_SMOOTHING` | `1.0` | Support confidence smoothing |
| `COLLABORATIVE_MAX_FEEDBACK_ROWS` | `50000` | Positive-feedback population guard |
| `COLLABORATIVE_QUERY_TIMEOUT_SECONDS` | `2` | Statement timeout |
| `COLLABORATIVE_CANDIDATE_LIMIT` | `100` | Collaborative SQL result cap |
| `HYBRID_CONTENT_WEIGHT` | `0.65` | Content weight |
| `HYBRID_COLLABORATIVE_WEIGHT` | `0.35` | Collaborative weight |

Values are validated at startup: support below `2`, a seed count outside
`2..10`, or weights outside `[0, 1]` fail fast. See
[recommendations.md](recommendations.md#collaborative-and-hybrid-ranking-phase-8).

Register the first account through the UI or:

```powershell
# 1) bootstrap CSRF, 2) register, 3) log in
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Invoke-WebRequest -Method Get -Uri 'http://127.0.0.1:8081/api/v1/auth/csrf' -WebSession $session | Out-Null
$csrf = ($session.Cookies.GetCookies('http://127.0.0.1:8081') | Where-Object Name -eq 'XSRF-TOKEN').Value
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8081/api/v1/auth/register' -WebSession $session `
  -Headers @{ 'X-XSRF-TOKEN' = $csrf } -ContentType 'application/json' `
  -Body '{"username":"alice","password":"correct horse battery staple"}'
```

There is no default admin. See
[security.md](security.md#first-administrator-bootstrap) before assigning role
`ADMIN`.

### Embedding configuration

The backend reads these environment variables (defaults in brackets):

| Variable | Default |
|---|---|
| `OLLAMA_BASE_URL` | `http://127.0.0.1:11434` |
| `OLLAMA_CONNECT_TIMEOUT` | `5s` |
| `OLLAMA_READ_TIMEOUT` | `120s` |
| `EMBEDDING_MODEL` | `nomic-embed-text` |
| `EMBEDDING_MODEL_VERSION` | `v1.5` |
| `EMBEDDING_DIMENSIONS` | `768` |
| `EMBEDDING_MAX_INPUT_CHARACTERS` | `6000` |
| `EMBEDDING_BATCH_SIZE` | `8` |
| `EMBEDDING_MAX_BATCH_INPUTS` | `16` |
| `EMBEDDING_RETRY_ATTEMPTS` | `0` |
| `EMBEDDING_DEFAULT_RUN_LIMIT` | `20` |

Generate embeddings explicitly:

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\embed-catalog.ps1
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\embed-catalog.ps1 -Status
```

Nothing embeds automatically at application startup.

### Timezone note

The PostgreSQL JDBC driver forwards the JVM default timezone. This machine's
`Asia/Calcutta` alias is rejected by the PostgreSQL 17 server, so the
application sets its default timezone to UTC at startup and Surefire runs tests
with `-Duser.timezone=UTC`. No Windows global setting is changed. If you launch
the packaged jar directly, add `-Duser.timezone=UTC`.

## Frontend

Use `npm.cmd`, not `npm.ps1`, under Windows PowerShell 5.1.

```powershell
cd .\frontend
npm.cmd install
npm.cmd run dev        # http://localhost:5173
npm.cmd run lint
npm.cmd test
npm.cmd run build
```

Vite proxies `/api` to `http://127.0.0.1:8081`. IPv4 is explicit because the
backend binds only to the IPv4 loopback address.

## Scripts

| Script | Purpose |
|---|---|
| `infrastructure/scripts/env.ps1` | Load project-local environment (dot-source) |
| `infrastructure/scripts/verify-environment.ps1` | Tool versions + Java 21 bytecode proof |
| `infrastructure/scripts/verify-storage.ps1` | C:/E: free-space guard and required paths |
| `infrastructure/scripts/build.ps1` | Backend package + frontend production build |
| `infrastructure/scripts/test.ps1` | Backend tests + frontend lint/tests |
| `infrastructure/scripts/start-ollama.ps1` | Start project-local Ollama on loopback |
| `infrastructure/scripts/stop-ollama.ps1` | Stop only the project-local Ollama |
| `infrastructure/scripts/embed-catalog.ps1` | Run or inspect the embedding job |

`test.ps1` requires Docker because the integration tests start a real
`pgvector/pgvector:1.0.0-pg17` container. Tests are skipped gracefully when
Docker is unavailable (`disabledWithoutDocker = true`), so run with Docker for
full coverage.

## Ollama

Installed as a portable v0.40.22 release on E:. The only model is
`nomic-embed-text:v1.5` (768 dimensions, ~262 MiB).

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\start-ollama.ps1
Invoke-RestMethod http://127.0.0.1:11434/api/version
Invoke-RestMethod http://127.0.0.1:11434/api/tags
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\stop-ollama.ps1
```

Model files stay in `E:\RecoSphereAI\models`. Ollama binds only to
`127.0.0.1:11434`. Full details, model sizes, and resource evidence are in
[ollama.md](ollama.md) and [hardware.md](hardware.md). For failures, see
[troubleshooting.md](troubleshooting.md).

## Local HTTPS deployment (Phase 10)

The deployment is separate from the development stack and is driven by scripts
under `deploy/scripts`:

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\init-deploy-env.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\generate-certs.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\start-deploy.ps1
```

It publishes `127.0.0.1:8443` through nginx-unprivileged, runs migrations as
`recosphere_owner`, runs the backend as `recosphere_app`, disables the demo seed
by default, and does not use Redis. The generated CA is local-only and not
publicly trusted. The full runbook, configuration reference, fail-fast rules,
proxy contract, health model, and backup/rehearsal procedure are in
[deployment.md](deployment.md).

