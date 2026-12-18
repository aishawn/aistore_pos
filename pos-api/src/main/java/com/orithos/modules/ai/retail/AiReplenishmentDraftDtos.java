package com.orithos.modules.ai.retail;

import java.util.List;

/** Request and response shapes for human-approved AI replenishment drafts. */
public final class AiReplenishmentDraftDtos {

    private AiReplenishmentDraftDtos() { }

    public record Request(String recommendationId) { }

    public record DraftOrder(
            Long id,
            String invoiceNumber,
            Long supplierId,
            String supplierName,
            int lineCount,
            String totalCost) { }

    public record Result(
            String recommendationId,
            String idempotencyKey,
            String status,
            String asOf,
            String approvedBy,
            String createdAt,
            boolean replayed,
            int includedLines,
            int supplierCount,
            double totalUnits,
            String totalValueExGst,
            int skippedByLimit,
            int skippedNonLanded,
            int skippedUnmapped,
            int skippedMarked,
            int skippedNotDraftable,
            List<DraftOrder> orders,
            List<String> messages) {

        public Result replayed(boolean value) {
            return new Result(recommendationId, idempotencyKey, status, asOf, approvedBy, createdAt,
                    value, includedLines, supplierCount, totalUnits, totalValueExGst,
                    skippedByLimit, skippedNonLanded, skippedUnmapped, skippedMarked,
                    skippedNotDraftable, orders, messages);
        }
    }
}
