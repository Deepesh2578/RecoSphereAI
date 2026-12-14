package com.recosherai.identity.persistence;

import java.util.UUID;

/**
 * A positive explicit-feedback seed. {@code liked} and {@code saved} are kept
 * separate so collaborative weighting can distinguish a LIKE from a
 * saved-only item.
 */
public record PositiveSeed(UUID itemId, boolean liked, boolean saved) {
}
