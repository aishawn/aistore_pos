package com.orithos.modules.user.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

/** Maps to table app_user. */
@Data
public class User {
    @Schema(description = "User identifier.", example = "42")
    private Long id;
    @Schema(description = "Store (vendor) identifier.", example = "55")
    private Long vendorId;
    @Schema(description = "Display name.")
    private String name;
    @Schema(description = "Login username.", example = "admin")
    private String username;
    @JsonIgnore
    @Schema(description = "BCrypt password hash; never serialized.")
    private String passwordHash;
    @Schema(description = "Email address.")
    private String email;
    @Schema(description = "Phone number.")
    private String phone;
    @Schema(description = "Avatar or profile image URL.")
    private String image;
    @Schema(description = "Assigned role identifier.", example = "2")
    private Long roleId;
    @Schema(description = "Whether the user is a store administrator.", example = "false")
    private Boolean isAdmin;
    @Schema(description = "Whether the user is a dedicated API user.", example = "false")
    private Boolean isApiUser;
    @Schema(description = "Theme preference, such as dark, light or system.", example = "system")
    private String darkMode;
    @Schema(description = "Dashboard preference.")
    private String dashboard;
    @Schema(description = "Whether a password reset is pending.", example = "false")
    private Boolean pendingPasswordReset;
    @Schema(description = "Current outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Soft-deletion timestamp; null when active.")
    private LocalDateTime deletedAt;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
}
