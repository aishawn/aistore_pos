package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** Maps to table vendor_connection. */
@Data
public class VendorConnection {
    private Long id;
    private String name;
    @Schema(description = "Sender code for the vendor connection.")
    private String senderCode;
    @Schema(description = "Linked customer identifier.", example = "77")
    private Long customerId;
}
