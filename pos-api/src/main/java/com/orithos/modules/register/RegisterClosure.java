package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class RegisterClosure {
    @Schema(description = "Register closure identifier.", example = "501")
    private Long id;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "Outlet that owns the closure.", example = "1")
    private Long outletId;
    @Schema(description = "User that closed the register.", example = "42")
    private Long userId;
    @Schema(description = "Net cash movement during the session (cash in minus cash out).", example = "120.00")
    private BigDecimal movement;
    @Schema(description = "Expected cash total at close.", example = "950.00")
    private BigDecimal totalExpected;
    @Schema(description = "Counted cash total at close.", example = "945.00")
    private BigDecimal totalReceived;
    @Schema(description = "Number of transactions in the session.", example = "189")
    private Integer totalTransactions;
    @Schema(description = "Total surcharge collected in the session.", example = "12.50")
    private BigDecimal totalSurcharge;
    @Schema(description = "Timestamp when the register was opened.")
    private LocalDateTime openedAt;
    @Schema(description = "Timestamp when the register was closed.")
    private LocalDateTime closedAt;
    @Schema(description = "Closure note.")
    private String note;
    @Schema(description = "Payment totals recorded for the closure.")
    private List<RegisterClosurePayment> payments;
}
