package com.orithos.modules.ai.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class InvoiceScanResponse {
    @Schema(description = "Suggested Orithos supplier identifier.", example = "9")
    private Long supplierId;
    @Schema(description = "Supplier name extracted from the invoice.")
    private String supplierName;
    @Schema(description = "Supplier ABN extracted from the invoice.", example = "12345678901")
    private String supplierAbn;
    @Schema(description = "Supplier website extracted from the invoice.")
    private String supplierWebsite;
    @Schema(description = "Whether the caller should create a supplier for this invoice.", example = "false")
    private boolean createSupplier;
    @Schema(description = "Destination outlet identifier for the resulting purchase order.", example = "1")
    private Long toId;
    @Schema(description = "Invoice number extracted from the invoice.", example = "INV-2026-001")
    private String invoiceNumber;
    @Schema(description = "Invoice date.", example = "2026-12-18")
    private LocalDate invoiceDate;
    @Schema(description = "Payment due date.", example = "2026-12-31")
    private LocalDate dueDate;
    @Schema(description = "Customer name printed on the invoice.")
    private String customerName;
    @Schema(description = "Customer address printed on the invoice.")
    private String customerAddress;
    @Schema(description = "Attention or contact line printed on the invoice.")
    private String attn;
    @Schema(description = "Phone number printed on the invoice.")
    private String phone;
    @Schema(description = "Delivery fee extracted from the invoice.", example = "15.00")
    private BigDecimal deliveryFee;
    @Schema(description = "GST amount included in the invoice total.", example = "113.64")
    private BigDecimal gstIncluded;
    @Schema(description = "Invoice total payable including GST.", example = "1250.00")
    private BigDecimal totalPayable;
    @Schema(description = "Total delivered cases extracted from the invoice.", example = "12")
    private BigDecimal totalCases;
    @Schema(description = "Notes for the resulting order.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
    @Schema(description = "Extracted invoice lines.")
    private List<InvoiceScanLine> lines = new ArrayList<>();
}
