package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class RegisterClosurePayment {
    @Schema(description = "Closure payment identifier.", example = "501")
    private Long id;
    @Schema(description = "Register closure identifier.", example = "301")
    private Long closureId;
    @Schema(description = "Payment method identifier.", example = "3")
    private Long paymentMethodId;
    @Schema(description = "Expected amount for this payment method.", example = "620.00")
    private BigDecimal expected;
    @Schema(description = "Received amount for this payment method.", example = "615.00")
    private BigDecimal received;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
}
