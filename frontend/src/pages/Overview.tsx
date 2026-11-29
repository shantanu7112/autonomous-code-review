import { useQuery } from "@tanstack/react-query";
import { fetchSystemStatus, ComponentStatus } from "../api/client";

interface ComponentConfig {
  key: "backend" | "database" | "redis" | "aiAgent";
  name: string;
  description: string;
}

const COMPONENTS: ComponentConfig[] = [
  { key: "backend", name: "Backend", description: "Spring Boot core API service" },
  { key: "database", name: "Database", description: "PostgreSQL 16 relational store" },
  { key: "redis", name: "Redis", description: "In-memory caching and messaging" },
  { key: "aiAgent", name: "AI Agent", description: "FastAPI review and repair service" },
];

function getStatusBadge(status?: ComponentStatus | string) {
  const normalized = (status || "UNKNOWN").toUpperCase();

  if (normalized === "UP") {
    return {
      text: "UP",
      badgeClass: "bg-emerald-50 text-emerald-700 ring-emerald-600/20",
      dotClass: "bg-emerald-500",
    };
  }

  if (normalized === "DOWN") {
    return {
      text: "DOWN",
      badgeClass: "bg-rose-50 text-rose-700 ring-rose-600/20",
      dotClass: "bg-rose-500",
    };
  }

  return {
    text: normalized,
    badgeClass: "bg-amber-50 text-amber-700 ring-amber-600/20",
    dotClass: "bg-amber-500",
  };
}

export default function Overview() {
  const { data, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ["system-status"],
    queryFn: fetchSystemStatus,
    refetchInterval: 15000,
  });

  return (
    <section className="space-y-6 max-w-7xl mx-auto" aria-labelledby="overview-heading">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h1 id="overview-heading" className="text-2xl font-bold tracking-tight text-slate-900">
            System Overview
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Live service connectivity and operational health across system components.
          </p>
        </div>
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => refetch()}
            disabled={isFetching}
            aria-label="Refresh status"
            className="inline-flex items-center justify-center rounded-md bg-white px-3.5 py-2 text-sm font-semibold text-slate-900 shadow-sm ring-1 ring-inset ring-slate-300 hover:bg-slate-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-slate-900 disabled:opacity-50 transition-colors"
          >
            {isFetching ? "Refreshing…" : "Refresh"}
          </button>
        </div>
      </div>

      {isError && (
        <div
          role="alert"
          className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800"
        >
          <div className="flex items-center gap-2 font-semibold">
            <span>Cannot reach the backend.</span>
          </div>
          <p className="mt-1 text-rose-700">
            {error instanceof Error ? error.message : "Check that the backend service is running on port 8080."}
          </p>
        </div>
      )}

      {isLoading && (
        <div
          role="status"
          aria-label="Loading system status"
          className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4"
        >
          {COMPONENTS.map((c) => (
            <div
              key={c.key}
              data-testid={`skeleton-${c.key}`}
              className="rounded-lg border border-slate-200 bg-slate-50 p-5 shadow-sm animate-pulse min-h-[120px]"
            >
              <div className="h-4 w-24 bg-slate-200 rounded mb-2"></div>
              <div className="h-3 w-36 bg-slate-200 rounded mb-4"></div>
              <div className="h-6 w-16 bg-slate-200 rounded"></div>
            </div>
          ))}
          <span className="sr-only">Checking services…</span>
        </div>
      )}

      {!isLoading && (
        <div
          className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4"
          aria-label="Component status list"
        >
          {COMPONENTS.map((component) => {
            const rawStatus = data ? data[component.key] : undefined;
            const statusInfo = getStatusBadge(rawStatus);

            return (
              <article
                key={component.key}
                aria-label={`${component.name} status`}
                className="rounded-lg border border-slate-200 bg-white p-5 shadow-sm flex flex-col justify-between min-h-[120px] transition-all hover:border-slate-300"
              >
                <div>
                  <h2 className="text-base font-semibold text-slate-900">{component.name}</h2>
                  <p className="text-xs text-slate-500 mt-0.5">{component.description}</p>
                </div>
                <div className="mt-4 flex items-center justify-between">
                  <span className="text-xs font-medium text-slate-500">Status</span>
                  <span
                    className={`inline-flex items-center gap-x-1.5 rounded-md px-2.5 py-1 text-xs font-semibold ring-1 ring-inset ${statusInfo.badgeClass}`}
                  >
                    <span className={`h-1.5 w-1.5 rounded-full ${statusInfo.dotClass}`} aria-hidden="true" />
                    <span>{statusInfo.text}</span>
                  </span>
                </div>
              </article>
            );
          })}
        </div>
      )}

      {data && (
        <footer className="text-xs text-slate-500 flex flex-wrap gap-4 justify-between border-t border-slate-100 pt-3">
          <span>Version: {data.version || "0.1.0"}</span>
          <span>
            {data.timestamp
              ? `Last updated: ${new Date(data.timestamp).toLocaleTimeString()}`
              : "Live"}
          </span>
        </footer>
      )}
    </section>
  );
}
