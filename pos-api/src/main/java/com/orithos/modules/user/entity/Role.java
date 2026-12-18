package com.orithos.modules.user.entity;

import lombok.Data;

/** Maps to table role. managed_id is ADMIN|MANAGER|CLERK for fixed store roles. */
@Data
public class Role {
    private Long id;
    private String name;
    /** Fixed role code when managed; null for legacy custom roles. */
    @io.swagger.v3.oas.annotations.media.Schema(description = "Fixed role code (ADMIN, MANAGER or CLERK) when managed.")
    private String managedId;
}
