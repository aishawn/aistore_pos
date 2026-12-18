package com.orithos.modules.sale;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A single tender recorded against a sale (row in {@code sale_payment}). */
@Data
public class SalePayment {
    @Schema(description = "Primary sale payment identifier.")
    private Long id;
    @Schema(description = "Sale identifier.")
    private Long saleId;
    @Schema(description = "Payment method identifier.")
    private Long paymentMethodId;
    /** Human tender label as tapped on the Sell pad, e.g. "EFTPOS VISA MasterCard". */
    @Schema(description = "Human tender label as tapped on the sell pad.")
    private String subtype;
    @Schema(description = "Register identifier.")
    private Long registerId;
    @Schema(description = "Outlet that owns the payment.")
    private Long outletId;
    @Schema(description = "Payment status.", example = "COMPLETED")
    private String status;
    @Schema(description = "Payment amount.", example = "25.00")
    private BigDecimal amount;
    @Schema(description = "Cash rounding applied to the payment.")
    private BigDecimal rounding;
    @Schema(description = "Cash-out amount paid with the payment.")
    private BigDecimal cashout;
    @Schema(description = "Payment processing timestamp.")
    private LocalDateTime processTime;
}
