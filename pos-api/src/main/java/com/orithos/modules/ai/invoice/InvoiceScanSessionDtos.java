package com.orithos.modules.ai.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class InvoiceScanSessionDtos {
    private InvoiceScanSessionDtos() {}

    @Data
    public static class LineInput {
        @Schema(description = "Invoice line identifier.", example = "901")
        private Long id;
        @Schema(description = "Line description printed on the invoice.")
        private String description;
        @Schema(description = "Brand printed on the invoice line.")
        private String brand;
        @Schema(description = "Units per pack.", example = "6")
        private BigDecimal packQty;
        @Schema(description = "Number of cases or packs.", example = "4")
        private BigDecimal qtyCases;
        @Schema(description = "Unit price on the invoice line.", example = "75.00")
        private BigDecimal unitPrice;
        @Schema(description = "Line total on the invoice.", example = "300.00")
        private BigDecimal lineTotal;
        @Schema(description = "Matched Orithos product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Matched product display name.")
        private String productName;
        @Schema(description = "Product match status: unmatched, suggested, confirmed or skipped.",
                example = "suggested")
        private String matchStatus;
        @Schema(description = "Product match confidence.", example = "0.92")
        private BigDecimal confidence;
    }

    @Data
    public static class SaveRequest {
        @Schema(description = "Capture source: upload, camera, pdf or api; defaults to upload.", example = "upload")
        private String sourceType;
        @Schema(description = "Source filename.", example = "invoice.pdf")
        private String sourceFilename;
        @Schema(description = "Source content type.", example = "application/pdf")
        private String sourceContentType;
        @Schema(description = "Supplier name on the invoice.")
        private String supplierName;
        @Schema(description = "Supplier ABN on the invoice.", example = "12345678901")
        private String supplierAbn;
        @Schema(description = "Supplier invoice number.", example = "INV-2026-001")
        private String invoiceNumber;
        @Schema(description = "Invoice date.", example = "2026-12-18")
        private LocalDate invoiceDate;
        @Schema(description = "Payment due date.", example = "2026-12-31")
        private LocalDate dueDate;
        @Schema(description = "Invoice total payable including GST.", example = "1250.00")
        private BigDecimal totalPayable;
        @Schema(description = "GST amount included in the invoice total.", example = "113.64")
        private BigDecimal gstIncluded;
        @Schema(description = "Matched Orithos supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Outlet recorded for the scan.", example = "1")
        private Long outletId;
        @Schema(description = "Supplier-facing or invoice notes.")
        private String notes;
        @Schema(description = "Internal notes for staff.")
        private String internalNotes;
        @Schema(description = "Invoice lines to save.")
        private List<LineInput> lines = new ArrayList<>();
    }

    @Data
    public static class PatchRequest {
        @Schema(description = "Supplier name on the invoice.")
        private String supplierName;
        @Schema(description = "Supplier ABN on the invoice.", example = "12345678901")
        private String supplierAbn;
        @Schema(description = "Supplier invoice number.", example = "INV-2026-001")
        private String invoiceNumber;
        @Schema(description = "Invoice date.", example = "2026-12-18")
        private LocalDate invoiceDate;
        @Schema(description = "Payment due date.", example = "2026-12-31")
        private LocalDate dueDate;
        @Schema(description = "Invoice total payable including GST.", example = "1250.00")
        private BigDecimal totalPayable;
        @Schema(description = "GST amount included in the invoice total.", example = "113.64")
        private BigDecimal gstIncluded;
        @Schema(description = "Matched Orithos supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Outlet recorded for the scan.", example = "1")
        private Long outletId;
        @Schema(description = "Supplier-facing or invoice notes.")
        private String notes;
        @Schema(description = "Internal notes for staff.")
        private String internalNotes;
        @Schema(description = "Replacement invoice lines.")
        private List<LineInput> lines;
    }

    @Data
    public static class LinkPurchaseRequest {
        @Schema(description = "Linked Orithos purchase order identifier.", example = "501")
        private Long purchaseOrderId;
        @Schema(description = "Linked purchase order display name.")
        private String purchaseOrderName;
        @Schema(description = "Linked purchase receipt identifier.", example = "77")
        private Long receiptId;
        @Schema(description = "Linked purchase receipt display name.")
        private String receiptName;
        @Schema(description = "Link status: matched, po_created, received or failed.", example = "po_created")
        private String status;
    }

    @Data
    public static class LineView {
        @Schema(description = "Invoice line identifier.", example = "901")
        private Long id;
        @Schema(description = "Zero-based line position within the scan.", example = "0")
        private int lineIndex;
        @Schema(description = "Line description printed on the invoice.")
        private String description;
        @Schema(description = "Brand printed on the invoice line.")
        private String brand;
        @Schema(description = "Units per pack.", example = "6")
        private BigDecimal packQty;
        @Schema(description = "Number of cases or packs on the line.", example = "4")
        private BigDecimal qtyCases;
        @Schema(description = "Unit price on the invoice line.", example = "75.00")
        private BigDecimal unitPrice;
        @Schema(description = "Line total on the invoice.", example = "300.00")
        private BigDecimal lineTotal;
        @Schema(description = "Matched Orithos product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Matched product display name.")
        private String productName;
        @Schema(description = "Product match status: unmatched, suggested, confirmed or skipped.",
                example = "suggested")
        private String matchStatus;
        @Schema(description = "Product match confidence.", example = "0.92")
        private BigDecimal confidence;
    }

    @Data
    public static class SessionView {
        @Schema(description = "Invoice scan session identifier.", example = "501")
        private Long id;
        @Schema(description = "Workflow status: draft, matched, po_created, received or failed.", example = "draft")
        private String status;
        @Schema(description = "Capture source: upload, camera, pdf or api.", example = "upload")
        private String sourceType;
        @Schema(description = "Supplier name read from or entered for the invoice.")
        private String supplierName;
        @Schema(description = "Supplier ABN recorded for the invoice.", example = "12345678901")
        private String supplierAbn;
        @Schema(description = "Supplier invoice number.", example = "INV-2026-001")
        private String invoiceNumber;
        @Schema(description = "Invoice date.", example = "2026-12-18")
        private LocalDate invoiceDate;
        @Schema(description = "Payment due date.", example = "2026-12-31")
        private LocalDate dueDate;
        @Schema(description = "Invoice total payable including GST.", example = "1250.00")
        private BigDecimal totalPayable;
        @Schema(description = "GST amount included in the invoice total.", example = "113.64")
        private BigDecimal gstIncluded;
        @Schema(description = "Matched Orithos supplier identifier, when linked.", example = "9")
        private Long supplierId;
        @Schema(description = "Outlet recorded on the scan.", example = "1")
        private Long outletId;
        @Schema(description = "Linked Orithos purchase order identifier.", example = "501")
        private Long purchaseOrderId;
        @Schema(description = "Linked purchase order display name.")
        private String purchaseOrderName;
        @Schema(description = "Linked Orithos purchase receipt identifier.", example = "77")
        private Long receiptId;
        @Schema(description = "Linked purchase receipt display name.")
        private String receiptName;
        @Schema(description = "Uploaded source filename.", example = "invoice.pdf")
        private String sourceFilename;
        @Schema(description = "Uploaded source content type.", example = "application/pdf")
        private String sourceContentType;
        @Schema(description = "Supplier-facing or invoice notes.")
        private String notes;
        @Schema(description = "Internal notes for staff.")
        private String internalNotes;
        @Schema(description = "Other scan session identifiers that look like duplicate invoices.")
        private List<Long> duplicateIds = new ArrayList<>();
        @Schema(description = "Session creation timestamp.")
        private Instant createdAt;
        @Schema(description = "Last update timestamp.")
        private Instant updatedAt;
        @Schema(description = "Timestamp when the scan was confirmed or linked.")
        private Instant confirmedAt;
        @Schema(description = "Invoice lines.")
        private List<LineView> lines = new ArrayList<>();
    }

    @Data
    public static class ListResponse {
        private List<SessionView> items = new ArrayList<>();
        private long total;
        @Schema(description = "Maximum rows per page.", example = "50")
        private int limit;
        @Schema(description = "Row offset for pagination.", example = "0")
        private int offset;
    }
}
