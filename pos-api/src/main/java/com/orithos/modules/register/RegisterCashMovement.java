package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class RegisterCashMovement {
    @Schema(description = "Cash movement identifier.", example = "501")
    private Long id;
    @Schema(description = "Register session identifier.", example = "501")
    private Long sessionId;
    @Schema(description = "Store (vendor) identifier.", example = "1")
    private Long vendorId;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "User identifier.", example = "42")
    private Long userId;
    @Schema(description = "Movement type: CASH_IN or CASH_OUT.", example = "CASH_IN")
    private String movementType;
    @Schema(description = "Movement amount.", example = "50.00")
    private BigDecimal amount;
    @Schema(description = "Reason for the movement.")
    private String reason;
    @Schema(description = "Idempotency key for the movement.")
    private String idempotencyKey;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
}
