package com.recosherai.identity.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OriginPolicyTest {

    @Test
    void normalizesSchemesHostsAndDefaultPorts() {
        assertEquals("https://localhost:8443", OriginPolicy.normalize("HTTPS://LOCALHOST:8443/"));
        assertEquals("https://example.test", OriginPolicy.normalize("https://example.test:443"));
        assertEquals("http://example.test:8080", OriginPolicy.normalize("http://example.test:8080"));
    }

    @Test
    void rejectsPathsQueriesUserInfoAndNonHttpSchemes() {
        assertNull(OriginPolicy.normalize("https://example.test/app"));
        assertNull(OriginPolicy.normalize("https://example.test?x=1"));
        assertNull(OriginPolicy.normalize("https://user@example.test"));
        assertNull(OriginPolicy.normalize("ftp://example.test"));
        assertNull(OriginPolicy.normalize("null"));
        assertNull(OriginPolicy.normalize("not an origin"));
        assertNull(OriginPolicy.normalize("https://example.test/#fragment"));
    }

    @Test
    void extractsOriginFromReferer() {
        assertEquals("https://localhost:8443",
                OriginPolicy.fromReferer("https://localhost:8443/profile?tab=1"));
        assertNull(OriginPolicy.fromReferer("not a url"));
        assertNull(OriginPolicy.fromReferer(null));
    }

    @Test
    void parsesCommaSeparatedAllowListsAndRejectsInvalidEntries() {
        Set<String> allowed = OriginPolicy.parseAllowed(
                List.of("https://localhost:8443, https://127.0.0.1:8443"));
        assertEquals(Set.of("https://localhost:8443", "https://127.0.0.1:8443"), allowed);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> OriginPolicy.parseAllowed(List.of("https://example.test/path")));
    }
}
