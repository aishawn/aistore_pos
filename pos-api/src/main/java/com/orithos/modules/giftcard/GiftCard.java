package com.orithos.modules.giftcard;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class GiftCard {
    @Schema(description = "Primary gift card identifier.", example = "8001")
    private Long id;
    @Schema(description = "Customer or client identifier associated with the card.")
    private Long clientId;
    @Schema(description = "Outlet that owns the card.")
    private Long outletId;
    @Schema(description = "Gift card code.", example = "GIFT-ONE")
    private String code;
    @Schema(description = "Original loaded amount.", example = "100.00")
    private BigDecimal originalAmount;
    @Schema(description = "Current remaining balance.", example = "50.00")
    private BigDecimal currentAmount;
    @Schema(description = "Expiry timestamp; null for no expiry.")
    private LocalDateTime expiry;
    @Schema(description = "Card status.", example = "ACTIVE",
            allowableValues = {"ACTIVE", "REDEEMED", "EXPIRED", "INACTIVE"})
    private String status;
}
