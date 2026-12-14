package com.recosherai.recommendation.service;

/**
 * Raised when recommendation generation cannot safely produce evidence, for
 * example when the configured text-preference embedding provider is
 * unavailable. The API maps this to 503 rather than returning fabricated
 * results.
 */
public class RecommendationUnavailableException extends RuntimeException {

    public RecommendationUnavailableException(String message) {
        super(message);
    }

    public RecommendationUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
