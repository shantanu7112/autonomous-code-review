package com.codereview.backend.testutil;

import static org.mockito.Mockito.mock;

import com.codereview.backend.github.GithubInstallationRepository;
import com.codereview.backend.github.GithubRepositoryRepository;
import com.codereview.backend.github.PullRequestFileRepository;
import com.codereview.backend.github.PullRequestRepository;
import com.codereview.backend.github.WebhookDeliveryRepository;
import com.codereview.backend.review.ReviewSessionRepository;
import com.codereview.backend.user.UserRepository;
import java.util.List;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;

/** Stands in for the JPA repositories in tests that start the application without a database. */
public class MockRepositories implements ApplicationContextInitializer<GenericApplicationContext> {

    @Override
    public void initialize(GenericApplicationContext context) {
        List.of(WebhookDeliveryRepository.class, GithubInstallationRepository.class, GithubRepositoryRepository.class,
            PullRequestRepository.class, PullRequestFileRepository.class, ReviewSessionRepository.class,
            UserRepository.class).forEach(type -> register(context, type));
    }

    private static <T> void register(GenericApplicationContext context, Class<T> type) {
        context.registerBean(type, () -> mock(type));
    }
}
