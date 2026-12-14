package com.recosherai.catalog.api;

import java.util.UUID;

public record CategoryResponse(
        UUID id,
        String slug,
        String name,
        String description) {
}
