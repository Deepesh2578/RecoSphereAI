package com.recosherai.identity.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import com.recosherai.identity.security.OriginValidationFilter;
import com.recosherai.identity.security.SecurityErrorWriter;
import com.recosherai.identity.security.TrustedProxyClientIpFilter;

import jakarta.servlet.DispatcherType;

/**
 * Registers request-boundary filters outside the security chain so the client
 * address is resolved before rate limiting and origin checks run before CSRF.
 */
@Configuration
public class WebBoundaryConfiguration {

    @Bean
    public FilterRegistrationBean<TrustedProxyClientIpFilter> trustedProxyClientIpFilter(
            WebSecurityProperties properties) {
        FilterRegistrationBean<TrustedProxyClientIpFilter> registration = new FilterRegistrationBean<>(
                new TrustedProxyClientIpFilter(properties.trustedProxies()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<OriginValidationFilter> originValidationFilter(
            WebSecurityProperties properties, SecurityErrorWriter errorWriter) {
        FilterRegistrationBean<OriginValidationFilter> registration = new FilterRegistrationBean<>(
                new OriginValidationFilter(properties.allowedOrigins(), errorWriter));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC);
        return registration;
    }
}
