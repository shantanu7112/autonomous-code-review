import { useState } from "react";
import { Link } from "react-router-dom";
import { errorMessage, fetchReviews, type Review } from "../api/dashboard";
import { useDashboardQuery } from "../api/useDashboardQuery";
import { Badge, Commit, Empty, ErrorBanner, formatTime, Loading, PageLayout, Pagination, Table } from "../components/PageLayout";

export default function Reviews() {
  return (
    <PageLayout title="Review jobs" description="Background jobs, newest first. For now a job fetches the changed files; AI review comes later.">
      <ReviewList />
    </PageLayout>
  );
}

/** A failed attempt puts the job back in the queue, so a queued job with attempts is waiting to be retried. */
const note = (review: Review) =>
  review.status === "QUEUED" && review.attempts > 0 ? `Retry after ${formatTime(review.nextAttemptAt)}` : formatTime(review.finishedAt);

function ReviewList() {
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(0);
  const { data, isLoading, error } = useDashboardQuery(
    ["reviews", status, page],
    () => fetchReviews({ status: status || undefined, page }),
    5_000
  );
  return (
    <>
      <select
        aria-label="Status"
        className="rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm"
        value={status}
        onChange={(e) => {
          setStatus(e.target.value);
          setPage(0);
        }}
      >
        <option value="">All statuses</option>
        <option value="QUEUED">Queued</option>
        <option value="RUNNING">Running</option>
        <option value="COMPLETED">Files fetched</option>
        <option value="FAILED">Failed</option>
        <option value="SUPERSEDED">Superseded</option>
      </select>
      {isLoading && <Loading />}
      {error && <ErrorBanner message={errorMessage(error)} />}
      {data?.items.length === 0 && <Empty>No review jobs found.</Empty>}
      {data && data.items.length > 0 && (
        <Table label="Review jobs" headings={["Pull request", "Commit", "Status", "Attempts", "Created", "Finished"]}>
          {data.items.map((review) => (
            <tr key={review.id}>
              <td className="px-4 py-3 font-medium">
                <Link className="text-slate-900 underline" to={`/pull-requests/${review.pullRequestId}`}>
                  {review.repository} #{review.number}
                </Link>
                <div className="text-xs font-normal text-slate-500">{review.title}</div>
              </td>
              <td className="px-4 py-3">
                <Commit sha={review.commitSha} />
              </td>
              <td className="px-4 py-3">
                <Badge value={review.status} />
              </td>
              <td className="px-4 py-3">{review.attempts}</td>
              <td className="whitespace-nowrap px-4 py-3">{formatTime(review.createdAt)}</td>
              <td className="whitespace-nowrap px-4 py-3">{note(review)}</td>
            </tr>
          ))}
        </Table>
      )}
      {data && <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />}
    </>
  );
}
