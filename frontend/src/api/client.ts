import axios, { AxiosError } from "axios";

export const API_BASE_URL =
  (typeof import.meta !== "undefined" && import.meta.env && import.meta.env.VITE_API_BASE_URL) ||
  "/api/v1";

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 5000,
  headers: {
    "Accept": "application/json",
  },
});

export type ComponentStatus = "UP" | "DOWN" | "UNKNOWN";

export interface SystemStatus {
  backend: ComponentStatus | string;
  database: ComponentStatus | string;
  redis: ComponentStatus | string;
  aiAgent: ComponentStatus | string;
  version?: string;
  timestamp?: string;
}

export interface ApiProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
}

export class SystemApiError extends Error {
  status?: number;
  detail?: string;
  problemDetail?: ApiProblemDetail;

  constructor(message: string, status?: number, detail?: string, problemDetail?: ApiProblemDetail) {
    super(message);
    this.name = "SystemApiError";
    this.status = status;
    this.detail = detail;
    this.problemDetail = problemDetail;
  }
}

export const fetchSystemStatus = async (): Promise<SystemStatus> => {
  try {
    const response = await api.get<SystemStatus>("/system/status");
    return response.data;
  } catch (error) {
    if (axios.isAxiosError(error)) {
      const axiosError = error as AxiosError<ApiProblemDetail>;
      const status = axiosError.response?.status;
      const problem = axiosError.response?.data;
      const detail = problem?.detail || axiosError.message;
      throw new SystemApiError(
        detail || "Failed to fetch system status from backend",
        status,
        detail,
        problem
      );
    }
    throw new SystemApiError("An unexpected error occurred while communicating with backend");
  }
};
