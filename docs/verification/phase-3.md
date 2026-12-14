# Phase 3 verification report

- **Date:** 2026-12-13
- **Scope:** PostgreSQL/pgvector, Redis, Flyway catalog schema, admin CRUD,
  tests, frontend catalog client, documentation
- **Gateway:** Phase 4 was not started. No model or Ollama download occurred.

## Result

Phase 3 is implemented and verified. Backend tests, live API checks, database
checks, restart persistence, Compose health, and frontend checks all passed.
Two defects found during verification were fixed: Boot 4 Flyway
auto-configuration was not active with `flyway-core` alone, and PostgreSQL
rejected the host's legacy `Asia/Calcutta` JDBC timezone alias.

## 1. Scope compliance

Implemented only the approved Phase 3 scope. Authentication, embeddings, Ollama,
semantic search, recommendations, personalization, AI explanations, and
application containers were not added. Redis has no application dependency.
Frontend changes are limited to a catalog client/screen and the required proxy
port fix.

## 2. Preflight inventory

| Item | Result |
|---|---|
| Git repository | Absent before Phase 3 |
| Docker engine | Stopped (`com.docker.service` stopped) |
| Docker context | `desktop-linux` |
| PostgreSQL host port 5432 | Occupied by an existing native PostgreSQL process (PID 7128) |
| Ports 5433 / 6379 / 8081 | Free |
| C: free | 9.27 GB |
| E: free | 157.06 GB |
| Docker data VHDX | `E:\docker\wsl\DockerDesktopWSL\disk\docker_data.vhdx`, 23.684 GB |

Post-start inventory (all projects): 11 containers (6 running), 13 images,
16 local volumes, 153 build-cache records. Existing workloads included
SecureAuth (4 running containers), Legal Analyzer (3 exited containers), and
Kafka plus Kafka UI (2 exited containers). RecoSphere added 2 containers and 1
volume. Nothing belonging to another project was modified or removed.

## 3. Git initialization

`git init` was run in `E:\RecoSphereAI`. Branch: `master`. No commit, remote,
or configuration change was made. `git check-ignore` confirmed `.env`,
`.cache/`, `.tools/`, `backend/target/`, `frontend/node_modules/`,
`frontend/dist/`, and `datasets/*` are ignored. `git status` reports no commits
yet and the project files as untracked.

## 4. Docker start without global changes

Docker Desktop was started from its existing installation. No Docker Desktop
setting, WSL setting, or global TEMP/TMP variable was changed. Engine became
ready with server version **29.4.1** and reported `/var/lib/docker` on the
Docker Desktop Linux VM.

## 5. Existing workload protection

Before and after:

- SecureAuth containers were already present and healthy. PostgreSQL, backend,
  frontend, and Redis containers were not touched.
- Legal Analyzer and Kafka containers were already exited and remained
  untouched.
- No prune, reset, WSL unregister, storage migration, or deletion was run.
- RecoSphere added only `recosphere-postgres` and `recosphere-redis` and one
  named volume, `recosphere-postgres-data`.
- Existing host port 5432 was left to its original process; RecoSphere binds
  5433.

## 6. Physical storage proof (E:)

| Evidence | Result |
|---|---|
| Docker settings | `CustomWslDistroDir = E:\docker\wsl\DockerDesktopWSL` |
| Docker VM root | `/var/lib/docker` present in the docker-desktop VM |
| Only docker-desktop disk | `E:\docker\wsl\DockerDesktopWSL\disk\docker_data.vhdx` |
| VHDX growth during Phase 3 | 23.684 GB -> 24.246 GB |
| Volume mountpoint | `/var/lib/docker/volumes/recosphere-postgres-data/_data` |

Conclusion: the named volume is inside the E:-backed Docker VHDX. This is a
Docker/WSL-layer proof, not a byte-offset mapping.

## 7. Image verification

| Image | Digest | Runtime evidence |
|---|---|---|
| `pgvector/pgvector:1.0.0-pg17` | `sha256:5b07d56d9dff59b4dcfa6bb385f1870c9c4a2f30389bab4444e8d361e0739061` | PostgreSQL 17.12, vector extension 1.0.0 |
| `redis:8.2.13-alpine` | `sha256:c2f846a0f0768d6b8049518442de3de14b71e07e12a1450fcb2573602ac0dcf3` | Healthy, `PING` -> `PONG` |

Both images were pulled and started; this is not a tag-existence claim only.

## 8. Compose validation, health, and exposure

- `docker compose config --quiet` exited `0`.
- `recosphere-postgres` -> `running|healthy`, `127.0.0.1:5433->5432/tcp`.
- `recosphere-redis` -> `running|healthy`, `127.0.0.1:6379->6379/tcp`.
- Host listeners for 5433 and 6379 reported `127.0.0.1` only.
- PostgreSQL health check uses `pg_isready`; Redis uses `redis-cli ping`.
- `.env` was copied from `.env.example` and remains gitignored.
- Redis runs with `--save "" --appendonly no`; it has no volume.

## 9. Flyway migrations

Startup log: "Successfully applied 4 migrations to schema public, now at
version v3." History:

| Rank | Version | Description | Success |
|---|---|---|---|
| 1 | 1 | enable vector extension | true |
| 2 | 2 | create catalog schema | true |
| 3 | 3 | create catalog indexes | true |
| 4 | (repeatable) | seed demo catalog | true |

`V1`-`V3` live in `db/migration`; the repeatable seed lives in `db/seed` and is
excluded by tests with `FLYWAY_LOCATIONS=classpath:db/migration`.

## 10. pgvector availability

```text
plpgsql=1.0
vector=1.0.0
```

The extension is installed through Flyway and queried from the running
database. No embedding column or vector index exists yet, by scope.

## 11. Schema integrity

| Object | Verified |
|---|---|
| `categories` | UUID PK, unique slug, slug/name checks, timestamps |
| `catalog_items` | UUID PK, FK to categories (`ON DELETE RESTRICT`), title/year checks, active flag, timestamps |
| `catalog_item_tags` | Composite PK, FK (`ON DELETE CASCADE`), non-blank check |
| Indexes | Category, active+created, release year, lower(title), tag |
| Flyway history | 4 successful rows |

Demo seed: 6 categories, 10 items, 15 tags. This is fictional demo content, not
MovieLens or benchmark data.

## 12. Live CRUD verification

Executed against the running jar, Compose PostgreSQL, and Flyway-applied schema:

| Operation | Result |
|---|---|
| List default | `200`, 10 seeded items |
| Get by ID | `200`, correct category and tags |
| Categories | `200`, 6 rows |
| Create | `201`, trimmed title, normalized/deduplicated tags |
| Update | `200`, changed title/year/active/tags |
| Delete | `204`, item retained with `active=false` |
| Re-read after delete | `200`, still present and inactive |

A final smoke pass on the packaged jar repeated create/update/delete and
validation. Final database state: 12 rows total, 10 active seed rows, 6
categories, 4 successful Flyway history rows.

## 13. Pagination, filtering, sorting

- `page=1&size=3&sort=title,asc`: page and size echoed, `totalPages=4`.
- Combined `category=movies&active=true&q=signal`: one match.
- `tag=mystery`: two matches.
- Default sort (`createdAt,desc`) and allow-listed `title`, `releaseYear`,
  `createdAt`, `updatedAt` verified.
- Unlisted field `description` returned `400`.
- `size=101` returned `400`.

## 14. Validation and error consistency

All responses used the same error object with timestamp, status, error, message,
path, and field errors.

| Case | Status |
|---|---|
| Blank title, null category, year 1700 | `400` with multiple field errors |
| Unknown item ID | `404` |
| Unknown category ID | `404` |
| Malformed UUID | `400` |
| Malformed JSON | `400` |
| Unknown route | `404` structured body |
| Oversized page | `400` |

Total live checks: **28/28 passed**.

## 15. Backend automated tests

```text
CatalogIntegrationTest          5 passed
CatalogServiceSortTest          5 passed
CatalogServiceTest              4 passed
SystemControllerTest            1 passed
RecoSphereAiApplicationTests    1 passed
Total: 16 passed, 0 failures, 0 errors, 0 skipped
```

`CatalogIntegrationTest` used Testcontainers 2.0.5 with a real
`pgvector/pgvector:1.0.0-pg17` container. It verified the extension, applied
migrations, CRUD, soft delete, pagination, sorting, filters, validation, errors,
and the absence of the demo seed in tests.

## 16. Restart persistence

1. Stopped the backend process.
2. Restarted the PostgreSQL container with `docker compose restart postgres`.
3. Waited for `healthy`.
4. Started the backend again.

Results:

- Catalog rows remained: 6 categories, 11 items (10 seed + verification item).
- Soft-deleted verification item remained with `active=false`.
- Flyway history remained at 4 rows; versioned migrations did not re-run.
- Public API still returned 11 items.
- No data duplication from the repeatable seed.

## 17. Redis verification

- Container healthy.
- `redis-cli ping` -> `PONG`.
- `save` empty and `appendonly` `no`, confirming ephemeral configuration.
- Bound to `127.0.0.1:6379`.
- Not used by the application in Phase 3.

## 18. Frontend verification

| Check | Result |
|---|---|
| `npm test` | 2 files, 8 tests passed |
| `npm run lint` | exit 0, no errors |
| `npm run build` | TypeScript + Vite build passed; 72 modules |
| Proxy | Vite `/api` targets `http://127.0.0.1:8081` |
| Catalog page | TanStack Query read-only browser for active items, with loading/error/empty states and pagination |

## 19. Documentation, limitations, and gate

Updated: `README.md`, architecture, setup/local development, database and
migrations, API reference, storage, security limitations, known issues,
dependency matrix, ADR 0002, and this report.

Key limitations:

- Admin endpoints are **unauthenticated** and local-development-only.
- Backend/PostgreSQL/Redis bind to loopback by default.
- Redis is provisioned but unused.
- No backups, migration rollback, OpenAPI UI, rate limiting, or audit log.
- C: had **3.66 GB** free at the end of verification (below the 5 GB warning,
  above the 3 GB hard stop). No cleanup was performed.
- `Asia/Calcutta` is rejected by this PostgreSQL build; UTC is enforced in the
  app and test JVM.

Phase 4 has not started. No Ollama installation, model download, embedding,
search, or recommendation work is included in this report.
