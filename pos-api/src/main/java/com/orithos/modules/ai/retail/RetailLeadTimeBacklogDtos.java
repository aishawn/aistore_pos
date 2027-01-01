package com.orithos.modules.ai.retail;

import java.util.List;
import java.util.Map;

/**
 * Read-only supplier lead-time backlog from the retail platform. POS resolves
 * the platform supplier ids to native POS supplier ids so the operator can open
 * the normal supplier edit form. No lead time is written from here.
 */
public final class RetailLeadTimeBacklogDtos {
    public static final String STATE_DISABLED = "DISABLED";
    public static final String STATE_UNAVAILABLE = "UNAVAILABLE";
    public static final String STATE_READY = "READY";

    private RetailLeadTimeBacklogDtos() { }

    public record Backlog(
            boolean enabled,
            String state,
            String message,
            String tenantId,
            String storeId,
            String generatedAt,
            ReportSummary summary,
            List<Supplier> suppliers,
            Integer limit,
            boolean suppliersTruncated,
            List<String> warnings) { }

    public record ReportSummary(
            int supplierCount,
            int unresolvedSupplierCount,
            Map<String, Integer> supplierStatusCounts,
            int productTerms,
            int confirmedProductTerms,
            int unconfirmedProductTerms,
            int missingLeadTimeProductTerms,
            int recentlySoldProductTerms,
            int recentlySoldUnresolvedProductTerms) { }

    public record Supplier(
            String supplierId,
            String supplierName,
            Long posSupplierId,
            boolean mapped,
            String status,
            int productTerms,
            int confirmedProductTerms,
            int unconfirmedProductTerms,
            int missingLeadTimeProductTerms,
            int unresolvedProductTerms,
            int recentlySoldProductTerms,
            int recentlySoldUnresolvedProductTerms,
            Map<String, Integer> leadTimeSources,
            List<Integer> rawLeadTimeDays,
            List<String> sampleUnresolvedSkus) { }
}
