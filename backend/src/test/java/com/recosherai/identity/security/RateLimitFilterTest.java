package com.recosherai.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.recosherai.identity.config.SecurityProperties;

import tools.jackson.databind.json.JsonMapper;

class RateLimitFilterTest {

    private final SecurityProperties properties = new SecurityProperties(
            12, 2, 1, Duration.ofSeconds(30), 1000, null, null);

    private RateLimitFilter filter(int loginLimit) {
        SecurityProperties scoped = new SecurityProperties(
                12, loginLimit, 1, Duration.ofSeconds(30), 1000, null, null);
        return new RateLimitFilter(
                new RateLimitService(scoped, Clock.systemUTC()),
                new SecurityErrorWriter(JsonMapper.builder().build()),
                scoped);
    }

    @Test
    void blocksLoginAttemptsPastTheConfiguredLimit() throws Exception {
        RateLimitFilter filter = filter(2);

        assertThat(call(filter, "POST", "/api/v1/auth/login")).isTrue();
        assertThat(call(filter, "POST", "/api/v1/auth/login")).isTrue();

        MockHttpServletRequest request = request("POST", "/api/v1/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("30");
        assertThat(response.getContentAsString())
                .contains("\"status\":429")
                .contains("Too many authentication attempts")
                .doesNotContain("password");
    }

    @Test
    void onlyPostRequestsToTheAuthenticationEndpointsAreLimited() throws Exception {
        RateLimitFilter filter = filter(1);

        assertThat(call(filter, "GET", "/api/v1/auth/login")).isTrue();
        assertThat(call(filter, "GET", "/api/v1/auth/login")).isTrue();
        assertThat(call(filter, "POST", "/api/v1/catalog")).isTrue();

        assertThat(call(filter, "POST", "/api/v1/auth/login")).isTrue();
        assertThat(call(filter, "POST", "/api/v1/auth/login")).isFalse();
    }

    @Test
    void registrationUsesItsOwnStricterWindow() throws Exception {
        RateLimitFilter filter = filter(10);

        assertThat(call(filter, "POST", "/api/v1/auth/register")).isTrue();
        assertThat(call(filter, "POST", "/api/v1/auth/register")).isFalse();
        // The login window is independent of the registration window.
        assertThat(call(filter, "POST", "/api/v1/auth/login")).isTrue();
    }

    @Test
    void propertiesRejectUnsafeRateLimitConfiguration() {
        assertThat(properties.registrationRateLimit()).isEqualTo(1);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
                new SecurityProperties(12, 0, 1, Duration.ofSeconds(30), 1000, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
                new SecurityProperties(12, 1, 1, Duration.ZERO, 1000, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private boolean call(RateLimitFilter filter, String method, String path) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request(method, path), new MockHttpServletResponse(), chain);
        return chain.getRequest() != null;
    }

    private static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr("10.0.0.1");
        return request;
    }
}
