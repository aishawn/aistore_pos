import type { AnalyticsComparison, AnalyticsOverview } from "@/lib/analytics-contract";
import { parseAnalyticsOverview } from "@/lib/analytics-contract";
import { fetchOrithosApi } from "@/lib/orithos-api-fetch";

/**
 * Reads the tenant-scoped analytics overview. The backend derives vendor and
 * outlet scope from the authenticated session; the client never supplies them.
 */
export async function fetchAnalyticsOverview(
  from: string,
  to: string,
  comparison: AnalyticsComparison = "none",
  signal?: AbortSignal,
): Promise<AnalyticsOverview> {
  const params = new URLSearchParams({ from, to, comparison });
  const response = await fetchOrithosApi(`/analytics/overview?${params}`, { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const data = body?.data ? parseAnalyticsOverview(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "Orithos analytics data is unavailable.");
  }
  return data;
}
