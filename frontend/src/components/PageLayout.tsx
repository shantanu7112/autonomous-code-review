import type { ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { LOGIN_URL } from "../api/dashboard";
import { useSession } from "../api/useDashboardQuery";

export const buttonClass =
  "inline-flex items-center rounded-md bg-white px-3 py-1.5 text-sm font-semibold text-slate-900 shadow-sm ring-1 ring-inset ring-slate-300 hover:bg-slate-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-slate-900 disabled:opacity-50";

/** A page heading, with content that is shown only to signed-in users. */
export function PageLayout({ title, description, children }: { title: string; description?: string; children: ReactNode }) {
  return (
    <section className="mx-auto max-w-7xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">{title}</h1>
        {description && <p className="mt-1 text-sm text-slate-600">{description}</p>}
      </div>
      <RequireSignIn>{children}</RequireSignIn>
    </section>
  );
}

function RequireSignIn({ children }: { children: ReactNode }) {
  const { data: session, isLoading, isError } = useSession();
  if (isLoading) return <Loading />;
  if (isError || !session) return <ErrorBanner message="Cannot reach the backend." />;
  if (session.user) return <>{children}</>;
  return (
    <div className="rounded-lg border border-slate-200 bg-white p-6 shadow-sm">
      {session.loginEnabled ? (
        <>
          <p className="mb-4 text-sm text-slate-700">Sign in to see the repositories you can access on GitHub.</p>
          <SignInLink />
        </>
      ) : (
        <p className="text-sm text-slate-700">
          Sign-in is not set up. Add the GitHub App's client ID and secret to the backend's configuration.
        </p>
      )}
    </div>
  );
}

export function SignInLink() {
  return (
    <a
      href={LOGIN_URL}
      className="inline-flex items-center rounded-md bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-slate-900"
    >
      Sign in with GitHub
    </a>
  );
}

export function SignInFailedBanner() {
  const [params] = useSearchParams();
  return params.get("login") === "failed" ? <ErrorBanner message="GitHub sign-in did not complete. Please try again." /> : null;
}

export function Loading() {
  return (
    <p role="status" className="text-sm text-slate-600">
      Loading…
    </p>
  );
}

export function ErrorBanner({ message }: { message: string }) {
  return (
    <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800">
      {message}
    </div>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <div className="rounded-lg border border-dashed border-slate-300 p-8 text-center text-sm text-slate-600">{children}</div>;
}

export function Pagination({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (page: number) => void }) {
  if (totalPages <= 1) return null;
  return (
    <nav aria-label="Pages" className="flex items-center gap-3 text-sm text-slate-600">
      <button type="button" className={buttonClass} disabled={page <= 0} onClick={() => onChange(page - 1)}>
        Previous
      </button>
      <span>
        Page {page + 1} of {totalPages}
      </span>
      <button type="button" className={buttonClass} disabled={page + 1 >= totalPages} onClick={() => onChange(page + 1)}>
        Next
      </button>
    </nav>
  );
}

export function Table({ label, headings, children }: { label: string; headings: string[]; children: ReactNode }) {
  return (
    <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white shadow-sm">
      <table aria-label={label} className="min-w-full divide-y divide-slate-200 text-left text-sm">
        <thead className="bg-slate-50 text-xs font-semibold text-slate-600">
          <tr>
            {headings.map((heading) => (
              <th key={heading} scope="col" className="whitespace-nowrap px-4 py-3">
                {heading}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100 text-slate-700">{children}</tbody>
      </table>
    </div>
  );
}

const STYLES: Record<string, string> = {
  green: "bg-emerald-50 text-emerald-700 ring-emerald-600/20",
  red: "bg-rose-50 text-rose-700 ring-rose-600/20",
  blue: "bg-sky-50 text-sky-700 ring-sky-600/20",
  violet: "bg-violet-50 text-violet-700 ring-violet-600/20",
  grey: "bg-slate-50 text-slate-600 ring-slate-500/20",
};

/** Until the AI review exists, a completed job has only fetched the changed files, so the label says that. */
const BADGES: Record<string, [label: string, style: keyof typeof STYLES]> = {
  OPEN: ["Open", "green"],
  CLOSED: ["Closed", "red"],
  MERGED: ["Merged", "violet"],
  QUEUED: ["Queued", "grey"],
  RUNNING: ["Running", "blue"],
  COMPLETED: ["Files fetched", "green"],
  FAILED: ["Failed", "red"],
  SUPERSEDED: ["Superseded", "grey"],
};

export function Badge({ value }: { value: string | null }) {
  if (!value) return <span className="text-slate-400">None</span>;
  const [label, style] = BADGES[value] ?? [value, "grey"];
  return (
    <span className={`inline-flex whitespace-nowrap rounded-md px-2 py-0.5 text-xs font-semibold ring-1 ring-inset ${STYLES[style]}`}>
      {label}
    </span>
  );
}

export function Commit({ sha }: { sha: string }) {
  return (
    <code title={sha} className="text-xs">
      {sha.slice(0, 7)}
    </code>
  );
}

export const formatTime = (value: string | null) => (value ? new Date(value).toLocaleString() : "–");
