import { Link, useParams } from "react-router-dom";
import { errorMessage, errorStatus, fetchPullRequest } from "../api/dashboard";
import { useDashboardQuery } from "../api/useDashboardQuery";
import { Badge, Commit, Empty, ErrorBanner, formatTime, Loading, PageLayout, Table } from "../components/PageLayout";

export default function PullRequestDetail() {
  const { id = "" } = useParams();
  return (
    <PageLayout title="Pull request">
      <Detail id={id} />
    </PageLayout>
  );
}

function Detail({ id }: { id: string }) {
  const { data, isLoading, error } = useDashboardQuery(["pull-request", id], () => fetchPullRequest(id));
  if (isLoading) return <Loading />;
  if (error && !data) {
    const missing = errorStatus(error) === 404 || errorStatus(error) === 400;
    return <ErrorBanner message={missing ? "This pull request does not exist, or you cannot access it." : errorMessage(error)} />;
  }
  if (!data) return null;
  const { pullRequest: pull, reviews, files } = data;
  const additions = files.reduce((sum, file) => sum + file.additions, 0);
  const deletions = files.reduce((sum, file) => sum + file.deletions, 0);

  return (
    <>
      {error && <ErrorBanner message={errorMessage(error)} />}
      <Link to="/pull-requests" className="text-sm text-slate-600 underline">
        All pull requests
      </Link>
      <div className="space-y-2 rounded-lg border border-slate-200 bg-white p-5 shadow-sm">
        <h2 className="text-lg font-semibold text-slate-900">
          #{pull.number} {pull.title}
        </h2>
        <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-slate-600">
          <Badge value={pull.state} />
          {pull.draft && <span>Draft</span>}
          <span>{pull.repository}</span>
          <span>by {pull.author ?? "unknown"}</span>
          <span>
            {pull.headRef} into {pull.baseRef}
          </span>
          <Commit sha={pull.headSha} />
          <a className="underline" href={`https://github.com/${pull.repository}/pull/${pull.number}`} target="_blank" rel="noreferrer">
            View on GitHub
          </a>
        </p>
      </div>

      <h2 className="text-lg font-semibold text-slate-900">Review jobs</h2>
      {reviews.length === 0 ? (
        <Empty>No review jobs for this pull request.</Empty>
      ) : (
        <Table label="Review jobs" headings={["Commit", "Status", "Attempts", "Created", "Finished"]}>
          {reviews.map((review) => (
            <tr key={review.id}>
              <td className="px-4 py-3">
                <Commit sha={review.commitSha} />
              </td>
              <td className="px-4 py-3">
                <Badge value={review.status} />
              </td>
              <td className="px-4 py-3">{review.attempts}</td>
              <td className="whitespace-nowrap px-4 py-3">{formatTime(review.createdAt)}</td>
              <td className="whitespace-nowrap px-4 py-3">{formatTime(review.finishedAt)}</td>
            </tr>
          ))}
        </Table>
      )}

      <h2 className="text-lg font-semibold text-slate-900">Changed files</h2>
      {files.length === 0 ? (
        <Empty>No files stored for the latest commit yet.</Empty>
      ) : (
        <>
          <p className="text-sm text-slate-600">
            {files.length} {files.length === 1 ? "file" : "files"}, +{additions} −{deletions}
          </p>
          <Table label="Changed files" headings={["File", "Change", "Added", "Removed"]}>
            {files.map((file) => (
              <tr key={file.path}>
                <td className="break-all px-4 py-2 font-mono text-xs">
                  {file.previousPath && `${file.previousPath} → `}
                  {file.path}
                </td>
                <td className="px-4 py-2">{file.status.charAt(0) + file.status.slice(1).toLowerCase()}</td>
                <td className="px-4 py-2 text-emerald-700">+{file.additions}</td>
                <td className="px-4 py-2 text-rose-700">−{file.deletions}</td>
              </tr>
            ))}
          </Table>
        </>
      )}
    </>
  );
}
