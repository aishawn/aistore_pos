package com.orithos.modules.ticket;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
public class TicketTemplate {
    @Schema(description = "Ticket template identifier.", example = "301")
    private Long id;
    @Schema(description = "Template display name.")
    private String name;
    @Schema(description = "CSS styles for the ticket.")
    private String styles;
    @Schema(description = "Script that transforms ticket data.")
    private String transformationScript;
    @Schema(description = "Ticket width in template units.", example = "80.00")
    private BigDecimal width;
    @Schema(description = "Ticket height in template units.", example = "120.00")
    private BigDecimal height;
    @Schema(description = "Font configuration.")
    private String fonts;
    @Schema(description = "Tracked field names.")
    private String fieldsTracked;
    @Schema(description = "Additional template options.")
    private String options;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns this ticket template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
