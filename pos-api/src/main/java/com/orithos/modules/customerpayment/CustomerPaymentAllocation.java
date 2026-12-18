package com.orithos.modules.customerpayment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Maps to table customer_payment_allocation. */
@Data
public class CustomerPaymentAllocation {
    @Schema(description = "Primary allocation identifier.")
    private Long id;
    @Schema(description = "Customer payment identifier.")
    private Long paymentId;
    @Schema(description = "Sale identifier that receives the allocation.")
    private Long saleId;
    @Schema(description = "Amount allocated to the sale.", example = "10.00")
    private BigDecimal amount;
    @Schema(description = "Allocation creation timestamp.", accessMode = Schema.AccessMode.READ_ONLY)
    private LocalDateTime createdAt;
}
