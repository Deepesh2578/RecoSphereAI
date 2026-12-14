package com.recosherai.identity.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

class OriginValidationFilterTest {

    private final SecurityErrorWriter errorWriter =
            new SecurityErrorWriter(JsonMapper.builder().build());

    @Test
    void allowsAnExactConfiguredOrigin() throws Exception {
        assertAllowed(request("POST", "https://localhost:8443", null));
    }

    @Test
    void allowsAValidRefererWhenOriginIsMissing() throws Exception {
        assertAllowed(requestWithReferer("POST",
                "https://localhost:8443/profile"));
    }

    @Test
    void rejectsMissingOriginAndReferer() throws Exception {
        MockHttpServletResponse response = run(request("POST", null, null));
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("Origin header is required"));
    }

    @Test
    void rejectsMalformedOrigin() throws Exception {
        MockHttpServletResponse response = run(request("POST", "not an origin", null));
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("Origin is not allowed"));
    }

    @Test
    void rejectsUnexpectedOrigin() throws Exception {
        MockHttpServletResponse response = run(request("POST", "https://evil.test", null));
        assertEquals(403, response.getStatus());
    }

    @Test
    void ignoresSafeMethods() throws Exception {
        assertAllowed(request("GET", null, null));
    }

    @Test
    void isInertWhenNoAllowListIsConfigured() throws Exception {
        OriginValidationFilter filter = new OriginValidationFilter(List.of(), errorWriter);
        AtomicBoolean invoked = new AtomicBoolean(false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("POST", "https://evil.test", null), response,
                (req, res) -> invoked.set(true));
        assertTrue(invoked.get());
    }

    private void assertAllowed(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = run(request);
        assertEquals(200, response.getStatus());
    }

    private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
        OriginValidationFilter filter = new OriginValidationFilter(
                List.of("https://localhost:8443"), errorWriter);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> invoked.set(true));
        if (invoked.get()) {
            response.setStatus(200);
        } else {
            assertFalse(response.getContentAsString().isEmpty());
        }
        return response;
    }

    private static MockHttpServletRequest request(String method, String origin, String referer) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/test");
        request.setRequestURI("/api/v1/test");
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (referer != null) {
            request.addHeader("Referer", referer);
        }
        return request;
    }

    private static MockHttpServletRequest requestWithReferer(String method, String referer) {
        return request(method, null, referer);
    }
}
