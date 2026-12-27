import axios from "axios";
import { api, API_BASE_URL } from "./client";

export interface SessionInfo {
  loginEnabled: boolean;
  installUrl: string | null;
  user: { login: string; name: string | null; avatarUrl: string | null } | null;
}

export interface Repository {
  id: string;
  fullName: string;
  private: boolean;
  defaultBranch: string | null;
  autoReview: boolean;
  openPullRequests: number;
}

export type PullRequestState = "OPEN" | "CLOSED" | "MERGED";
export type ReviewStatus = "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED" | "SUPERSEDED";

export interface PullRequest {
  id: string;
  repositoryId: string;
  repository: string;
  number: number;
  title: string | null;
  author: string | null;
  state: PullRequestState;
  draft: boolean;
  headSha: string;
  headRef: string | null;
  baseRef: string | null;
  updatedAt: string | null;
  reviewStatus: ReviewStatus | null;
}

export interface Review {
  id: string;
  pullRequestId: string;
  repository: string;
  number: number;
  title: string | null;
  commitSha: string;
  status: ReviewStatus;
  attempts: number;
  nextAttemptAt: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface ChangedFile {
  path: string;
  previousPath: string | null;
  status: string;
  additions: number;
  deletions: number;
}

export interface PullRequestDetail {
  pullRequest: PullRequest;
  reviews: Review[];
  files: ChangedFile[];
}

export interface Page<T> {
  items: T[];
  page: number;
  totalPages: number;
  total: number;
}

export const LOGIN_URL = `${API_BASE_URL}/auth/login/github`;

/** The backend may have to ask GitHub which repositories the user can see, which takes longer than a plain query. */
const get = async <T>(path: string, params?: Record<string, string | number | undefined>): Promise<T> =>
  (await api.get<T>(path, { params, timeout: 30000 })).data;

export const fetchSession = () => get<SessionInfo>("/auth/session");
export const signOut = async () => {
  await api.post("/auth/logout");
};
export const fetchRepositories = () => get<Repository[]>("/repositories");
export const fetchPullRequests = (params: { repositoryId?: string; state?: string; page?: number }) =>
  get<Page<PullRequest>>("/pull-requests", params);
export const fetchPullRequest = (id: string) => get<PullRequestDetail>(`/pull-requests/${encodeURIComponent(id)}`);
export const fetchReviews = (params: { status?: string; page?: number }) => get<Page<Review>>("/reviews", params);

export const errorStatus = (error: unknown) => (axios.isAxiosError(error) ? error.response?.status : undefined);

export const errorMessage = (error: unknown): string => {
  const detail = axios.isAxiosError(error) ? error.response?.data?.detail : undefined;
  return typeof detail === "string" ? detail : "Something went wrong while loading this page.";
};
