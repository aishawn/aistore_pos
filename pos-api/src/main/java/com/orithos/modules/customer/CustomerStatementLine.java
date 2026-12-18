package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class CustomerStatementLine {
    @Schema(description = "Timestamp of the transaction.")
    private LocalDateTime occurredAt;
    @Schema(description = "Line description.")
    private String description;
    @Schema(description = "Line amount.", example = "24.99")
    private BigDecimal amount;
    /** CHARGE or PAYMENT */
    @Schema(description = "Line type: CHARGE or PAYMENT.", example = "CHARGE")
    private String lineType;
}
