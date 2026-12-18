package com.orithos.modules.customerpayment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Maps to table customer_payment. */
@Data
public class CustomerPayment {
    @Schema(description = "Outlet that owns this payment.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Primary customer payment identifier.", example = "3001")
    private Long id;
    @Schema(description = "Customer identifier.")
    private Long customerId;
    @Schema(description = "Payment method identifier.")
    private Long paymentMethodId;
    @Schema(description = "User who recorded the payment.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long userId;
    @Schema(description = "Register identifier.")
    private Long registerId;
    @Schema(description = "Payment reference or note.")
    private String reference;
    @Schema(description = "Payment status.", example = "COMPLETED",
            allowableValues = {"COMPLETED", "VOIDED"})
    private String status;
    @Schema(description = "Customer account balance before this payment.")
    private BigDecimal startBalance;
    @Schema(description = "Payment amount.", example = "25.00")
    private BigDecimal amount;
    @Schema(description = "Cash rounding applied to the payment.")
    private BigDecimal rounding;
    @Schema(description = "Payment timestamp.")
    private LocalDateTime timestamp;
    @Schema(description = "Related sale or refund identifier, when applicable.")
    private Long relatesToId;
    @Schema(description = "Cancellation timestamp for a voided payment.")
    private LocalDateTime cancelledAt;
    @Schema(description = "Payment method name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String paymentMethodName;
    @Schema(description = "User name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String userName;
}
