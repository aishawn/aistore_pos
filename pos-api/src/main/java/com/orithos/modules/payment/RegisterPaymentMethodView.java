package com.orithos.modules.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class RegisterPaymentMethodView {
    @Schema(description = "Payment method identifier.", example = "3")
    private Long paymentMethodId;
    @Schema(description = "Payment method display name.", example = "Cash")
    private String name;
    @Schema(description = "Payment method type.", example = "CASH")
    private String type;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "Register display name.")
    private String registerName;
}
