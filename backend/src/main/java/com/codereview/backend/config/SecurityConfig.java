package com.codereview.backend.config;

import com.codereview.backend.auth.GithubLoginConfig;
import com.codereview.backend.auth.GithubLoginHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    private static final String WEBHOOK_PATH = "/api/v1/webhooks/github";

    private final ObjectMapper objectMapper;

    public SecurityConfig(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, CorsConfigurationSource corsConfigurationSource,
            ObjectProvider<ClientRegistrationRepository> registrations,
            ObjectProvider<GithubLoginHandler> loginHandler) throws Exception {
        http
            .cors(c -> c.configurationSource(corsConfigurationSource))
            // The browser reads the token from a cookie and returns it in a header, which other sites cannot do.
            .csrf(c -> c
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(eagerCsrfToken())
                .ignoringRequestMatchers(WEBHOOK_PATH)) // called by GitHub and verified by signature instead
            // Otherwise every rejected anonymous request would create a session.
            .requestCache(c -> c.requestCache(new NullRequestCache()))
            .logout(l -> l
                .logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/problem+json");
                    String requestId = MDC.get(CorrelationIdFilter.MDC_KEY);
                    if (requestId == null) {
                        requestId = response.getHeader(CorrelationIdFilter.HEADER_NAME);
                    }
                    ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                        HttpStatus.UNAUTHORIZED, "Authentication credentials required");
                    problem.setTitle("Unauthorized");
                    if (requestId != null) {
                        problem.setProperty("requestId", requestId);
                    }
                    objectMapper.writeValue(response.getOutputStream(), problem);
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/problem+json");
                    String requestId = MDC.get(CorrelationIdFilter.MDC_KEY);
                    if (requestId == null) {
                        requestId = response.getHeader(CorrelationIdFilter.HEADER_NAME);
                    }
                    ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                        HttpStatus.FORBIDDEN, "Access denied");
                    problem.setTitle("Forbidden");
                    if (requestId != null) {
                        problem.setProperty("requestId", requestId);
                    }
                    objectMapper.writeValue(response.getOutputStream(), problem);
                }))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers("/api/v1/system/**").permitAll()
                .requestMatchers(WEBHOOK_PATH, "/api/v1/auth/session").permitAll()
                .anyRequest().authenticated());
        // Both are absent when sign-in is not configured, and in tests that load only part of the application.
        GithubLoginHandler handler = loginHandler.getIfAvailable();
        if (registrations.getIfAvailable() != null && handler != null) {
            http.oauth2Login(o -> o
                .loginPage("/") // turns off Spring's own login page
                .authorizationEndpoint(e -> e.baseUri(GithubLoginConfig.LOGIN_PATH))
                .redirectionEndpoint(e -> e.baseUri(GithubLoginConfig.CALLBACK_PATH + "/*"))
                .successHandler(handler)
                .failureHandler(handler));
        }
        return http.build();
    }

    /** Sends the cookie with every response, so that it is there before the first request that needs it. */
    private static CsrfTokenRequestAttributeHandler eagerCsrfToken() {
        CsrfTokenRequestAttributeHandler handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName(null);
        return handler;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins:http://localhost:3000}") String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id", "X-Hub-Signature-256", "X-GitHub-Event", "X-GitHub-Delivery"));
        config.setExposedHeaders(List.of("X-Request-Id"));
        // Never allow wildcard with credentials
        if (origins.contains("*")) {
            config.setAllowCredentials(false);
        } else {
            config.setAllowCredentials(true);
        }
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
