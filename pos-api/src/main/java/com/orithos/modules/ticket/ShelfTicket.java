package com.orithos.modules.ticket;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class ShelfTicket {
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Outlet that owns this shelf ticket.", example = "1")
    private Long outletId;
    @Schema(description = "User identifier.", example = "42")
    private Long userId;
    private LocalDateTime createdAt;
}
