package com.recosherai.search.service;

/**
 * Raised when a required search dependency (query embedding provider or
 * PostgreSQL retrieval) cannot serve the request. The API maps this to a
 * structured 503 instead of returning an empty or fabricated result set.
 */
public class SearchUnavailableException extends RuntimeException {

    public SearchUnavailableException(String message) {
        super(message);
    }

    public SearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
