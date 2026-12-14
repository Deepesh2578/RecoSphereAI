-- Phase 5: PostgreSQL full-text search support for hybrid catalog search.
-- Forward-only migration. V1-V4 are untouched.
--
-- The generated vector covers the item's own title and description. Category
-- and tag terms are evaluated at query time because they live in related tables;
-- duplicating them into catalog_items would create a second source of truth.

ALTER TABLE catalog_items
    ADD COLUMN search_vector tsvector
    GENERATED ALWAYS AS (
        setweight(to_tsvector('english', coalesce(title::text, '')), 'A')
        ||
        setweight(to_tsvector('english', coalesce(description, '')), 'B')
    ) STORED;

CREATE INDEX idx_catalog_items_search_vector
    ON catalog_items USING GIN (search_vector);

COMMENT ON COLUMN catalog_items.search_vector IS
    'Generated English full-text vector: title weight A, description weight B. Category and tags are matched at query time.';
