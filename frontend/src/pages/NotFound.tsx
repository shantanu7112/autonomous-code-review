import { Link } from "react-router-dom";

export default function NotFound() {
  return (
    <section className="flex flex-col items-center justify-center py-16 text-center" aria-labelledby="not-found-heading">
      <h1 id="not-found-heading" className="text-4xl font-bold text-slate-900">
        404 - Page Not Found
      </h1>
      <p className="mt-3 text-base text-slate-600 max-w-md">
        The page you are looking for does not exist or has been moved.
      </p>
      <div className="mt-6">
        <Link
          to="/"
          className="inline-flex items-center rounded-md bg-slate-900 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-slate-800 focus:outline-none focus:ring-2 focus:ring-slate-500 focus:ring-offset-2"
        >
          Return to Overview
        </Link>
      </div>
    </section>
  );
}
