package com.orithos.modules.sale.dto;

import com.orithos.modules.sale.Sale;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

/** Result of a completed tender: the persisted sale and what to show the operator. */
@Data
public class CheckoutResponse {
    @Schema(description = "Persisted sale after this tender.")
    private Sale sale;
    @Schema(description = "Sale identifier.", example = "17")
    private Long saleId;
    @Schema(description = "Invoice or receipt identifier.", example = "INV-17")
    private String invoiceId;
    /** Resolved payment method name, e.g. "EFTPOS". */
    @Schema(description = "Resolved payment method name.", example = "EFTPOS")
    private String paymentMethod;
    /** Resolved tender type, e.g. "CASH" or "EFTPOS". */
    @Schema(description = "Resolved tender type.", example = "EFTPOS")
    private String tenderType;
    @Schema(description = "Amount due for this tender.", example = "25.00")
    private BigDecimal amountDue;
    /** GST included in the sale total. Shelf prices are GST-inclusive. */
    @Schema(description = "GST included in the sale total.")
    private BigDecimal gst;
    /** Sale total minus GST. */
    @Schema(description = "Sale total excluding GST.")
    private BigDecimal subtotalExGst;
    /** Cash rounding applied to this tender (nearest 5 cents). Zero for card. */
    @Schema(description = "Cash rounding applied to this tender; zero for card.")
    private BigDecimal rounding;
    /** Cash the customer must hand over for this tender, after 5c rounding. */
    @Schema(description = "Cash the customer must hand over after rounding.")
    private BigDecimal cashDue;
    /** Amount recorded for this tender. */
    @Schema(description = "Amount recorded for this tender.")
    private BigDecimal tendered;
    /** Change from this tender (cash over-payment). */
    @Schema(description = "Change returned from this tender.")
    private BigDecimal change;
    @Schema(description = "Cash-out amount included in this tender.")
    private BigDecimal cashout;
    /** Balance still owed after this tender. */
    @Schema(description = "Balance still owed after this tender.")
    private BigDecimal remaining;
    /** True once all tenders cover the sale total. */
    @Schema(description = "Whether all tenders now cover the sale total.")
    private boolean completed;
}
