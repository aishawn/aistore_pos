package com.orithos.modules.ticket;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class TicketTemplatePage {
    @Schema(description = "Ticket template page identifier.", example = "501")
    private Long id;
    @Schema(description = "Parent ticket template identifier.", example = "301")
    private Long ticketTemplateId;
    @Schema(description = "Page display name.")
    private String name;
    @Schema(description = "Number of horizontal panels per page.", example = "2")
    private Integer horizontalPanels;
    @Schema(description = "Number of vertical panels per page.", example = "3")
    private Integer verticalPanels;
    @Schema(description = "Page width in template units.", example = "210.00")
    private BigDecimal pageWidth;
    @Schema(description = "Page height in template units.", example = "297.00")
    private BigDecimal pageHeight;
    @Schema(description = "Page margin in template units.", example = "5.00")
    private String pageMargin;
    @Schema(description = "Horizontal spacing between panels in template units.", example = "3.00")
    private BigDecimal horizontalPanelSpacing;
    @Schema(description = "Vertical spacing between panels in template units.", example = "3.00")
    private BigDecimal verticalPanelSpacing;
    @Schema(description = "Cutting width in template units.", example = "0.50")
    private BigDecimal cuttingWidth;
    @Schema(description = "Outlet that owns this ticket template page.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
