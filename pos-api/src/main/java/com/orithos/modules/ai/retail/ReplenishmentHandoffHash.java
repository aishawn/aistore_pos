package com.orithos.modules.ai.retail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/**
 * Canonical SHA-256 of the POS-enriched READY replenishment handoff preview.
 * The operator approves exactly what was displayed: if the platform lines, POS
 * mappings or prices change between preview and approval, the hash changes and
 * the approval is rejected for a fresh review.
 */
public final class ReplenishmentHandoffHash {
    private ReplenishmentHandoffHash() { }

    public static String of(RetailReplenishmentHandoffDtos.Preview preview) {
        if (preview == null) {
            return null;
        }
        StringBuilder canonical = new StringBuilder("replenishment-handoff-preview-v1\n");
        append(canonical, preview.enabled());
        append(canonical, preview.state());
        append(canonical, preview.message());
        append(canonical, preview.tenantId());
        append(canonical, preview.storeId());
        append(canonical, preview.recommendationId());
        append(canonical, preview.asOf());
        append(canonical, preview.readinessMode());
        append(canonical, preview.executionOwner());
        append(canonical, preview.requiresPosApproval());
        append(canonical, preview.transmitted());
        append(canonical, preview.lineCount());
        List<RetailReplenishmentHandoffDtos.Line> lines = preview.lines() == null ? List.of() : preview.lines();
        append(canonical, lines.size());
        for (RetailReplenishmentHandoffDtos.Line line : lines) {
            append(canonical, line.skuId());
            append(canonical, line.name());
            append(canonical, line.posProductId());
            append(canonical, line.supplierId());
            append(canonical, line.posSupplierId());
            append(canonical, line.supplierName());
            append(canonical, line.suggestedUnits());
            append(canonical, line.unitCostExGst());
            append(canonical, line.orderValueExGst());
            append(canonical, line.purchaseUnit());
            append(canonical, line.unitsPerPurchaseUnit());
            append(canonical, line.leadTimeDays());
            append(canonical, line.leadTimeSource());
            append(canonical, line.leadTimeConfirmed());
            append(canonical, line.forecastModel());
            append(canonical, line.dataQuality());
            append(canonical, line.risk());
            append(canonical, line.policyVersion());
            List<String> issues = line.issues() == null ? List.of() : line.issues();
            append(canonical, issues.size());
            for (String issue : issues) {
                append(canonical, issue);
            }
            append(canonical, line.resolved());
        }
        List<String> warnings = preview.warnings() == null ? List.of() : preview.warnings();
        append(canonical, warnings.size());
        for (String warning : warnings) {
            append(canonical, warning);
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash the replenishment handoff preview.", error);
        }
    }

    /** Stamp READY previews only; non-ready states never carry an approvable checksum. */
    public static RetailReplenishmentHandoffDtos.Preview stamp(RetailReplenishmentHandoffDtos.Preview preview) {
        if (preview == null || !RetailReplenishmentHandoffDtos.STATE_READY.equals(preview.state())) {
            return preview;
        }
        return preview.withPreviewSha256(of(preview));
    }

    private static void append(StringBuilder builder, Object value) {
        if (value == null) {
            builder.append("-1:");
        } else {
            String text = String.valueOf(value);
            builder.append(text.length()).append(':').append(text);
        }
        builder.append('|');
    }
}
