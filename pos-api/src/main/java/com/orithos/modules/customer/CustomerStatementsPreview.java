package com.orithos.modules.customer;

import com.orithos.modules.config.Statement;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class CustomerStatementsPreview {
    @Schema(description = "Statement template used for the preview.")
    private Statement template;
    @Schema(description = "Preview period start date.", example = "2026-11-01")
    private LocalDate startDate;
    @Schema(description = "Preview period end date.", example = "2026-12-18")
    private LocalDate endDate;
    @Schema(description = "Customer statement rows for the preview period.")
    private List<CustomerStatement> statements;
}
