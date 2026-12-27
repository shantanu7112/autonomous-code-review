package com.codereview.backend.github;

import com.codereview.backend.review.ReviewSessionRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** Everything that calls GitHub. Active only when the GitHub App's ID and private key are configured. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(GithubAppProperties.class)
@Conditional(GithubAppConfig.Configured.class)
public class GithubAppConfig {

    @Bean
    GithubClient githubClient(GithubAppProperties properties, RestClient.Builder builder) throws IOException {
        Path key = Path.of(properties.privateKeyPath());
        if (!Files.isReadable(key)) {
            throw new IllegalStateException("GITHUB_APP_PRIVATE_KEY_PATH does not point to a readable file");
        }
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(5));
        http.setReadTimeout(Duration.ofSeconds(20));
        return new GithubClient(builder.baseUrl(properties.apiUrl()).requestFactory(http),
            new GithubAppJwt(properties.id().trim(), Files.readString(key)));
    }

    @Bean
    PullRequestFetcher pullRequestFetcher(GithubClient github, WebhookIntakeService intake,
            ReviewSessionRepository sessions, PullRequestRepository pullRequests, PullRequestFileRepository files,
            PlatformTransactionManager transactions) {
        return new PullRequestFetcher(github, intake, sessions, pullRequests, files,
            new TransactionTemplate(transactions));
    }

    @Bean
    GithubSync githubSync(GithubClient github, WebhookIntakeService intake, GithubInstallationRepository installations,
            PullRequestRepository pullRequests) {
        return new GithubSync(github, intake, installations, pullRequests);
    }

    static class Configured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return hasText(context, "app.github.app.id") && hasText(context, "app.github.app.private-key-path");
        }

        private static boolean hasText(ConditionContext context, String property) {
            String value = context.getEnvironment().getProperty(property);
            return value != null && !value.isBlank();
        }
    }
}
