package com.codereview.backend.auth;

import com.codereview.backend.github.GithubUserClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.web.client.RestClient;

/** Sign-in with GitHub. Active only when the GitHub App's client ID and secret are configured. */
@Configuration
@Conditional(GithubLoginConfig.Configured.class)
public class GithubLoginConfig {

    static final String REGISTRATION_ID = "github";
    public static final String LOGIN_PATH = "/api/v1/auth/login";
    public static final String CALLBACK_PATH = "/api/v1/auth/callback";

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(GithubLoginProperties properties,
            @Value("${app.base-url}") String baseUrl) {
        ClientRegistration github = CommonOAuth2Provider.GITHUB.getBuilder(REGISTRATION_ID)
            .clientId(properties.clientId().trim())
            .clientSecret(properties.clientSecret().trim())
            // From configuration rather than the Host header, which a caller can choose.
            .redirectUri(baseUrl + CALLBACK_PATH + "/{registrationId}")
            .authorizationUri(properties.webUrl() + "/login/oauth/authorize")
            .tokenUri(properties.webUrl() + "/login/oauth/access_token")
            .userInfoUri(properties.apiUrl() + "/user")
            .build();
        return new InMemoryClientRegistrationRepository(github);
    }

    /** Keeps tokens in the server-side session, so they disappear at sign-out. */
    @Bean
    OAuth2AuthorizedClientRepository authorizedClientRepository() {
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientRepository clients) {
        DefaultOAuth2AuthorizedClientManager manager = new DefaultOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(
            OAuth2AuthorizedClientProviderBuilder.builder().authorizationCode().refreshToken().build());
        return manager;
    }

    @Bean
    GithubUserClient githubUserClient(RestClient.Builder builder, GithubLoginProperties properties) {
        return new GithubUserClient(builder, properties.apiUrl());
    }

    static class Configured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return hasText(context, "app.github.login.client-id") && hasText(context, "app.github.login.client-secret");
        }

        private static boolean hasText(ConditionContext context, String property) {
            String value = context.getEnvironment().getProperty(property);
            return value != null && !value.isBlank();
        }
    }
}
