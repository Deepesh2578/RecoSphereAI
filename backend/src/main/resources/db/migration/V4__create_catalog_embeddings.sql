-- Phase 4: catalog embeddings.
-- Forward-only migration. V1-V3 are untouched.
-- No similarity index is created in this phase; semantic search is out of scope.

CREATE TABLE catalog_item_embeddings (
    id               uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    catalog_item_id  uuid         NOT NULL,
    model            varchar(120) NOT NULL,
    model_version    varchar(60)  NOT NULL,
    dimensions       integer      NOT NULL,
    content_hash     varchar(64),
    embedding        vector,
    status           varchar(16)  NOT NULL,
    failure_reason   varchar(500),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_catalog_item_embeddings_item
        FOREIGN KEY (catalog_item_id) REFERENCES catalog_items (id) ON DELETE CASCADE,
    CONSTRAINT uq_catalog_item_embeddings_model
        UNIQUE (catalog_item_id, model, model_version),
    CONSTRAINT ck_catalog_item_embeddings_status
        CHECK (status IN ('READY', 'FAILED')),
    CONSTRAINT ck_catalog_item_embeddings_dimensions
        CHECK (dimensions > 0),
    CONSTRAINT ck_catalog_item_embeddings_shape
        CHECK (
            (status = 'READY'
                AND content_hash ~ '^[0-9a-f]{64}$'
                AND embedding IS NOT NULL
                AND failure_reason IS NULL
                AND vector_dims(embedding) = dimensions)
            OR
            (status = 'FAILED'
                AND content_hash IS NULL
                AND embedding IS NULL
                AND failure_reason IS NOT NULL)
        )
);

CREATE INDEX idx_catalog_item_embeddings_status
    ON catalog_item_embeddings (status);

CREATE INDEX idx_catalog_item_embeddings_model
    ON catalog_item_embeddings (model, model_version);

COMMENT ON TABLE catalog_item_embeddings IS
    'One embedding row per catalog item, model, and model version. A failed generation never replaces a READY vector.';
COMMENT ON COLUMN catalog_item_embeddings.content_hash IS
    'SHA-256 of the normalized embedding input, used for change detection and safe reruns.';
COMMENT ON COLUMN catalog_item_embeddings.embedding IS
    'pgvector column with no fixed dimension; ck_catalog_item_embeddings_shape enforces vector_dims = dimensions.';
