package com.recosherai.identity.security;

import java.io.IOException;
import java.net.InetAddress;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Applies a strict trusted-proxy contract for client IP resolution.
 *
 * <p>Forwarded headers are never trusted from arbitrary clients. Only when the
 * socket peer matches a configured proxy CIDR is the <em>last</em> entry of
 * {@code X-Forwarded-For} considered, because that is the value appended by the
 * closest proxy. The supplied nginx configuration overwrites the header with
 * {@code $remote_addr} instead of appending, so exactly one address is expected.
 * Malformed values fall back to the socket peer.</p>
 */
public final class TrustedProxyClientIpFilter extends OncePerRequestFilter {

    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]+$");
    private static final int MAX_FORWARDED_LENGTH = 255;

    private final List<IpAddressMatcher> trustedProxies;

    public TrustedProxyClientIpFilter(Collection<String> trustedProxies) {
        this.trustedProxies = (trustedProxies == null ? List.<String>of() : trustedProxies).stream()
                .filter(value -> value != null && !value.isBlank())
                .map(value -> new IpAddressMatcher(value.trim()))
                .toList();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String socketPeer = request.getRemoteAddr();
        String client = resolveClient(socketPeer, request.getHeader("X-Forwarded-For"));
        if (client == null || client.equals(socketPeer)) {
            filterChain.doFilter(request, response);
            return;
        }

        HttpServletRequest wrapper = new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return client;
            }
        };
        filterChain.doFilter(wrapper, response);
    }

    private String resolveClient(String socketPeer, String forwardedFor) {
        if (socketPeer == null || !isTrusted(socketPeer)) {
            return null;
        }
        if (forwardedFor == null || forwardedFor.isBlank()
                || forwardedFor.length() > MAX_FORWARDED_LENGTH) {
            return null;
        }
        String[] parts = forwardedFor.split(",");
        String candidate = parts[parts.length - 1].trim();
        if (candidate.isEmpty() || !IP_LITERAL.matcher(candidate).matches()) {
            return null;
        }
        try {
            return InetAddress.getByName(candidate).getHostAddress();
        } catch (IOException exception) {
            return null;
        }
    }

    private boolean isTrusted(String address) {
        for (IpAddressMatcher matcher : trustedProxies) {
            if (matcher.matches(address)) {
                return true;
            }
        }
        return false;
    }
}
