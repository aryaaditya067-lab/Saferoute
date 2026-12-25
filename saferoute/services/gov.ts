/** Government Portal (SafeRoute backend). Everything but the sign-in needs an officer's session. */

import { AppError, describeError, serverMessage } from "@/lib/errors";
import type { GovComplaints, GovDashboard, GovPeriod, GovReport, GovReportStatus, GovSession } from "@/types";
import { API_ENDPOINTS, apiGet, apiPost } from "./api";

interface CallOptions {
  token: string;
  signal?: AbortSignal;
}

const authorized = ({ token, signal }: CallOptions) => ({
  signal,
  timeoutMs: 20_000,
  headers: { Authorization: `Bearer ${token}` },
});

export function govLogin(login: { name: string; email: string; accessCode: string }): Promise<GovSession> {
  return apiPost<GovSession>(`${API_ENDPOINTS.gov}/login`, login, { timeoutMs: 20_000 });
}

export function fetchGovDashboard(period: GovPeriod, options: CallOptions): Promise<GovDashboard> {
  return apiGet<GovDashboard>(`${API_ENDPOINTS.gov}/dashboard`, { period }, authorized(options));
}

export async function fetchGovReports(options: CallOptions): Promise<GovReport[]> {
  return (await apiGet<{ reports: GovReport[] }>(`${API_ENDPOINTS.gov}/reports`, undefined, authorized(options))).reports;
}

/** null when the server has no BBMP complaint data. */
export async function fetchGovComplaints(options: CallOptions): Promise<GovComplaints | null> {
  return (await apiGet<{ complaints: GovComplaints | null }>(`${API_ENDPOINTS.gov}/complaints`, undefined, authorized(options))).complaints;
}

export function setGovReportStatus(
  id: number,
  change: { status: Exclude<GovReportStatus, "new">; note: string },
  options: CallOptions,
): Promise<GovReport> {
  return apiPost<GovReport>(`${API_ENDPOINTS.gov}/reports/${id}/status`, change, authorized(options));
}

export function isSessionOver(error: unknown): boolean {
  return error instanceof AppError && error.status === 401;
}

export function describeGovError(error: unknown): string {
  const message = serverMessage(error);
  if (message) return message;
  if (error instanceof AppError && error.code === "HTTP") {
    return error.status === 404
      ? "This server doesn't have the Government Portal yet. Restart SafeRoute and try again."
      : "The server is having trouble right now. Please try again shortly.";
  }
  return describeError(error);
}
