package com.recosherai.recommendation.api;

import java.util.UUID;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.recosherai.recommendation.service.RecommendationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;

/**
 * Read-only, local-development recommendation endpoints.
 *
 * <p>They remain unauthenticated and loopback-bound like the rest of this
 * build. Result counts are bounded, preferences are request-scoped, and no
 * vectors, embeddings, or internal metadata are returned.</p>
 */
@RestController
@RequestMapping("/api/v1/recommendations")
@Validated
public class RecommendationController {

    private final RecommendationService recommendationService;

    public RecommendationController(RecommendationService recommendationService) {
        this.recommendationService = recommendationService;
    }

    @GetMapping("/similar/{itemId}")
    public RecommendationResponse similar(
            @PathVariable UUID itemId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) @Min(1) Integer limit,
            @RequestParam(required = false) Boolean diversity) {
        return recommendationService.similar(itemId, category, limit, diversity);
    }

    @PostMapping
    public RecommendationResponse recommend(
            @Valid @RequestBody(required = false) RecommendationRequest request) {
        return recommendationService.recommend(request);
    }

    @GetMapping("/discover")
    public RecommendationResponse discover(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) @Min(1) Integer limit,
            @RequestParam(required = false) Boolean diversity) {
        return recommendationService.discovery(
                category,
                limit,
                diversity,
                false,
                new RecommendationApplied(
                        null, java.util.List.of(), java.util.List.of(),
                        java.util.List.of(), null, category, false, 0));
    }
}
