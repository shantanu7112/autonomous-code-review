import { Link } from "react-router-dom";
import { errorMessage, fetchRepositories } from "../api/dashboard";
import { useDashboardQuery, useSession } from "../api/useDashboardQuery";
import { buttonClass, Empty, ErrorBanner, Loading, PageLayout, Table } from "../components/PageLayout";

export default function Repositories() {
  return (
    <PageLayout title="Repositories" description="Repositories where the GitHub App is installed and that you can access.">
      <RepositoryList />
    </PageLayout>
  );
}

function RepositoryList() {
  const installUrl = useSession().data?.installUrl;
  const { data, isLoading, error } = useDashboardQuery(["repositories"], fetchRepositories, 30_000);
  if (isLoading) return <Loading />;
  return (
    <>
      {error && <ErrorBanner message={errorMessage(error)} />}
      {installUrl && (
        <a href={installUrl} target="_blank" rel="noreferrer" className={buttonClass}>
          Connect repositories on GitHub
        </a>
      )}
      {data?.length === 0 && <Empty>No repositories yet. After connecting one, it can take up to 10 minutes to appear.</Empty>}
      {data && data.length > 0 && (
        <Table label="Repositories" headings={["Repository", "Visibility", "Default branch", "Automatic reviews", "Open pull requests"]}>
          {data.map((repository) => (
            <tr key={repository.id}>
              <td className="px-4 py-3 font-medium">
                <Link className="text-slate-900 underline" to={`/pull-requests?repository=${repository.id}`}>
                  {repository.fullName}
                </Link>
              </td>
              <td className="px-4 py-3">{repository.private ? "Private" : "Public"}</td>
              <td className="px-4 py-3">{repository.defaultBranch ?? "–"}</td>
              <td className="px-4 py-3">{repository.autoReview ? "On" : "Off"}</td>
              <td className="px-4 py-3">{repository.openPullRequests}</td>
            </tr>
          ))}
        </Table>
      )}
    </>
  );
}
