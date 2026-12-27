import { Link, useSearchParams } from "react-router-dom";
import { errorMessage, fetchPullRequests, fetchRepositories } from "../api/dashboard";
import { useDashboardQuery } from "../api/useDashboardQuery";
import { Badge, Empty, ErrorBanner, formatTime, Loading, PageLayout, Pagination, Table } from "../components/PageLayout";

const selectClass = "rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm";

export default function PullRequests() {
  return (
    <PageLayout title="Pull requests" description="Pull requests in your connected repositories, most recently updated first.">
      <PullRequestList />
    </PageLayout>
  );
}

function PullRequestList() {
  const [params, setParams] = useSearchParams();
  const repositoryId = params.get("repository") ?? "";
  const state = params.get("state") ?? "";
  const page = Math.max(0, Number(params.get("page")) || 0);

  const repositories = useDashboardQuery(["repositories"], fetchRepositories, 30_000);
  const { data, isLoading, error } = useDashboardQuery(["pull-requests", repositoryId, state, page], () =>
    fetchPullRequests({ repositoryId: repositoryId || undefined, state: state || undefined, page })
  );

  const update = (name: string, value: string) => {
    const next = new URLSearchParams(params);
    if (name !== "page") next.delete("page");
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next);
  };

  return (
    <>
      <div className="flex flex-wrap gap-3">
        <select aria-label="Repository" className={selectClass} value={repositoryId} onChange={(e) => update("repository", e.target.value)}>
          <option value="">All repositories</option>
          {repositories.data?.map((repository) => (
            <option key={repository.id} value={repository.id}>
              {repository.fullName}
            </option>
          ))}
        </select>
        <select aria-label="State" className={selectClass} value={state} onChange={(e) => update("state", e.target.value)}>
          <option value="">All states</option>
          <option value="OPEN">Open</option>
          <option value="CLOSED">Closed</option>
          <option value="MERGED">Merged</option>
        </select>
      </div>
      {isLoading && <Loading />}
      {error && <ErrorBanner message={errorMessage(error)} />}
      {data?.items.length === 0 && <Empty>No pull requests found.</Empty>}
      {data && data.items.length > 0 && (
        <Table label="Pull requests" headings={["Pull request", "Repository", "Author", "State", "Review job", "Updated"]}>
          {data.items.map((pull) => (
            <tr key={pull.id}>
              <td className="px-4 py-3 font-medium">
                <Link className="text-slate-900 underline" to={`/pull-requests/${pull.id}`}>
                  #{pull.number} {pull.title}
                </Link>
                {pull.draft && <span className="ml-2 text-xs text-slate-500">Draft</span>}
              </td>
              <td className="px-4 py-3">{pull.repository}</td>
              <td className="px-4 py-3">{pull.author ?? "–"}</td>
              <td className="px-4 py-3">
                <Badge value={pull.state} />
              </td>
              <td className="px-4 py-3">
                <Badge value={pull.reviewStatus} />
              </td>
              <td className="whitespace-nowrap px-4 py-3">{formatTime(pull.updatedAt)}</td>
            </tr>
          ))}
        </Table>
      )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={(next) => update("page", next ? String(next) : "")} />}
    </>
  );
}
