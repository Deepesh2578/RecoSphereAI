-- Phase 7: secure identity, persisted explicit preferences, and feedback.
-- Forward-only migration. V1-V5 are untouched.
--
-- Design notes:
-- * One row per user. Usernames are unique case-insensitively.
-- * Only a BCrypt password hash is stored. There is no plaintext password column.
-- * Preference text is explicitly user-authored and stored only so the owner can
--   retrieve and reuse it. It is never written to application logs.
-- * Feedback is normalized to one row per (user, item). LIKE and DISLIKE are
--   mutually exclusive sentiments; SAVE is an independent flag. A dislike clears
--   the saved flag so "positive" and "negative" item preferences cannot conflict.
--   Saving a disliked item clears the dislike sentiment for the same reason.
-- * Deleting a user cascades only their preferences/feedback. Catalog items,
--   categories, and shared embeddings are never deleted.

CREATE TABLE users (
    id             uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    username       varchar(32)  NOT NULL,
    password_hash  varchar(255) NOT NULL,
    role           varchar(16)  NOT NULL DEFAULT 'USER',
    enabled        boolean      NOT NULL DEFAULT true,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_users_username_format
        CHECK (username ~ '^[A-Za-z0-9_.-]{3,32}$'),
    CONSTRAINT ck_users_password_hash_not_blank
        CHECK (length(btrim(password_hash)) > 0),
    CONSTRAINT ck_users_role
        CHECK (role IN ('USER', 'ADMIN'))
);

CREATE UNIQUE INDEX uq_users_username_lower
    ON users (lower(username));

CREATE TABLE user_preferences (
    user_id          uuid         PRIMARY KEY,
    text_preference  varchar(500),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_user_preferences_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_preferences_text_not_blank
        CHECK (text_preference IS NULL OR length(btrim(text_preference)) > 0)
);

CREATE TABLE user_preferred_categories (
    user_id      uuid         NOT NULL,
    category_id  uuid         NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, category_id),
    CONSTRAINT fk_user_preferred_categories_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_preferred_categories_category
        FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE CASCADE
);

CREATE INDEX idx_user_preferred_categories_category
    ON user_preferred_categories (category_id);

CREATE TABLE user_item_feedback (
    user_id          uuid         NOT NULL,
    catalog_item_id  uuid         NOT NULL,
    sentiment        varchar(8),
    saved            boolean      NOT NULL DEFAULT false,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, catalog_item_id),
    CONSTRAINT fk_user_item_feedback_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_item_feedback_item
        FOREIGN KEY (catalog_item_id) REFERENCES catalog_items (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_item_feedback_sentiment
        CHECK (sentiment IS NULL OR sentiment IN ('LIKE', 'DISLIKE')),
    CONSTRAINT ck_user_item_feedback_not_empty
        CHECK (sentiment IS NOT NULL OR saved)
);

CREATE INDEX idx_user_item_feedback_item
    ON user_item_feedback (catalog_item_id);

CREATE INDEX idx_user_item_feedback_user_updated
    ON user_item_feedback (user_id, updated_at DESC);

COMMENT ON TABLE users IS
    'Local accounts. Only a BCrypt password hash is stored; no profile PII is collected.';
COMMENT ON COLUMN users.password_hash IS
    'Adaptive BCrypt hash. Plaintext passwords are never persisted or logged.';
COMMENT ON COLUMN user_preferences.text_preference IS
    'Optional user-authored text used to derive the owner''s recommendations. Stored for retrieval; never logged.';
COMMENT ON TABLE user_item_feedback IS
    'Explicit feedback only. LIKE/DISLIKE are mutually exclusive; SAVE is independent. No implicit view/click tracking.';
