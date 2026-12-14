package com.recosherai.catalog.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.recosherai.catalog.service.CatalogService;

import jakarta.validation.Valid;

/**
 * Catalog administration.
 *
 * <p>These endpoints require an authenticated ADMIN session (Phase 7) and are
 * also protected by method security as defense in depth. The server still binds
 * to loopback by default.
 */
@RestController
@RequestMapping("/api/v1/admin/catalog")
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminCatalogController {

    private final CatalogService catalogService;

    public AdminCatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogItemDetail create(@Valid @RequestBody CatalogItemRequest request) {
        return catalogService.create(request);
    }

    @PutMapping("/{id}")
    public CatalogItemDetail update(
            @PathVariable UUID id,
            @Valid @RequestBody CatalogItemRequest request) {
        return catalogService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        catalogService.deactivate(id);
    }
}
