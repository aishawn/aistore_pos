package com.orithos.modules.ai.report;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Safe, vendor-scoped report audit metrics. Token values are explicitly estimates
 * derived from stored prompt/SQL character counts, not provider billing usage.
 */
public record AiReportMetricsResponse(
        @Schema(description = "Metrics window in hours.", example = "24")
        int windowHours,
        @Schema(description = "Start of the metrics window.")
        LocalDateTime since,
        @Schema(description = "Timestamp when the metrics were generated.")
        LocalDateTime generatedAt,
        @Schema(description = "Aggregate metrics summary.")
        Summary summary,
        @Schema(description = "Per-path metrics.")
        List<PathMetric> byPath,
        @Schema(description = "Highlight aggregates.")
        Highlights highlights
) {
    public record Summary(
            long requests,
            long allowed,
            long rejected,
            double allowedRate,
            double averageLatencyMs,
            Integer p50LatencyMs,
            Integer p95LatencyMs,
            long estimatedTokens,
            boolean estimatedTokensOnly
    ) {}

    public record PathMetric(
            @Schema(description = "Report path or grouping key.", example = "sales_summary")
            String path,
            @Schema(description = "Total report requests.", example = "120")
            long requests,
            @Schema(description = "Allowed requests.", example = "115")
            long allowed,
            @Schema(description = "Rejected requests.", example = "5")
            long rejected,
            @Schema(description = "Allowed request ratio from 0 to 1.", example = "0.9583")
            double allowedRate,
            @Schema(description = "Average latency in milliseconds.", example = "240.5")
            double averageLatencyMs,
            @Schema(description = "50th percentile latency in milliseconds.", example = "210")
            Integer p50LatencyMs,
            @Schema(description = "95th percentile latency in milliseconds.", example = "480")
            Integer p95LatencyMs,
            @Schema(description = "Estimated token count from stored prompt/SQL character counts.", example = "12500")
            long estimatedTokens
    ) {}

    /** Ops cards: last-24h activity + top intents (aggregates only, no Q/A text). */
    public record Highlights(
            @Schema(description = "Number of report requests in the last 24 hours.", example = "120")
            long last24hRequests,
            @Schema(description = "Number of rejected report requests in the last 24 hours.", example = "5")
            long last24hRejected,
            @Schema(description = "Rejected request ratio in the last 24 hours (0 to 1).", example = "0.0417")
            double last24hRejectedRate,
            @Schema(description = "Top intents by request count.")
            List<PathMetric> topIntents
    ) {}
}
