package com.orithos.modules.giftcard;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class GiftCardMovement {
    @Schema(description = "Primary movement identifier.", example = "8101")
    private Long id;
    @Schema(description = "Gift card identifier.")
    private Long giftCardId;
    @Schema(description = "Related sale identifier, when the movement came from a sale.")
    private Long saleId;
    @Schema(description = "Register identifier, when the movement happened at a register.")
    private Long registerId;
    @Schema(description = "Movement amount.", example = "50.00")
    private BigDecimal amount;
    @Schema(description = "Movement action, such as REDEEM or ISSUE.", example = "REDEEM")
    private String action;
    @Schema(description = "Movement timestamp.")
    private LocalDateTime timestamp;
    @Schema(description = "Gift card code included for movement display.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private String giftCardCode;
}
