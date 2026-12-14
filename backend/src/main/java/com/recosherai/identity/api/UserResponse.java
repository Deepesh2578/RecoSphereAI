package com.recosherai.identity.api;

import java.time.Instant;
import java.util.UUID;

import com.recosherai.identity.domain.AppUser;

public record UserResponse(
        UUID id,
        String username,
        String role,
        Instant createdAt) {

    public static UserResponse from(AppUser user) {
        return new UserResponse(
                user.id(), user.username(), user.role().name(), user.createdAt());
    }
}
