package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Transferee {
    @Schema(description = "Transferee identifier.", example = "501")
    private Long id;
    @Schema(description = "Transferee display name.")
    private String name;
    @Schema(description = "Primary contact identifier.")
    private Long contactId;
    @Schema(description = "Whether orders are automatically emailed.", example = "false")
    private Boolean orderAutomaticEmail;
    @Schema(description = "Email format template.")
    private String emailFormat;
    @Schema(description = "Whether orders are sent through the accounts flow.", example = "false")
    private Boolean sendOrdersToAccountsFlow;
    @Schema(description = "Soft-deletion timestamp; null when active.")
    private LocalDateTime deletedAt;
    @Schema(description = "Outlet that owns this transferee.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
