package com.recosherai.identity.api;

import jakarta.validation.constraints.NotBlank;

/**
 * Account deletion requires the current password in addition to an
 * authenticated session and a valid CSRF token.
 */
public record AccountDeletionRequest(@NotBlank String password) {
}
