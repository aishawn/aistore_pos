package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ProductCompetitionPrice {
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Competitor name.")
    private String competitor;
    private BigDecimal price;
    private LocalDateTime createdAt;
}
