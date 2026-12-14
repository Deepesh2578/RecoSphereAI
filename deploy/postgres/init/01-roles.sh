#!/bin/bash
# ---------------------------------------------------------------------------
# RecoSphereAI deployment database bootstrap (runs once on an empty volume).
#
# Creates two least-privilege roles:
#   recosphere_owner - owns the schema and runs Flyway migrations
#   recosphere_app   - runtime DML only; no SUPERUSER/CREATEDB/CREATEROLE
#
# The vector extension is created here as the cluster superuser because the
# extension is not trusted; V1's IF NOT EXISTS then succeeds as the owner.
# Passwords arrive through container environment variables and psql \getenv,
# never through command-line arguments.
# ---------------------------------------------------------------------------
set -euo pipefail

: "${DB_OWNER_PASSWORD:?DB_OWNER_PASSWORD is required}"
: "${DB_APP_PASSWORD:?DB_APP_PASSWORD is required}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
\getenv owner_password DB_OWNER_PASSWORD
\getenv app_password DB_APP_PASSWORD
\getenv database_name POSTGRES_DB

CREATE EXTENSION IF NOT EXISTS vector;

CREATE ROLE recosphere_owner LOGIN PASSWORD :'owner_password'
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE recosphere_app LOGIN PASSWORD :'app_password'
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

ALTER DATABASE :"database_name" OWNER TO recosphere_owner;
ALTER SCHEMA public OWNER TO recosphere_owner;

REVOKE ALL ON DATABASE :"database_name" FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

GRANT CONNECT ON DATABASE :"database_name" TO recosphere_app;
GRANT USAGE ON SCHEMA public TO recosphere_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO recosphere_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO recosphere_app;

ALTER DEFAULT PRIVILEGES FOR ROLE recosphere_owner IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO recosphere_app;
ALTER DEFAULT PRIVILEGES FOR ROLE recosphere_owner IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO recosphere_app;
SQL
