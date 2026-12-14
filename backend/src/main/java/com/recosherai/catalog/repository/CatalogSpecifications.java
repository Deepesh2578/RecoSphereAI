package com.recosherai.catalog.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.recosherai.catalog.domain.CatalogItem;

import jakarta.persistence.criteria.Predicate;

public final class CatalogSpecifications {

    private CatalogSpecifications() {
    }

    public static Specification<CatalogItem> filtered(
            String query, String categorySlug, String tag, Boolean active) {

        return (root, criteriaQuery, builder) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (active != null) {
                predicates.add(builder.equal(root.get("active"), active));
            }

            if (categorySlug != null && !categorySlug.isBlank()) {
                predicates.add(builder.equal(
                        root.get("category").get("slug"),
                        categorySlug.trim().toLowerCase(Locale.ROOT)));
            }

            if (tag != null && !tag.isBlank()) {
                predicates.add(builder.isMember(
                        tag.trim().toLowerCase(Locale.ROOT),
                        root.get("tags")));
            }

            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(builder.like(builder.lower(root.get("title")), pattern));
            }

            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
