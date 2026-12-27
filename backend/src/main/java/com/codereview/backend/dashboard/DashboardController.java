package com.codereview.backend.dashboard;

import com.codereview.backend.auth.RepositoryAccess;
import com.codereview.backend.github.GithubRepositoryRepository;
import com.codereview.backend.github.PullRequestFileRepository;
import com.codereview.backend.github.PullRequestRepository;
import com.codereview.backend.github.PullRequestState;
import com.codereview.backend.review.ReviewSessionRepository;
import com.codereview.backend.review.ReviewStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read-only data for the dashboard. Every query is limited to repositories the user can see on GitHub. */
@RestController
@RequestMapping("/api/v1")
public class DashboardController {

    private static final int PAGE_SIZE = 25;
    private static final int MAX_PAGE = 10_000;

    private final RepositoryAccess access;
    private final GithubRepositoryRepository repositories;
    private final PullRequestRepository pullRequests;
    private final PullRequestFileRepository files;
    private final ReviewSessionRepository reviews;

    /** {@code files} are those of the latest commit, and are empty until its job has run. */
    public record PullRequestDetail(PullRequestView pullRequest, List<ReviewView> reviews, List<FileView> files) {}

    public DashboardController(RepositoryAccess access, GithubRepositoryRepository repositories,
            PullRequestRepository pullRequests, PullRequestFileRepository files, ReviewSessionRepository reviews) {
        this.access = access;
        this.repositories = repositories;
        this.pullRequests = pullRequests;
        this.files = files;
        this.reviews = reviews;
    }

    @GetMapping("/repositories")
    public List<RepositoryView> repositories(HttpServletRequest request, HttpServletResponse response) {
        return repositories.findViews(access.visibleRepositories(request, response));
    }

    @GetMapping("/pull-requests")
    public PageView<PullRequestView> pullRequests(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false) PullRequestState state,
            @RequestParam(defaultValue = "0") int page,
            HttpServletRequest request, HttpServletResponse response) {
        return PageView.of(pullRequests.findViews(
            access.visibleRepositories(request, response), repositoryId, state, page(page)));
    }

    @GetMapping("/pull-requests/{id}")
    public PullRequestDetail pullRequest(@PathVariable UUID id, HttpServletRequest request, HttpServletResponse response) {
        Set<Long> visible = access.visibleRepositories(request, response);
        // The same answer whether it does not exist or is not visible, so as not to reveal which.
        PullRequestView view = pullRequests.findView(visible, id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pull request not found"));
        return new PullRequestDetail(view, reviews.findViewsForPullRequest(id), files.findViews(id, view.headSha()));
    }

    @GetMapping("/reviews")
    public PageView<ReviewView> reviews(
            @RequestParam(required = false) ReviewStatus status,
            @RequestParam(defaultValue = "0") int page,
            HttpServletRequest request, HttpServletResponse response) {
        return PageView.of(reviews.findViews(access.visibleRepositories(request, response), status, page(page)));
    }

    private static PageRequest page(int page) {
        return PageRequest.of(Math.clamp(page, 0, MAX_PAGE), PAGE_SIZE);
    }
}
