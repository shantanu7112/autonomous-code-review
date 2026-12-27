import { NavLink, Route, Routes } from "react-router-dom";
import Overview from "./pages/Overview";
import Placeholder from "./pages/Placeholder";
import PullRequestDetail from "./pages/PullRequestDetail";
import PullRequests from "./pages/PullRequests";
import Repositories from "./pages/Repositories";
import Reviews from "./pages/Reviews";
import { SignInFailedBanner } from "./components/PageLayout";
import UserMenu from "./components/UserMenu";
import NotFound from "./pages/NotFound";

const links = [
  { to: "/", label: "Overview" },
  { to: "/repositories", label: "Repositories" },
  { to: "/pull-requests", label: "Pull requests" },
  { to: "/reviews", label: "Review jobs" },
  { to: "/analytics", label: "Analytics" },
  { to: "/settings", label: "Settings" },
];

export default function App() {
  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 md:flex">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:z-50 focus:p-4 focus:bg-slate-900 focus:text-white"
      >
        Skip to content
      </a>

      <header className="border-b border-slate-200 bg-white p-4 md:w-60 md:border-b-0 md:border-r md:min-h-screen flex flex-col justify-between">
        <div>
          <div className="mb-6 flex items-center gap-2">
            <div className="h-8 w-8 rounded-lg bg-slate-900 flex items-center justify-center text-white font-bold text-sm">
              CR
            </div>
            <span className="font-semibold text-slate-900 tracking-tight">Code Review Agent</span>
          </div>

          <nav aria-label="Main navigation">
            <ul className="flex flex-wrap gap-2 md:flex-col md:gap-1">
              {links.map((link) => (
                <li key={link.to}>
                  <NavLink
                    to={link.to}
                    end={link.to === "/"}
                    className={({ isActive }) =>
                      `flex items-center rounded-md px-3 py-2 text-sm font-medium transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-slate-900 ${
                        isActive
                          ? "bg-slate-900 text-white"
                          : "text-slate-700 hover:bg-slate-100 hover:text-slate-900"
                      }`
                    }
                  >
                    {link.label}
                  </NavLink>
                </li>
              ))}
            </ul>
          </nav>
        </div>

        <div className="mt-4 border-t border-slate-100 pt-4">
          <UserMenu />
        </div>
      </header>

      <main id="main-content" tabIndex={-1} className="flex-1 p-6 md:p-8 outline-none">
        <SignInFailedBanner />
        <Routes>
          <Route path="/" element={<Overview />} />
          <Route path="/repositories" element={<Repositories />} />
          <Route path="/pull-requests" element={<PullRequests />} />
          <Route path="/pull-requests/:id" element={<PullRequestDetail />} />
          <Route path="/reviews" element={<Reviews />} />
          <Route path="/analytics" element={<Placeholder title="Analytics" />} />
          <Route path="/settings" element={<Placeholder title="Settings" />} />
          <Route path="*" element={<NotFound />} />
        </Routes>
      </main>
    </div>
  );
}
