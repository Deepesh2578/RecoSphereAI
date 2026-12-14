package com.recosherai.identity.api;

import java.util.UUID;

import com.recosherai.identity.security.AppUserPrincipal;

public record CurrentUserResponse(UUID id, String username, String role) {

    public static CurrentUserResponse from(AppUserPrincipal principal) {
        return new CurrentUserResponse(
                principal.id(), principal.username(), principal.role().name());
    }
}
