package com.recosherai.identity.security;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Canonical origin handling for CSRF defence-in-depth.
 *
 * <p>Only absolute {@code http}/{@code https} origins are accepted. Paths,
 * queries, fragments, user-info, and wildcards are rejected so an allow-list
 * entry can never silently match a broader URL than intended.</p>
 */
public final class OriginPolicy {

    private OriginPolicy() {
    }

    /** Returns the canonical origin for a value, or {@code null} when invalid. */
    public static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String candidate = value.trim();
        if (candidate.isEmpty() || candidate.length() > 2048) {
            return null;
        }
        try {
            URI uri = new URI(candidate);
            if (!uri.isAbsolute() || uri.isOpaque()) {
                return null;
            }
            String scheme = uri.getScheme();
            if (scheme == null) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return null;
            }
            if (uri.getRawUserInfo() != null || uri.getHost() == null) {
                return null;
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) {
                return null;
            }
            if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return null;
            }
            int port = uri.getPort();
            StringBuilder canonical = new StringBuilder(scheme)
                    .append("://")
                    .append(uri.getHost().toLowerCase(Locale.ROOT));
            if (port != -1 && !isDefaultPort(scheme, port)) {
                canonical.append(':').append(port);
            }
            return canonical.toString();
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    /** Extracts an origin from a Referer value, or {@code null} when unusable. */
    public static String fromReferer(String referer) {
        if (referer == null) {
            return null;
        }
        try {
            URI uri = new URI(referer.trim());
            if (!uri.isAbsolute() || uri.getHost() == null || uri.getScheme() == null) {
                return null;
            }
            StringBuilder origin = new StringBuilder(uri.getScheme())
                    .append("://")
                    .append(uri.getHost());
            if (uri.getPort() != -1) {
                origin.append(':').append(uri.getPort());
            }
            return normalize(origin.toString());
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    /**
     * Parses and canonicalises allow-list entries. Blank entries are ignored;
     * invalid entries raise a configuration error instead of being dropped.
     */
    public static Set<String> parseAllowed(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<String> allowed = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            for (String part : value.split(",")) {
                if (part.isBlank()) {
                    continue;
                }
                String normalized = normalize(part);
                if (normalized == null) {
                    throw new IllegalArgumentException(
                            "recosphere.web-security.allowed-origins contains an invalid origin");
                }
                allowed.add(normalized);
            }
        }
        return Set.copyOf(allowed);
    }

    /** Returns the non-blank values of a comma-separated configuration list. */
    public static List<String> split(String configured) {
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return List.of(configured.split(",")).stream()
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .toList();
    }

    private static boolean isDefaultPort(String scheme, int port) {
        return ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);
    }
}
