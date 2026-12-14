package com.recosherai.catalog.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.recosherai.catalog.domain.CatalogItem;

public interface CatalogItemRepository
        extends JpaRepository<CatalogItem, UUID>, JpaSpecificationExecutor<CatalogItem> {

    /**
     * Selects items that most need an embedding for the given model:
     * missing/failed first, then items changed after their last successful
     * embedding, then the oldest remaining rows.
     */
    @Query(value = """
            SELECT i.id
            FROM catalog_items i
            LEFT JOIN catalog_item_embeddings e
                ON e.catalog_item_id = i.id
               AND e.model = :model
               AND e.model_version = :modelVersion
            WHERE (:includeInactive = true OR i.active = true)
            ORDER BY
                CASE
                    WHEN e.status = 'READY' AND e.updated_at >= i.updated_at THEN 1
                    ELSE 0
                END,
                i.updated_at ASC,
                i.id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findEmbeddingCandidateIds(
            @Param("model") String model,
            @Param("modelVersion") String modelVersion,
            @Param("includeInactive") boolean includeInactive,
            @Param("limit") int limit);

    @EntityGraph(attributePaths = {"category", "tags"})
    @Query("SELECT i FROM CatalogItem i WHERE i.id IN :ids")
    List<CatalogItem> findAllWithDetailsByIdIn(@Param("ids") Collection<UUID> ids);
}
