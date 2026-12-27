import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AxiosError, type AxiosResponse } from "axios";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";
import * as client from "./api/client";
import * as dashboard from "./api/dashboard";

const signedIn: dashboard.SessionInfo = {
  loginEnabled: true,
  installUrl: "https://github.com/apps/x/installations/new",
  user: { login: "octocat", name: "Octo", avatarUrl: null },
};
const signedOut = { ...signedIn, user: null };

const pull: dashboard.PullRequest = {
  id: "p1", repositoryId: "r1", repository: "octo/app", number: 7, title: "Add login", author: "dev", state: "OPEN",
  draft: false, headSha: "abcdef123456", headRef: "feature", baseRef: "main", updatedAt: "2026-12-01T10:00:00Z",
  reviewStatus: "COMPLETED",
};
const review: dashboard.Review = {
  id: "s1", pullRequestId: "p1", repository: "octo/app", number: 7, title: "Add login", commitSha: "abcdef123456",
  status: "QUEUED", attempts: 2, nextAttemptAt: "2026-12-01T10:05:00Z", createdAt: "2026-12-01T10:00:00Z",
  startedAt: null, finishedAt: null,
};
const page = <T,>(items: T[], totalPages = 1) => ({ items, page: 0, totalPages, total: items.length });

const httpError = (status: number, detail?: string) =>
  new AxiosError("failed", undefined, undefined, undefined, { status, data: { detail } } as AxiosResponse);

function open(path: string) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe("Dashboard", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({ backend: "UP", database: "UP", redis: "UP", aiAgent: "UP" });
    vi.spyOn(dashboard, "fetchSession").mockResolvedValue(signedIn);
    vi.spyOn(dashboard, "fetchRepositories").mockResolvedValue([
      { id: "r1", fullName: "octo/app", private: true, defaultBranch: "main", autoReview: true, openPullRequests: 3 },
    ]);
  });

  it("asks signed-out users to sign in and loads no data", async () => {
    vi.mocked(dashboard.fetchSession).mockResolvedValue(signedOut);
    open("/repositories");
    const links = await screen.findAllByRole("link", { name: "Sign in with GitHub" });
    expect(links[0]).toHaveAttribute("href", "/api/v1/auth/login/github");
    expect(dashboard.fetchRepositories).not.toHaveBeenCalled();
  });

  it("explains when sign-in is not configured", async () => {
    vi.mocked(dashboard.fetchSession).mockResolvedValue({ ...signedOut, loginEnabled: false });
    open("/repositories");
    expect(await screen.findByText(/Sign-in is not set up/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Sign in with GitHub" })).not.toBeInTheDocument();
  });

  it("reports a failed sign-in", async () => {
    vi.mocked(dashboard.fetchSession).mockResolvedValue(signedOut);
    open("/?login=failed");
    expect(await screen.findByText(/sign-in did not complete/)).toBeInTheDocument();
  });

  it("lists repositories with a link to connect more", async () => {
    open("/repositories");
    const table = await screen.findByRole("table", { name: "Repositories" });
    expect(within(table).getByRole("link", { name: "octo/app" })).toHaveAttribute("href", "/pull-requests?repository=r1");
    expect(screen.getByRole("link", { name: "Connect repositories on GitHub" })).toHaveAttribute("href", signedIn.installUrl);
  });

  it("filters and pages pull requests", async () => {
    const fetch = vi.spyOn(dashboard, "fetchPullRequests").mockResolvedValue(page([pull], 2));
    open("/pull-requests?repository=r1");
    expect(await screen.findByRole("link", { name: "#7 Add login" })).toHaveAttribute("href", "/pull-requests/p1");
    expect(fetch).toHaveBeenLastCalledWith({ repositoryId: "r1", state: undefined, page: 0 });

    fireEvent.click(screen.getByRole("button", { name: "Next" }));
    await waitFor(() => expect(fetch).toHaveBeenLastCalledWith({ repositoryId: "r1", state: undefined, page: 1 }));
    fireEvent.change(screen.getByLabelText("State"), { target: { value: "MERGED" } });
    await waitFor(() => expect(fetch).toHaveBeenLastCalledWith({ repositoryId: "r1", state: "MERGED", page: 0 }));
  });

  it("shows a pull request with its jobs and files", async () => {
    vi.spyOn(dashboard, "fetchPullRequest").mockResolvedValue({
      pullRequest: pull,
      reviews: [review],
      files: [
        { path: "b.ts", previousPath: "a.ts", status: "RENAMED", additions: 2, deletions: 1 },
        { path: "c.ts", previousPath: null, status: "ADDED", additions: 5, deletions: 0 },
      ],
    });
    open("/pull-requests/p1");
    expect(await screen.findByText("2 files, +7 −1")).toBeInTheDocument();
    expect(screen.getByText("a.ts → b.ts")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "View on GitHub" })).toHaveAttribute("href", "https://github.com/octo/app/pull/7");
  });

  it("explains a missing pull request", async () => {
    vi.spyOn(dashboard, "fetchPullRequest").mockRejectedValue(httpError(404));
    open("/pull-requests/p1");
    expect(await screen.findByRole("alert")).toHaveTextContent("does not exist, or you cannot access it");
  });

  it("shows when a failed job will be retried", async () => {
    vi.spyOn(dashboard, "fetchReviews").mockResolvedValue(page([review]));
    open("/reviews");
    expect(await screen.findByText(/Retry after/)).toBeInTheDocument();
  });

  it("returns to the sign-in prompt when the session has expired", async () => {
    vi.spyOn(dashboard, "fetchReviews").mockRejectedValue(httpError(401));
    vi.mocked(dashboard.fetchSession).mockResolvedValueOnce(signedIn).mockResolvedValue(signedOut);
    open("/reviews");
    expect((await screen.findAllByRole("link", { name: "Sign in with GitHub" })).length).toBeGreaterThan(0);
  });

  it("signs out", async () => {
    const signOut = vi.spyOn(dashboard, "signOut").mockResolvedValue();
    vi.mocked(dashboard.fetchSession).mockResolvedValueOnce(signedIn).mockResolvedValue(signedOut);
    open("/repositories");
    fireEvent.click(await screen.findByRole("button", { name: "Sign out" }));
    expect((await screen.findAllByRole("link", { name: "Sign in with GitHub" })).length).toBeGreaterThan(0);
    expect(signOut).toHaveBeenCalledOnce();
  });
});
