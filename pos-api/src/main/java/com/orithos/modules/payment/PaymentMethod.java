package com.orithos.modules.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class PaymentMethod {
    @Schema(description = "Payment method identifier.", example = "3")
    private Long id;
    @Schema(description = "Payment method display name.", example = "Cash")
    private String name;
    @Schema(description = "Payment method type.", example = "CASH")
    private String type;
    @Schema(description = "Surcharge configured for this payment method.", example = "0.00")
    private BigDecimal surcharge;
    @Schema(description = "Whether the cash drawer always opens for this method.", example = "true")
    private Boolean alwaysOpenDrawer;
    @Schema(description = "Whether a receipt always prints for this method.", example = "false")
    private Boolean alwaysPrint;
    @Schema(description = "Whether cash rounding applies to this method.", example = "true")
    private Boolean useRounding;
    @Schema(description = "Whether the exact amount is the default payment.", example = "true")
    private Boolean defaultPayExact;
    @Schema(description = "Tender button background colour.", example = "#0f172a")
    private String backgroundColour;
    @Schema(description = "Tender button text colour.", example = "#ffffff")
    private String textColour;
    @Schema(description = "Outlet that owns the payment method.", example = "1")
    private Long outletId;
}
