package com.orithos.modules.supplier;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class SupplierAdditionalContact {
    @Schema(description = "Primary additional-contact identifier.")
    private Long id;
    @Schema(description = "Supplier that owns this additional contact.")
    private Long supplierId;
    @JsonIgnore
    @Schema(description = "Outlet that owns the additional contact.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Additional contact name.")
    private String name;
    @Schema(description = "Additional contact email address.")
    private String email;
    @Schema(description = "Additional contact phone number.")
    private String phone;
    @Schema(description = "Display order among the supplier's additional contacts.")
    private Integer sortOrder;

    @Schema(description = "Whether the contact name, email and phone are all blank.")
    public boolean isBlank() {
        return isBlank(name) && isBlank(email) && isBlank(phone);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
