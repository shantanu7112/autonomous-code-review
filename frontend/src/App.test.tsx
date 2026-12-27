import { render, screen, fireEvent, waitFor, act } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import App from "./App";
import Overview from "./pages/Overview";
import * as client from "./api/client";
import * as dashboard from "./api/dashboard";

// Helper to create a fresh QueryClient for each test
function createTestQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        gcTime: 0,
      },
    },
  });
}

describe("Section 6.5 Frontend Tests", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.spyOn(dashboard, "fetchSession").mockResolvedValue({ loginEnabled: true, installUrl: null, user: null });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  // 1. All four components render UP
  it("1. renders all four components as UP when backend reports all UP", async () => {
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
      database: "UP",
      redis: "UP",
      aiAgent: "UP",
      version: "0.1.0",
      timestamp: "2026-11-19T00:00:00Z",
    });

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <Overview />
      </QueryClientProvider>
    );

    // Wait for data to load
    await waitFor(() => {
      expect(screen.queryByRole("status")).not.toBeInTheDocument();
    });

    expect(screen.getByText("Backend")).toBeInTheDocument();
    expect(screen.getByText("Database")).toBeInTheDocument();
    expect(screen.getByText("Redis")).toBeInTheDocument();
    expect(screen.getByText("AI Agent")).toBeInTheDocument();

    const upBadges = screen.getAllByText("UP");
    expect(upBadges).toHaveLength(4);
    expect(screen.getByText(/Version: 0.1.0/)).toBeInTheDocument();
  });

  // 2. Partial failure renders mixed states correctly
  it("2. renders mixed UP and DOWN states correctly during partial failure", async () => {
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
      database: "UP",
      redis: "DOWN",
      aiAgent: "DOWN",
    });

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <Overview />
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(screen.queryByRole("status")).not.toBeInTheDocument();
    });

    const upBadges = screen.getAllByText("UP");
    expect(upBadges).toHaveLength(2);

    const downBadges = screen.getAllByText("DOWN");
    expect(downBadges).toHaveLength(2);
  });

  // 3. Backend unreachable shows an actionable error with role="alert"
  it("3. shows an actionable error banner with role='alert' when backend is unreachable", async () => {
    vi.spyOn(client, "fetchSystemStatus").mockRejectedValue(
      new client.SystemApiError("Network Error: Connection refused on port 8080")
    );

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <Overview />
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(screen.getByRole("alert")).toBeInTheDocument();
    });

    const alert = screen.getByRole("alert");
    expect(alert).toHaveTextContent("Cannot reach the backend");
    expect(alert).toHaveTextContent("Network Error: Connection refused on port 8080");
  });

  // 4. Loading state shown first; no flash of empty state
  it("4. displays loading skeleton state first without flashing empty state", () => {
    // Return a pending promise that does not resolve immediately
    vi.spyOn(client, "fetchSystemStatus").mockReturnValue(new Promise(() => {}));

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <Overview />
      </QueryClientProvider>
    );

    // Skeleton elements are present
    expect(screen.getByRole("status")).toBeInTheDocument();
    expect(screen.getByTestId("skeleton-backend")).toBeInTheDocument();
    expect(screen.getByTestId("skeleton-database")).toBeInTheDocument();
    expect(screen.getByTestId("skeleton-redis")).toBeInTheDocument();
    expect(screen.getByTestId("skeleton-aiAgent")).toBeInTheDocument();
  });

  // 5. Manual refresh refetches; auto-refresh interval triggers refetch (fake timers)
  it("5. refetches on manual refresh button click and triggers refetch on auto-refresh interval", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const fetchSpy = vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
      database: "UP",
      redis: "UP",
      aiAgent: "UP",
    });

    const queryClient = createTestQueryClient();
    render(
      <QueryClientProvider client={queryClient}>
        <Overview />
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(fetchSpy).toHaveBeenCalledTimes(1);
    });

    // Manual refresh click
    const refreshBtn = screen.getByRole("button", { name: "Refresh status" });
    fireEvent.click(refreshBtn);

    await waitFor(() => {
      expect(fetchSpy).toHaveBeenCalledTimes(2);
    });

    // Advance 15 seconds for auto-refresh interval
    await act(async () => {
      await vi.advanceTimersByTimeAsync(15000);
    });

    await waitFor(() => {
      expect(fetchSpy).toHaveBeenCalledTimes(3);
    });
  });

  // 6. Unknown route renders the 404 page; nav links navigate and mark the active link
  it("6. renders 404 page on unknown route, and nav links navigate and mark active link", async () => {
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
      database: "UP",
      redis: "UP",
      aiAgent: "UP",
    });

    // Test unknown route
    const { unmount } = render(
      <QueryClientProvider client={createTestQueryClient()}>
        <MemoryRouter initialEntries={["/some/unknown/deep/path"]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    );

    expect(screen.getByRole("heading", { name: "404 - Page Not Found" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Return to Overview" })).toBeInTheDocument();
    unmount();

    // Test active link highlighting
    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <MemoryRouter initialEntries={["/repositories"]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    );

    const repoLink = screen.getByRole("link", { name: "Repositories" });
    expect(repoLink).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("heading", { name: "Repositories" })).toBeInTheDocument();
  });

  // 7. Malformed API response (missing fields) does not crash the page
  it("7. gracefully handles malformed API response with missing fields without crashing", async () => {
    // Missing database, redis, and aiAgent fields entirely
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
    } as any);

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <Overview />
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(screen.queryByRole("status")).not.toBeInTheDocument();
    });

    // All component cards still render safely
    expect(screen.getByText("Backend")).toBeInTheDocument();
    expect(screen.getByText("Database")).toBeInTheDocument();
    expect(screen.getByText("Redis")).toBeInTheDocument();
    expect(screen.getByText("AI Agent")).toBeInTheDocument();

    // Backend shows UP, missing components show UNKNOWN
    expect(screen.getByText("UP")).toBeInTheDocument();
    const unknownBadges = screen.getAllByText("UNKNOWN");
    expect(unknownBadges).toHaveLength(3);
  });

  // 8. Basic a11y assertions: landmarks present, nav items focusable and reachable by keyboard
  it("8. satisfies basic accessibility requirements with landmarks and keyboard-focusable nav items", () => {
    vi.spyOn(client, "fetchSystemStatus").mockResolvedValue({
      backend: "UP",
      database: "UP",
      redis: "UP",
      aiAgent: "UP",
    });

    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <MemoryRouter initialEntries={["/"]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    );

    // Check semantic landmarks
    expect(screen.getByRole("banner")).toBeInTheDocument(); // header
    expect(screen.getByRole("navigation", { name: "Main navigation" })).toBeInTheDocument();
    expect(screen.getByRole("main")).toBeInTheDocument();

    // Check skip link
    const skipLink = screen.getByText("Skip to content");
    expect(skipLink).toBeInTheDocument();
    expect(skipLink).toHaveAttribute("href", "#main-content");

    // Check keyboard focusability on all nav items
    const navLinks = screen.getAllByRole("link");
    expect(navLinks.length).toBeGreaterThanOrEqual(5);

    navLinks.forEach((link) => {
      link.focus();
      expect(link).toHaveFocus();
    });
  });
});
