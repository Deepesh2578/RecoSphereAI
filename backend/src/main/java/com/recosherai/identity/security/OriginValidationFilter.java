package com.recosherai.identity.security;

import java.io.IOException;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rejects state-changing requests whose browser origin is not explicitly
 * allowed. This complements CSRF tokens: token checks prove possession, origin
 * checks prove the request came from a page we serve.
 *
 * <p>When no allow-list is configured (development), the filter is inert. In a
 * deployment the startup validator requires a non-empty HTTPS allow-list.</p>
 */
public final class OriginValidationFilter extends OncePerRequestFilter {

    private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final Set<String> allowedOrigins;
    private final SecurityErrorWriter errorWriter;

    public OriginValidationFilter(Collection<String> allowedOrigins, SecurityErrorWriter errorWriter) {
        this.allowedOrigins = OriginPolicy.parseAllowed(allowedOrigins);
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        return allowedOrigins.isEmpty()
                || method == null
                || !UNSAFE_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String candidate = request.getHeader("Origin");
        if (candidate == null || candidate.isBlank()) {
            candidate = OriginPolicy.fromReferer(request.getHeader("Referer"));
        }
        if (candidate == null || candidate.isBlank()) {
            errorWriter.write(request, response, 403, "Origin header is required");
            return;
        }

        String normalized = OriginPolicy.normalize(candidate);
        if (normalized == null || !allowedOrigins.contains(normalized)) {
            errorWriter.write(request, response, 403, "Origin is not allowed");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
