package com.orithos.modules.sale.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.orithos.common.LenientLongDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

/**
 * A finalise/tender request from the Sell pad: the cart plus the chosen tender.
 * The backend computes totals, change and completion — the client sends no money maths.
 */
@Data
public class CheckoutRequest {
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "Cashier user identifier.", example = "42")
    private Long userId;
    @JsonDeserialize(using = LenientLongDeserializer.class)
    @Schema(description = "Customer identifier.", example = "77")
    private Long customerId;
    /** When set, record another tender against an open (PENDING) sale instead of starting a new one. */
    @Schema(description = "Existing pending sale identifier to add a tender to.")
    private Long saleId;
    /** Tender label tapped on the pad, e.g. "EFTPOS VISA MasterCard" / "Exact Cash". */
    @Schema(description = "Tender label tapped on the pad.", example = "Exact Cash")
    private String tender;
    /** Amounts last confirmed by the till quote. Checkout rejects a stale quote. */
    @Schema(description = "Total amount confirmed by the till quote.", example = "24.99")
    private BigDecimal expectedTotal;
    @Schema(description = "GST amount confirmed by the till quote.", example = "2.27")
    private BigDecimal expectedGst;
    /** Amount for this tender. Null → assume the outstanding balance (or full total on first tender). */
    @Schema(description = "Amount for this tender; null means the outstanding balance.", example = "24.99")
    private BigDecimal tendered;
    /** Optional cash-out amount (Eftpos Cash Out). */
    @Schema(description = "Optional cash-out amount.")
    private BigDecimal cashout;
    @Schema(description = "Cart items.")
    private List<Item> items;

    @Data
    public static class Item {
        @JsonDeserialize(using = LenientLongDeserializer.class)
        @Schema(description = "Product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Product display name.")
        private String name;
        @Schema(description = "Quantity sold.", example = "2")
        private BigDecimal quantity;
        @Schema(description = "Unit price.", example = "12.50")
        private BigDecimal unitPrice;
        /** Optional cashier-applied line discount, quoted and validated by the server. */
        @Schema(description = "Optional cashier-applied line discount percentage.", example = "5.00")
        private BigDecimal discountPercent;
        /** Cashier-entered explanation for a manual line discount. */
        @Schema(description = "Cashier-entered explanation for a manual line discount.")
        private String discountReason;
        /**
         * Cents the till already showed for this line. When set, this is the
         * amount charged — {@code quantity × rounded unit price} can drift by a cent.
         */
        @Schema(description = "Line total already shown by the till; when set, this is the amount charged.",
                example = "23.75")
        private BigDecimal lineTotal;
        /** GST rate confirmed by the most recent server quote. */
        @Schema(description = "GST rate confirmed by the most recent server quote.", example = "0.10")
        private BigDecimal expectedTaxRate;
    }
}
