package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Transferee {
    private Long id;
    private String name;
    private Long contactId;
    private Boolean orderAutomaticEmail;
    private String emailFormat;
    private Boolean sendOrdersToAccountsFlow;
    private LocalDateTime deletedAt;
    @Schema(description = "Outlet that owns this transferee.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
