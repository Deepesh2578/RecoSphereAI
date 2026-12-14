# ADR 0002: Catalog persistence decisions

- **Date:** 2026-12-13
- **Status:** Accepted for Phase 3
- **Context:** The catalog is the first persistent feature. Schema, deletion,
  seed data, ports, and Redis persistence needed explicit decisions.

## Decisions

### 1. Flyway owns the schema; Hibernate validates

Versioned migrations under `db/migration` create the schema. Hibernate runs
with `ddl-auto: validate`. Schema drift fails startup rather than being silently
rewritten.

### 2. Soft delete for catalog items

`DELETE /api/v1/admin/catalog/{id}` sets `active = false`; the row is retained.
Later phases will attach interactions and recommendations to item IDs, and
historical references must not disappear. Hard delete is not exposed.

### 3. Demo seed is separate from migrations and benchmark data

The deterministic demo seed is a repeatable migration in `db/seed`, enabled only
through the local `FLYWAY_LOCATIONS` default. It uses fixed UUIDs and conflict
handling for idempotency. MovieLens is not downloaded and would be treated as
movie-domain benchmark data, not as seed content.

### 4. PostgreSQL on host port 5433

Port 5432 is already occupied by another local project's PostgreSQL process.
RecoSphere publishes `127.0.0.1:5433` instead of stopping or reconfiguring the
existing service.

### 5. Redis is ephemeral in Phase 3

Redis has a pinned image and health check but no volume, AOF, or RDB snapshot.
No Phase 3 feature uses it. Persisting a future cache without a measured need
would create avoidable E: writes. Revisit when a phase actually caches data.

### 6. Backend binds to loopback

Because admin endpoints are unauthenticated until Phase 6, the backend defaults
to `127.0.0.1`. This is defense in depth, not a substitute for authentication.

### 7. Application timezone is UTC

PostgreSQL rejected this host's legacy `Asia/Calcutta` JDBC timezone alias.
The application sets its default timezone to UTC at startup, Hibernate uses UTC
for JDBC timestamps, and Surefire runs with `-Duser.timezone=UTC`. No global
Windows setting is modified.

## Consequences

- Deactivated items still count in unfiltered listings unless `active` is used.
  The catalog browser currently shows the inactive marker; later UX will choose
  a default filter.
- Versioned migrations are forward-only. Backups are required before destructive
  maintenance.
- Seed exclusion is an environment setting, not a code branch.
- Adding Redis persistence later requires a new storage review and approval.
