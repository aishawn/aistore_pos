package com.orithos.modules.ai.retail;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Read-only POS-side preview of an approved retail-platform V2 replenishment
 * handoff. It resolves platform SKU and supplier identifiers to native POS
 * identifiers but never creates a draft purchase order or writes stock.
 */
public final class RetailReplenishmentHandoffDtos {
    public static final String STATE_READY = "READY";
    public static final String STATE_DISABLED = "DISABLED";
    public static final String STATE_UNAVAILABLE = "UNAVAILABLE";
    public static final String STATE_APPROVAL_REQUIRED = "APPROVAL_REQUIRED";
    public static final String STATE_NOT_EXECUTABLE = "NOT_EXECUTABLE";
    public static final String STATE_NO_DRAFTABLE_LINES = "NO_DRAFTABLE_LINES";
    public static final String STATE_NOT_FOUND = "NOT_FOUND";

    public static final String WARNING_POS_MAPPING_UNAVAILABLE = "POS_MAPPING_UNAVAILABLE";
    public static final String WARNING_UNMAPPED_PRODUCT_LINES = "UNMAPPED_PRODUCT_LINES";
    public static final String WARNING_UNMAPPED_SUPPLIER_LINES = "UNMAPPED_SUPPLIER_LINES";

    private RetailReplenishmentHandoffDtos() { }

    public record Preview(
            @Schema(description = "Whether the retail platform bridge is enabled for this store.")
            boolean enabled,
            @Schema(description = "Preview state: READY, DISABLED, UNAVAILABLE, APPROVAL_REQUIRED, NOT_FOUND, NOT_EXECUTABLE or NO_DRAFTABLE_LINES.")
            String state,
            @Schema(description = "Human-readable state message.")
            String message,
            String tenantId,
            String storeId,
            String recommendationId,
            String asOf,
            String readinessMode,
            String executionOwner,
            Boolean requiresPosApproval,
            Boolean transmitted,
            Integer lineCount,
            List<Line> lines,
            List<String> warnings,
            @Schema(description = "SHA-256 of the canonical READY handoff preview; the approval must echo it back.")
            String previewSha256) {
        public Preview(boolean enabled, String state, String message, String tenantId, String storeId,
                       String recommendationId, String asOf, String readinessMode, String executionOwner,
                       Boolean requiresPosApproval, Boolean transmitted, Integer lineCount, List<Line> lines,
                       List<String> warnings) {
            this(enabled, state, message, tenantId, storeId, recommendationId, asOf, readinessMode,
                    executionOwner, requiresPosApproval, transmitted, lineCount, lines, warnings, null);
        }

        public Preview withPreviewSha256(String hash) {
            return new Preview(enabled, state, message, tenantId, storeId, recommendationId, asOf,
                    readinessMode, executionOwner, requiresPosApproval, transmitted, lineCount, lines,
                    warnings, hash);
        }
    }

    public record Line(
            String skuId,
            String name,
            Long posProductId,
            String supplierId,
            Long posSupplierId,
            String supplierName,
            Double suggestedUnits,
            String unitCostExGst,
            String orderValueExGst,
            String purchaseUnit,
            Double unitsPerPurchaseUnit,
            Integer leadTimeDays,
            String leadTimeSource,
            Boolean leadTimeConfirmed,
            String forecastModel,
            String dataQuality,
            String risk,
            String policyVersion,
            List<String> issues,
            boolean resolved) { }
}
