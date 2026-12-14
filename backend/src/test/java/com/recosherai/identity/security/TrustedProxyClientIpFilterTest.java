package com.recosherai.identity.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TrustedProxyClientIpFilterTest {

    @Test
    void usesForwardedAddressFromATrustedProxy() throws Exception {
        assertEquals("203.0.113.9", resolved("10.1.2.3", "203.0.113.9"));
    }

    @Test
    void ignoresForwardedAddressFromAnUntrustedPeer() throws Exception {
        assertNull(resolved("192.0.2.50", "203.0.113.9"));
    }

    @Test
    void ignoresMalformedForwardedValues() throws Exception {
        assertNull(resolved("10.1.2.3", "not-an-ip"));
        assertNull(resolved("10.1.2.3", "203.0.113.9:443"));
        assertNull(resolved("10.1.2.3", "203.0.113.9<script>"));
    }

    @Test
    void usesTheLastHopWhenSeveralAddressesArePresent() throws Exception {
        assertEquals("198.51.100.7", resolved("10.1.2.3", "203.0.113.9, 198.51.100.7"));
    }

    @Test
    void leavesTheSocketPeerWhenNoProxyIsConfigured() throws Exception {
        assertNull(resolved(List.of(), "10.1.2.3", "203.0.113.9"));
    }

    @Test
    void ignoresHeadersWhenTheTrustedProxySendsNone() throws Exception {
        assertNull(resolved("10.1.2.3", null));
    }

    private static String resolved(String peer, String forwardedFor) throws Exception {
        return resolved(List.of("10.0.0.0/8"), peer, forwardedFor);
    }

    private static String resolved(List<String> trusted, String peer, String forwardedFor)
            throws Exception {
        TrustedProxyClientIpFilter filter = new TrustedProxyClientIpFilter(trusted);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/system/info");
        request.setRemoteAddr(peer);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        AtomicReference<String> observed = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> observed.set(req.getRemoteAddr()));
        return observed.get().equals(peer) ? null : observed.get();
    }
}
