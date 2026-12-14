package com.recosherai.catalog.service;

import java.util.UUID;

public class CatalogNotFoundException extends RuntimeException {

    public CatalogNotFoundException(String message) {
        super(message);
    }

    public static CatalogNotFoundException item(UUID id) {
        return new CatalogNotFoundException("Catalog item not found: " + id);
    }

    public static CatalogNotFoundException category(UUID id) {
        return new CatalogNotFoundException("Category not found: " + id);
    }
}
