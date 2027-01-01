import type { AnalyticsMetric } from "@/lib/analytics-contract";

/**
 * Available store totals keep their stable definition even when product
 * ranking coverage is incomplete. Only an unavailable metric uses the
 * server's availability-specific description as a fallback reason.
 */
export function productMetricDetail(
  metric: AnalyticsMetric | undefined,
  definition: string,
): string {
  if (metric && !metric.available) {
    return metric.unavailableReason || metric.description || definition;
  }
  return definition;
}
