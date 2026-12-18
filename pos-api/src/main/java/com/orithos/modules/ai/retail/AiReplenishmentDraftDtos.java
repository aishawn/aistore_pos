package com.orithos.modules.ai.retail;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** Request and response shapes for human-approved AI replenishment drafts. */
public final class AiReplenishmentDraftDtos {

    private AiReplenishmentDraftDtos() { }

    public record Request(
            @Schema(description = "AI replenishment recommendation identifier.")
            String recommendationId) { }

    public record DraftOrder(
            @Schema(description = "Draft purchase order identifier.", example = "501")
            Long id,
            @Schema(description = "Draft purchase order number.", example = "PO-2026-001")
            String invoiceNumber,
            @Schema(description = "Supplier identifier.", example = "9")
            Long supplierId,
            @Schema(description = "Supplier display name.")
            String supplierName,
            @Schema(description = "Number of lines in the draft.", example = "6")
            int lineCount,
            @Schema(description = "Total cost of the draft.", example = "300.00")
            String totalCost) { }

    public record Result(
            @Schema(description = "AI replenishment recommendation identifier that was approved.")
            String recommendationId,
            @Schema(description = "Idempotency-Key supplied by the caller.")
            String idempotencyKey,
            @Schema(description = "Draft creation status; COMPLETED on success.", example = "COMPLETED")
            String status,
            @Schema(description = "Recommendation as-of date used for the draft order date.", example = "2026-12-18")
            String asOf,
            @Schema(description = "User name or identifier that approved the draft.")
            String approvedBy,
            @Schema(description = "Timestamp when the draft was created.")
            String createdAt,
            @Schema(description = "Whether this response was replayed from an earlier request with the same Idempotency-Key.",
                    example = "false")
            boolean replayed,
            @Schema(description = "Number of recommendation lines included in the drafts.", example = "12")
            int includedLines,
            @Schema(description = "Number of draft purchase orders created, one per supplier.", example = "3")
            int supplierCount,
            @Schema(description = "Total units across the included lines.", example = "120")
            double totalUnits,
            @Schema(description = "Total value excluding GST across the included lines.", example = "1840.00")
            String totalValueExGst,
            @Schema(description = "Lines skipped by the top-100 draft limit.", example = "0")
            int skippedByLimit,
            @Schema(description = "Lines from lower-value supplier groups skipped by the first-pilot order limit.",
                    example = "0")
            int skippedByOrderLimit,
            @Schema(description = "Lines skipped because no usable landed or Shopfront cost is available.",
                    example = "1")
            int skippedNoCost,
            @Schema(description = "Lines skipped because the POS product or supplier mapping is missing.",
                    example = "0")
            int skippedUnmapped,
            @Schema(description = "Lines skipped because they are already marked Ordered or Ignored.",
                    example = "2")
            int skippedMarked,
            @Schema(description = "Lines skipped because they are not draftable.", example = "0")
            int skippedNotDraftable,
            @Schema(description = "Draft purchase orders created.")
            List<DraftOrder> orders,
            @Schema(description = "Human-readable messages describing the result and exclusions.")
            List<String> messages) {

        public Result replayed(boolean value) {
            return new Result(recommendationId, idempotencyKey, status, asOf, approvedBy, createdAt,
                    value, includedLines, supplierCount, totalUnits, totalValueExGst,
                    skippedByLimit, skippedByOrderLimit, skippedNoCost, skippedUnmapped, skippedMarked,
                    skippedNotDraftable, orders, messages);
        }
    }
}
