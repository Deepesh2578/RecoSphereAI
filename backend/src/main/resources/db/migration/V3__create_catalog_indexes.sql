-- Phase 3: catalog query indexes.

CREATE INDEX idx_catalog_items_category_id
    ON catalog_items (category_id);

CREATE INDEX idx_catalog_items_active_created_at
    ON catalog_items (active, created_at DESC);

CREATE INDEX idx_catalog_items_release_year
    ON catalog_items (release_year);

CREATE INDEX idx_catalog_items_lower_title
    ON catalog_items (lower(title));

CREATE INDEX idx_catalog_item_tags_tag
    ON catalog_item_tags (tag);
