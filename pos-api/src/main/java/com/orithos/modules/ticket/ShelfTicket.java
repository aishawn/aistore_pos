package com.orithos.modules.ticket;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class ShelfTicket {
    private Long id;
    private Long productId;
    @Schema(description = "Outlet that owns this shelf ticket.", example = "1")
    private Long outletId;
    private Long userId;
    private LocalDateTime createdAt;
}
