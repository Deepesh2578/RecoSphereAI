package com.recosherai.identity.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Minimal local account. Only a password hash is stored; no email or profile
 * information is collected in this phase.
 */
public record AppUser(
        UUID id,
        String username,
        String passwordHash,
        Role role,
        boolean enabled,
        Instant createdAt) {
}
