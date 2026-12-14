-- Phase 8: index to support bounded item-item collaborative queries.
-- Forward-only. V1-V6 are untouched.
--
-- The collaborative query joins user_item_feedback to itself by user_id and
-- filters by catalog_item_id. The primary key (user_id, catalog_item_id)
-- supports the user side; this index supports the item side of that join.
-- It is additive and does not change existing rows, constraints, or data.

CREATE INDEX idx_user_item_feedback_item_user
    ON user_item_feedback (catalog_item_id, user_id);

COMMENT ON INDEX idx_user_item_feedback_item_user IS
    'Supports bounded item-item collaborative co-occurrence lookups. Explicit feedback only.';
