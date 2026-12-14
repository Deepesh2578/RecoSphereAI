package com.recosherai.identity.config;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

import com.recosherai.identity.security.JsonAccessDeniedHandler;
import com.recosherai.identity.security.JsonAuthenticationEntryPoint;
import com.recosherai.identity.security.JsonAuthenticationFailureHandler;
import com.recosherai.identity.security.JsonAuthenticationSuccessHandler;
import com.recosherai.identity.security.JsonLogoutSuccessHandler;
import com.recosherai.identity.security.RateLimitFilter;
import com.recosherai.identity.security.RateLimitService;
import com.recosherai.identity.security.SecurityErrorWriter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfiguration {

    public static final String LOGIN_PATH = "/api/v1/auth/login";
    public static final String LOGOUT_PATH = "/api/v1/auth/logout";

    @Bean
    public PasswordEncoder passwordEncoder(SecurityProperties properties) {
        return new BCryptPasswordEncoder(properties.bcryptStrength());
    }

    @Bean
    public AuthenticationManager authenticationManager(
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JsonAuthenticationEntryPoint authenticationEntryPoint,
            JsonAccessDeniedHandler accessDeniedHandler,
            JsonAuthenticationSuccessHandler authenticationSuccessHandler,
            JsonAuthenticationFailureHandler authenticationFailureHandler,
            JsonLogoutSuccessHandler logoutSuccessHandler,
            RateLimitService rateLimitService,
            SecurityErrorWriter securityErrorWriter,
            SecurityProperties securityProperties,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookies,
            @Value("${server.servlet.session.cookie.same-site:lax}") String sameSite) throws Exception {

        RateLimitFilter rateLimitFilter = new RateLimitFilter(
                rateLimitService, securityErrorWriter, securityProperties);
        http
                .csrf(csrf -> {
                    // Keep Spring Security's SPA request handler, but replace the
                    // repository so the CSRF cookie follows the session cookie's
                    // Secure/SameSite policy in deployment.
                    csrf.spa();
                    CookieCsrfTokenRepository repository =
                            CookieCsrfTokenRepository.withHttpOnlyFalse();
                    repository.setCookieCustomizer(cookie -> cookie
                            .secure(secureCookies)
                            .sameSite(sameSite)
                            .path("/"));
                    csrf.csrfTokenRepository(repository);
                })
                .headers(headers -> headers.frameOptions(frame -> frame.deny()))
                .sessionManagement(session -> session
                        .sessionFixation(fixation -> fixation.changeSessionId()))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                        .requestMatchers(
                                "/api/v1/auth/register",
                                "/api/v1/auth/login",
                                "/api/v1/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/catalog/**",
                                "/api/v1/search/**",
                                "/api/v1/recommendations/**",
                                "/api/v1/system/info").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/recommendations").permitAll()
                        .requestMatchers("/api/v1/users/me/**").authenticated()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .formLogin(form -> form
                        .loginProcessingUrl(LOGIN_PATH)
                        .successHandler(authenticationSuccessHandler)
                        .failureHandler(authenticationFailureHandler))
                .logout(logout -> logout
                        .logoutUrl(LOGOUT_PATH)
                        .logoutSuccessHandler(logoutSuccessHandler)
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID"))
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
