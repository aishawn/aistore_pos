package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OrderReview {
    private Long id;
    private Long orderId;
    private String status;
    private String notes;
    private String data;
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns the reviewed purchase order.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
