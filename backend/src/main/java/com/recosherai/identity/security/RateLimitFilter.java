package com.recosherai.identity.security;

import java.io.IOException;

import org.springframework.web.filter.OncePerRequestFilter;

import com.recosherai.identity.config.SecurityProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class RateLimitFilter extends OncePerRequestFilter {

    static final String LOGIN_PATH = "/api/v1/auth/login";
    static final String REGISTER_PATH = "/api/v1/auth/register";

    private final RateLimitService rateLimit;
    private final SecurityErrorWriter errorWriter;
    private final SecurityProperties properties;

    public RateLimitFilter(
            RateLimitService rateLimit,
            SecurityErrorWriter errorWriter,
            SecurityProperties properties) {
        this.rateLimit = rateLimit;
        this.errorWriter = errorWriter;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !"POST".equalsIgnoreCase(request.getMethod())
                || (!LOGIN_PATH.equals(path) && !REGISTER_PATH.equals(path));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        int limit = LOGIN_PATH.equals(path)
                ? properties.loginRateLimit()
                : properties.registrationRateLimit();
        String client = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String key = client + "|" + path;

        if (!rateLimit.tryAcquire(key, limit)) {
            response.setHeader("Retry-After", Long.toString(rateLimit.retryAfterSeconds()));
            errorWriter.write(
                    request,
                    response,
                    429,
                    "Too many authentication attempts. Try again later.");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
