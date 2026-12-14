-- Phase 3: enable pgvector.
-- The pgvector/pgvector image ships the extension; availability is verified
-- by an integration test that queries pg_extension.
CREATE EXTENSION IF NOT EXISTS vector;
