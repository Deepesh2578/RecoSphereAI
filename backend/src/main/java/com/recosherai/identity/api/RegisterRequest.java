package com.recosherai.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank
        @Pattern(
                regexp = "^[A-Za-z0-9_.-]{3,32}$",
                message = "must be 3-32 characters using letters, digits, dot, dash, or underscore")
        String username,
        @NotBlank
        @Size(min = 12, max = 64, message = "must be between 12 and 64 characters")
        String password) {
}
