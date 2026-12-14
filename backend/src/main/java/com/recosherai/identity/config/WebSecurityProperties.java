package com.recosherai.identity.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Browser-origin and trusted-proxy boundaries. Both lists are empty in local
 * development and are mandatory (and validated) when the {@code deploy} profile
 * is active.
 */
@ConfigurationProperties(prefix = "recosphere.web-security")
public record WebSecurityProperties(List<String> allowedOrigins, List<String> trustedProxies) {

    public WebSecurityProperties {
        allowedOrigins = clean(allowedOrigins);
        trustedProxies = clean(trustedProxies);
    }

    private static List<String> clean(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .flatMap(value -> List.of(value.split(",")).stream())
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }
}
