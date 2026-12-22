package com.orithos.modules.ai.replenishment;

import java.math.BigDecimal;
import java.util.List;

/** Request and response shapes for a human-approved native replenishment draft RFQ. */
public final class ReplenishmentApprovalDtos {
    private ReplenishmentApprovalDtos() { }

    public record LineRequest(
            Long productId,
            String name,
            String sku,
            BigDecimal quantity,
            BigDecimal suggestedQuantity,
            BigDecimal unitCost,
            String reason) { }

    public record CreateRequest(
            Long supplierId,
            Integer coverageDays,
            List<LineRequest> lines) { }

    /** One reviewed line, persisted as JSON for the server-side approval history. */
    public record LineView(
            long productId,
            String name,
            String sku,
            BigDecimal suggestedQuantity,
            BigDecimal orderedQuantity,
            BigDecimal unitCost,
            String reason) { }

    public record ApprovalView(
            long id,
            long purchaseOrderId,
            String invoiceNumber,
            long supplierId,
            String supplierName,
            int lineCount,
            BigDecimal totalUnits,
            String totalCost,
            String approvedByName,
            String createdAt,
            int coverageDays,
            String forecastVersion,
            String method,
            String planGeneratedAt,
            List<LineView> lines) { }

    /** Shape matches the existing draft-RFQ response so the page can switch over unchanged. */
    public record CreateResponse(
            long id,
            long approvalId,
            long purchaseOrderId,
            String name,
            String invoiceNumber,
            String supplier,
            String url,
            boolean auditSaved,
            boolean readbackVerified,
            boolean replayed,
            String warning) { }
}
