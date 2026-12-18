package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class CustomerStatement {
    @Schema(description = "Customer identifier.", example = "77")
    private Long customerId;
    @Schema(description = "Customer display name.")
    private String customerName;
    @Schema(description = "Customer company name.")
    private String company;
    @Schema(description = "Balance at the start of the statement period.", example = "120.00")
    private BigDecimal openingBalance;
    @Schema(description = "Balance at the end of the statement period.", example = "80.00")
    private BigDecimal closingBalance;
    @Schema(description = "Current amount owing.", example = "80.00")
    private BigDecimal currentOwing;
    @Schema(description = "Statement lines.")
    private List<CustomerStatementLine> lines;
}
