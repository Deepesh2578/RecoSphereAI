# Migration guide

## Rules

1. Flyway is the only schema authority. Hibernate runs with `ddl-auto: validate`.
2. Applied migrations are immutable. Never edit `V1`-`V7` or rename a file.
3. Add the next version (`V8`, ...) for every schema change.
4. `clean-disabled: true` is intentional. There is no `flyway clean` shortcut.
5. There are no rollback scripts. Recovery is restore from a backup; the
   deployment now has manual dump/rehearsal scripts, but the development
   database still has no automated backup.
6. Demo data is a repeatable seed in a separate location and can be excluded
   with `FLYWAY_LOCATIONS=classpath:db/migration`.
7. Test the migration against a real `pgvector/pgvector:1.0.0-pg17` container
   before applying it to the Compose database.
8. In deployment, migrations run in a separate one-shot container as
   `recosphere_owner`; the runtime role never runs Flyway.


## Current history

| Version | Script | Purpose |
|---|---|---|
| `V1` | `V1__enable_vector_extension.sql` | `CREATE EXTENSION IF NOT EXISTS vector` |
| `V2` | `V2__create_catalog_schema.sql` | Categories, items, tags, constraints |
| `V3` | `V3__create_catalog_indexes.sql` | Catalog lookup/listing indexes |
| `V4` | `V4__create_catalog_embeddings.sql` | Embedding table, unique key, checks, indexes |
| `V5` | `V5__add_catalog_search_vector.sql` | Generated `search_vector`, GIN index |
| `V6` | `V6__create_identity_and_personalization.sql` | Users, preferences, explicit feedback |
| `V7` | `V7__add_collaborative_feedback_index.sql` | Item-first collaborative feedback index |
| `R__` | `R__seed_demo_catalog.sql` | Repeatable deterministic demo data |

Local startup applies migrations plus the seed. Tests apply migrations only.

## Deployment migration flow (Phase 10)

`deploy/docker-compose.deploy.yml` has two database identities and one implicit
ordering:

```text
postgres (empty volume)
  → postgres/init/01-roles.sh creates vector + owner/app roles
  → migrate (SPRING_PROFILES_ACTIVE=deploy, DEPLOY_MIGRATION_ONLY=true,
             POSTGRES_USER=recosphere_owner, FLYWAY_ENABLED=true,
             FLYWAY_LOCATIONS=classpath:db/migration, ddl-auto=none)
  → backend (POSTGRES_USER=recosphere_app, FLYWAY_ENABLED=false,
             ddl-auto=validate)
```

`backend.depends_on.migrate` uses `condition: service_completed_successfully`, so
the runtime does not start if the migration fails. The migration container exits
after Flyway completes; it is not a long-running service.

Adding a migration:

1. Add `V8__...sql` under `backend/src/main/resources/db/migration`.
2. Never edit `V1`–`V7`.
3. Rebuild the backend image and run
   `deploy/scripts/start-deploy.ps1`.
4. Verify the migrate container exited `0` and Flyway history contains `V8`.
5. Verify readiness is `200` and the app still returns expected data.

The seed stays out of the deployment unless both
`DEPLOY_ALLOW_SEED=true` and `FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/seed`
are set. The validator rejects the seed location without the explicit opt-in.

## Applying V7


`V7` is additive: it adds one composite index to `user_item_feedback` and a
comment on that index. It does not modify rows, columns, constraints, or V1–V6
objects.

```sql
CREATE INDEX idx_user_item_feedback_item_user
    ON user_item_feedback (catalog_item_id, user_id);
```

It supports the Phase 8 collaborative query, which resolves seed users
item-first before joining co-preferred items. Flight check:

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select indexname, indexdef from pg_indexes where tablename='user_item_feedback' order by indexname"
```

Do not edit `V7` after it has been applied. Any follow-up change is a new `V8`
migration.

## Applying V6

`V6` is additive: it creates `users`, `user_preferences`,
`user_preferred_categories`, and `user_item_feedback` plus indexes. It does not
modify catalog or embedding rows and does not seed an account.

```powershell
docker compose up -d postgres redis
mvn -f .\backend\pom.xml spring-boot:run
```

On startup Flyway applies `V6` and logs:

```text
Migrating schema "public" to version "6 - create identity and personalization"
Successfully applied 1 migration ...
```

Or restart the packaged backend:

```powershell
java -Duser.timezone=UTC -jar .\backend\target\recosphere-backend-0.1.0-SNAPSHOT.jar
```

Verify:

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select installed_rank, version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select table_name from information_schema.tables where table_schema='public' and table_name like 'user%' order by 1"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select count(*) from catalog_items"
```

After V6 there are still zero users until someone registers or an operator runs
the first-admin bootstrap. Create the first admin deliberately; see
[security.md](security.md#first-administrator-bootstrap).

Do not edit `V6` after it has been applied. Any follow-up change, such as adding
a role-audit table or a session store, is a new `V7` migration. (V7 is now the
collaborative index; a future change would be `V8`.)

## Applying V5

`V5` is additive: it adds a generated column and a GIN index. It does not change
or delete existing rows.

```powershell
docker compose up -d postgres redis
mvn -f .\backend\pom.xml spring-boot:run
```

On startup Flyway applies `V5` and logs:

```text
Migrating schema "public" to version "5 - add catalog search vector"
Successfully applied 1 migration ...
```

Or restart the packaged backend:

```powershell
java -Duser.timezone=UTC -jar .\backend\target\recosphere-backend-0.1.0-SNAPSHOT.jar
```

Verify:

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select installed_rank, version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select column_name, udt_name, is_generated from information_schema.columns where table_name='catalog_items' and column_name='search_vector'"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select indexname, indexdef from pg_indexes where tablename='catalog_items' and indexname='idx_catalog_items_search_vector'"
```

After V5, `search_vector` is maintained automatically by PostgreSQL on
`INSERT`/`UPDATE` of `title` or `description`. The GIN index is maintained by
PostgreSQL as well. No embedding job is required for lexical search; semantic
search still needs READY embeddings, which V5 does not create or alter.

## Applying V4 (historical)

```powershell
docker compose up -d postgres redis
mvn -f .\backend\pom.xml spring-boot:run
```

On startup Flyway applies `V4` and logs:

```text
Migrating schema "public" to version "4 - create catalog embeddings"
Successfully applied 1 migration ...
```

Verify:

```powershell
docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select installed_rank, version, description, success from flyway_schema_history order by installed_rank"

docker exec recosphere-postgres psql -U recosphere -d recosphere -c `
  "select column_name, data_type, udt_name from information_schema.columns where table_name='catalog_item_embeddings' order by ordinal_position"
```

V4 preserves `V1`-`V3` and all catalog rows. It only adds a table and indexes.

## Changing embedding models

Model identity is part of the unique key: `(catalog_item_id, model,
model_version)`. When you adopt a new model or version:

1. Confirm model storage still resolves to `E:\RecoSphereAI\models`.
2. Pull only the approved model.
3. Update `EMBEDDING_MODEL`, `EMBEDDING_MODEL_VERSION`, and
   `EMBEDDING_DIMENSIONS`.
4. Run the embedding job. It writes new rows for the new identity; old rows are
   retained.
5. Do not delete old rows until the new model is verified and retention is
   explicitly approved.

The table stores `dimensions` per row and enforces
`vector_dims(embedding) = dimensions`, so a new dimension does not require DDL.
It does require application configuration and re-embedding. Search filters on
the configured model/version/dimensions, so old rows are ignored rather than
mixed into results. Search (Phase 5) and recommendations (Phase 6) use exact
cosine retrieval; no similarity index exists yet. Adding HNSW/IVFFlat later
requires a forward migration, a fixed indexed dimension, and a measured
recall/latency decision.

## Changing the embedding input

Changing `EmbeddingInputBuilder` changes content hashes, so the next normal run
re-embeds affected items. This is expected. Do not alter the builder and the
stored hash convention independently.

## Backups

Before a destructive or high-risk migration in **development**, take an explicit
`pg_dump` to `infrastructure/data` (gitignored) and confirm it restores into a
separate database. Do not run `docker compose down -v`, `docker system prune`, or
volume deletion without explicit approval.

For the **deployment**, use the Phase 10 scripts:

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\backup.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\restore-rehearsal.ps1
```

The dump is verified by SHA-256 and restored into a disposable database; the live
database is never overwritten. There is still no PITR, off-host copy, encryption
at rest, or automated schedule. Do not treat a same-host dump as disaster
recovery.

