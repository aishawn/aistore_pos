package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class RegisterSession {
    @Schema(description = "Register session identifier.", example = "501")
    private Long id;
    @Schema(description = "Store (vendor) identifier.", example = "1")
    private Long vendorId;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "User identifier that opened the session.", example = "42")
    private Long openedBy;
    @Schema(description = "Timestamp when the session opened.")
    private LocalDateTime openedAt;
    @Schema(description = "Opening cash float.", example = "200.00")
    private BigDecimal openingFloat;
    @Schema(description = "Idempotency key used when opening the session.")
    private String openIdempotencyKey;
    @Schema(description = "Timestamp when the session closed.")
    private LocalDateTime closedAt;
    @Schema(description = "Register closure identifier when closed.", example = "501")
    private Long closureId;
    @Schema(description = "Idempotency key used when closing the session.")
    private String closeIdempotencyKey;
    @Schema(description = "Hash of the close request used for idempotency.")
    private String closeRequestHash;
}
