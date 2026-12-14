package com.recosherai.catalog.api;

import java.util.Set;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CatalogItemRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotNull UUID categoryId,
        @Min(1800) @Max(2200) Integer releaseYear,
        Boolean active,
        @Size(max = 20) Set<@NotBlank @Size(max = 50) String> tags) {
}
