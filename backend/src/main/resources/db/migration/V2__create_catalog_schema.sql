-- Phase 3: catalog foundation.
-- No embeddings or recommendation tables at this phase.

CREATE TABLE categories (
    id          uuid         PRIMARY KEY,
    slug        varchar(80)  NOT NULL,
    name        varchar(120) NOT NULL,
    description text,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_categories_slug UNIQUE (slug),
    CONSTRAINT ck_categories_slug_format
        CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT ck_categories_name_not_blank
        CHECK (length(btrim(name)) > 0)
);

CREATE TABLE catalog_items (
    id           uuid         PRIMARY KEY,
    title        varchar(200) NOT NULL,
    description  text,
    category_id  uuid         NOT NULL,
    release_year integer,
    active       boolean      NOT NULL DEFAULT true,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_catalog_items_category
        FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE RESTRICT,
    CONSTRAINT ck_catalog_items_title_not_blank
        CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_catalog_items_release_year
        CHECK (release_year IS NULL OR release_year BETWEEN 1800 AND 2200)
);

CREATE TABLE catalog_item_tags (
    catalog_item_id uuid        NOT NULL,
    tag             varchar(50) NOT NULL,
    PRIMARY KEY (catalog_item_id, tag),
    CONSTRAINT fk_catalog_item_tags_item
        FOREIGN KEY (catalog_item_id) REFERENCES catalog_items (id) ON DELETE CASCADE,
    CONSTRAINT ck_catalog_item_tags_tag_not_blank
        CHECK (length(btrim(tag)) > 0)
);
