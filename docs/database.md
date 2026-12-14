# Database and migrations

## Runtime

| Item | Value |
|---|---|
| Engine | PostgreSQL 17.12 |
| Image | `pgvector/pgvector:1.0.0-pg17` |
| Image digest | `sha256:5b07d56d9dff59b4dcfa6bb385f1870c9c4a2f30389bab4444e8d361e0739061` |
| Extension | `vector` 1.0.0 |
| Host binding | `127.0.0.1:5433` |
| Database / user | `recosphere` / `recosphere` (from `.env`) |
| Volume | `recosphere-postgres-data` |
| Hibernate DDL | `validate` |

The container health check runs `pg_isready`. Credentials are supplied through
environment variables and are not committed: copy `.env.example` to `.env` and
change the placeholder password for anything beyond local development.

> The development user `recosphere` is a container superuser. The Phase 10
> deployment does **not** use it: it has separate migration and runtime roles
> with least privilege. See [deployment.md](deployment.md#database-privileges).


```powershell
Copy-Item .env.example .env
docker compose up -d postgres redis
docker compose ps
```

## Migration strategy

Flyway is the only schema authority. Hibernate never creates or alters tables.

| Location | Contents | Applied by default |
|---|---|---|
| `classpath:db/migration` | Versioned schema migrations | Yes |
| `classpath:db/seed` | Repeatable local demo data | Yes in local config |

Configuration in `application.yml`:

```yaml
spring:
  flyway:
    enabled: true
    locations: ${FLYWAY_LOCATIONS:classpath:db/migration,classpath:db/seed}
    clean-disabled: true
```

To run schema only (tests, CI, or a non-demo environment):

```powershell
$env:FLYWAY_LOCATIONS = 'classpath:db/migration'
```

### Current order

| Version | Script | Purpose |
|---|---|---|
| `V1` | `V1__enable_vector_extension.sql` | `CREATE EXTENSION IF NOT EXISTS vector` |
| `V2` | `V2__create_catalog_schema.sql` | Tables, primary keys, foreign keys, checks |
| `V3` | `V3__create_catalog_indexes.sql` | Lookup and listing indexes |
| `V4` | `V4__create_catalog_embeddings.sql` | Embedding table, unique key, shape checks, lookup indexes |
| `V5` | `V5__add_catalog_search_vector.sql` | Generated `search_vector` + GIN index |
| `V6` | `V6__create_identity_and_personalization.sql` | Users, preference profile, explicit feedback |
| `V7` | `V7__add_collaborative_feedback_index.sql` | Item-first collaborative feedback index |
| `R__` | `R__seed_demo_catalog.sql` | Deterministic local demo rows |

The repeatable seed uses fixed UUIDs and `ON CONFLICT DO NOTHING`, so it is
idempotent. It lives in a separate location so it can be excluded without
editing Java code.

In the Phase 10 deployment the runtime runs migrations-only with
`classpath:db/migration` and Flyway disabled; a one-shot `migrate` container
applies pending versions as `recosphere_owner`. Including `classpath:db/seed`
there also requires `DEPLOY_ALLOW_SEED=true`, otherwise the application refuses
to start.


Do not rename an applied migration or edit its checksum. Add a new `V8...`
migration instead. `clean-disabled: true` prevents accidental `flyway clean`.
See [migrations.md](migrations.md) for the forward-only procedure and model
change implications.

## Schema

### `categories`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` | Primary key |
| `slug` | `varchar(80)` | Unique, lowercase kebab-case check |
| `name` | `varchar(120)` | Non-blank check |
| `description` | `text` | Nullable |
| `created_at` | `timestamptz` | Defaults to `now()` |
| `updated_at` | `timestamptz` | Defaults to `now()` |

### `catalog_items`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` | Primary key |
| `title` | `varchar(200)` | Non-blank check |
| `description` | `text` | Nullable |
| `category_id` | `uuid` | `REFERENCES categories(id) ON DELETE RESTRICT` |
| `release_year` | `integer` | Nullable, check `1800..2200` |
| `active` | `boolean` | Defaults to `true`; soft-delete flag |
| `search_vector` | `tsvector` | Generated: `title` weight A + `description` weight B |
| `created_at` | `timestamptz` | Defaults to `now()` |
| `updated_at` | `timestamptz` | Defaults to `now()` |

### `catalog_item_tags`

| Column | Type | Notes |
|---|---|---|
| `catalog_item_id` | `uuid` | `REFERENCES catalog_items(id) ON DELETE CASCADE` |
| `tag` | `varchar(50)` | Non-blank check |

Primary key: `(catalog_item_id, tag)`.

### `catalog_item_embeddings`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` | Primary key, `gen_random_uuid()` |
| `catalog_item_id` | `uuid` | `REFERENCES catalog_items(id) ON DELETE CASCADE` |
| `model` | `varchar(120)` | Model identity, e.g. `nomic-embed-text` |
| `model_version` | `varchar(60)` | Version/tag identity, e.g. `v1.5` |
| `dimensions` | `integer` | Positive; must equal vector dimensions |
| `content_hash` | `varchar(64)` | SHA-256 hex for READY, NULL for FAILED |
| `embedding` | `vector` | pgvector value; no fixed width in the column |
| `status` | `varchar(16)` | `READY` or `FAILED` |
| `failure_reason` | `varchar(500)` | Required for FAILED, NULL for READY |
| `created_at` | `timestamptz` | Defaults to `now()` |
| `updated_at` | `timestamptz` | Defaults to `now()` |

Constraints:

- Unique `(catalog_item_id, model, model_version)` prevents duplicate rows.
- READY requires a hash, an embedding, no failure reason, and
  `vector_dims(embedding) = dimensions`.
- FAILED requires NULL hash, NULL embedding, and a non-null failure reason.
- Deleting a catalog item cascades to its embeddings.

### Indexes

- `idx_catalog_items_category_id`
- `idx_catalog_items_active_created_at (active, created_at DESC)`
- `idx_catalog_items_release_year`
- `idx_catalog_items_lower_title`
- `idx_catalog_items_search_vector` (GIN over `search_vector`)
- `idx_catalog_item_tags_tag`
- `idx_catalog_item_embeddings_status`
- `idx_catalog_item_embeddings_model (model, model_version)`

`search_vector` is generated from `catalog_items.title` and `description` only.
Category name and tag text are weighted at query time (C and D) because they live
in related tables. The GIN index is usable, but at 13 rows PostgreSQL normally
chooses a sequential scan, which is the correct plan at that size.

There is deliberately **no** HNSW/IVFFlat index. Phase 5 uses exact cosine
distance over the eligible vectors. The measured justification, trade-offs, and
scaling thresholds are documented in [performance.md](performance.md). Adding an
approximate index later requires a forward migration and a recall/latency
evaluation.

No interaction, recommendation, user, or analytics tables existed before
Phase 7.

## Seed data

The seed is small, deterministic, and **not** movie-domain benchmark data. It
contains six categories and ten fictional catalog entries across movies,
series, documentaries, books, games, and audio.

MovieLens is intentionally **not** downloaded. If it is used later, it must be
documented as a movie-domain benchmark dataset and kept separate from this demo
seed. The seed must never be presented as evaluation data.

## Verification queries

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select extname, extversion from pg_extension order by 1"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select installed_rank, version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select count(*) from catalog_items"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select status, count(*), min(vector_dims(embedding)), max(vector_dims(embedding)) from catalog_item_embeddings group by status"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select catalog_item_id, model, model_version, dimensions, status, content_hash, failure_reason, updated_at from catalog_item_embeddings order by updated_at desc limit 10"
```

Verified Phase 5 result: `vector=1.0.0`, six Flyway history rows (five
versioned plus one repeatable), 13 catalog items, 13 READY embeddings at 768
dimensions, no duplicate item/model/version rows, and `V5` at version 5.

## Phase 6: no schema change

Phase 6 added **no** migration, table, column, or index. The recommendation
engine reads the existing `catalog_items`, `categories`, and
`catalog_item_embeddings` tables and reuses the existing model/status indexes.
Candidate generation is a bounded exact-cosine SQL query; there is still no
HNSW/IVFFlat index.

Verified Phase 6 result: schema version 5, 13 catalog items (11 active), 13
READY embeddings at 768 dimensions, and the same index set as Phase 5. No data
was deleted or rewritten.

## Phase 7: identity and personalization schema (`V6`)

`V6` is additive. It creates four tables and three indexes and does not alter
catalog or embedding rows.

### `users`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` | Primary key, `gen_random_uuid()` |
| `username` | `varchar(32)` | Non-blank; format check; unique lower-case index |
| `password_hash` | `varchar(255)` | BCrypt hash only; non-blank check |
| `role` | `varchar(16)` | `USER` or `ADMIN` check; default `USER` |
| `enabled` | `boolean` | Default `true` |
| `created_at` / `updated_at` | `timestamptz` | Defaults to `now()` |

Constraint `ck_users_username_format` enforces
`^[A-Za-z0-9_.-]{3,32}$`. Unique index `uq_users_username_lower` makes usernames
case-insensitive.

### `user_preferences`

| Column | Type | Notes |
|---|---|---|
| `user_id` | `uuid` | Primary key; FK to `users` `ON DELETE CASCADE` |
| `text_preference` | `varchar(500)` | Nullable; non-blank check |
| `created_at` / `updated_at` | `timestamptz` | Defaults to `now()` |

### `user_preferred_categories`

| Column | Type | Notes |
|---|---|---|
| `user_id` | `uuid` | FK to `users` `ON DELETE CASCADE` |
| `category_id` | `uuid` | FK to `categories` `ON DELETE CASCADE` |
| `created_at` | `timestamptz` | Defaults to `now()` |

Primary key `(user_id, category_id)`; index
`idx_user_preferred_categories_category` supports reverse lookups.

### `user_item_feedback`

| Column | Type | Notes |
|---|---|---|
| `user_id` | `uuid` | FK to `users` `ON DELETE CASCADE` |
| `catalog_item_id` | `uuid` | FK to `catalog_items` `ON DELETE CASCADE` |
| `sentiment` | `varchar(8)` | `LIKE`, `DISLIKE`, or `NULL` |
| `saved` | `boolean` | Default `false` |
| `created_at` / `updated_at` | `timestamptz` | Defaults to `now()` |

Primary key `(user_id, catalog_item_id)` makes feedback one row per user/item.
Checks: sentiment allow-list and `sentiment IS NOT NULL OR saved`. Indexes:
`idx_user_item_feedback_item`,
`idx_user_item_feedback_user_updated (user_id, updated_at DESC)`, and the V7
index `idx_user_item_feedback_item_user (catalog_item_id, user_id)`.

### V6 invariants

- No plaintext password column exists.
- Feedback is explicit only; there is no event/click/view table.
- Deleting a user cascades preferences and feedback but never catalog rows.
- Deleting a category cascades preference associations; catalog item deletion
  cascades its feedback rows.
- One item cannot be both positive and negative; see [feedback.md](feedback.md).

## Phase 8: collaborative index (`V7`)

`V7` is additive and changes no rows, columns, constraints, or existing indexes:

```sql
CREATE INDEX idx_user_item_feedback_item_user
    ON user_item_feedback (catalog_item_id, user_id);
```

Why it exists: the collaborative query resolves users who gave positive feedback
on a seed item, then joins those users to co-preferred items. The primary key
`(user_id, catalog_item_id)` serves the user-first access path; V7 serves the
item-first path so the co-occurrence self-join is bounded to the seed
neighbourhood instead of the whole feedback table.

Measured plan evidence (scratch schema, 17,989 synthetic feedback rows, 4,706
active items) showed a `Bitmap Index Scan on idx_user_item_feedback_item_user`
for the seed-user lookup while the existing user-scoped feedback queries
continued to use `idx_user_item_feedback_user_updated`. Full output:
`E:\RecoSphereAI\.cache\temp\phase8-plancheck.out`. See
[verification/phase-8.md](verification/phase-8.md).

V7 does not add a precomputed similarity table and does not change privacy
semantics. The requester-exclusion and `>= 2` support gate remain in SQL.

### Phase 7 verification queries

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select installed_rank, version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select table_name from information_schema.tables where table_schema='public' and table_name like 'user%' order by 1"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select count(*) from users"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select count(*) from catalog_items"
```

Deleting a user must leave `catalog_items` and `catalog_item_embeddings`
unchanged; the account cascade is covered by the integration suite.

## Phase 10 deployment database

The deployment uses a **separate** database volume and role pair; the development
database is untouched.

| Item | Development | Deployment |
|---|---|---|
| Compose file | `docker-compose.yml` | `deploy/docker-compose.deploy.yml` |
| Volume | `recosphere-postgres-data` | `recosphere-deploy-postgres-data` |
| DB user | `recosphere` (superuser) | `recosphere_app` at runtime; `recosphere_owner` for migrations |
| Host port | `127.0.0.1:5433` | none (internal network only) |
| Seed | enabled by default | disabled unless explicitly opted in |

`deploy/postgres/init/01-roles.sh` runs once on an empty deployment volume:

1. creates the `vector` extension as the container superuser (the extension is
   not trusted by PostgreSQL);
2. creates `recosphere_owner` and `recosphere_app` with
   `NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS`;
3. makes the owner own the database and `public` schema;
4. revokes `PUBLIC` access and grants the runtime role only `CONNECT`, `USAGE`,
   and DML on tables/sequences, with matching default privileges.

The migration container runs Flyway as the owner and exits; the runtime starts
only after it exits `0`. The runtime has `ddl-auto=validate` and Flyway disabled.

Verified live in Phase 10:

```powershell
docker exec recosphere-deploy-postgres psql -U postgres -d recosphere -c `
  "select rolname, rolsuper, rolcreatedb, rolcreaterole from pg_roles where rolname like 'recosphere_%'"

docker exec recosphere-deploy-postgres psql -U postgres -d recosphere -Atc `
  "select distinct installed_by from flyway_schema_history"

docker exec recosphere-deploy-postgres psql -U postgres -d recosphere -Atc `
  "select usename from pg_stat_activity where datname='recosphere' and usename like 'recosphere_%'"
```

Results: both roles are non-superuser/non-createdb/non-createrole; Flyway history
is owned by `recosphere_owner`; live JDBC sessions are `recosphere_app`. The app
role is denied `CREATE DATABASE`, `CREATE ROLE`, and `CREATE TABLE`, but can
perform DML.

## Persistence

Development PostgreSQL data is in the named volume `recosphere-postgres-data`:

```text
/var/lib/docker/volumes/recosphere-postgres-data/_data
```

Docker's `/var/lib/docker` is the E:-backed Docker Desktop VHDX. A Phase 4
restart of the PostgreSQL container and the backend retained all 13 embedding
rows, kept Flyway at five history rows, and the next run skipped all 13 items.

The deployment volume `recosphere-deploy-postgres-data` also lives on the E:-
backed VHDX. A Phase 10 `docker compose down` (without `-v`) followed by `up -d`
recreated all containers and retained the Flyway history and user rows; the
migration container validated seven migrations and reported "No migration
necessary". Stopping only PostgreSQL made readiness `503` while liveness stayed
`200`; restarting it restored readiness without restarting the backend.

## Backups and restore

Phase 10 adds manual backup scripts for the deployment database:

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\backup.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\restore-rehearsal.ps1
```

The backup writes a compressed `pg_dump -Fc` dump plus a SHA-256 sidecar under
`infrastructure/data/backups` (gitignored). The rehearsal verifies the checksum,
restores into a new disposable `recosphere_restore_<timestamp>` database, prints
counts, and drops only that database. It never writes to the live database.

Still missing: WAL/PITR, off-host copies, encryption at rest, automated
scheduling, and a one-command restore into the live database. A same-host dump is
not disaster recovery. See [deployment.md](deployment.md#backup-and-restore-rehearsal).

