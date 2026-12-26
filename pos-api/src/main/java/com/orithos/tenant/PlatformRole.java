package com.orithos.tenant;

import java.util.Locale;
import java.util.Set;

/** Platform roles are deliberately narrower than the store ADMIN role. */
public enum PlatformRole {
    OWNER(Set.of(
            PlatformPermission.STORE_READ,
            PlatformPermission.STORE_WRITE,
            PlatformPermission.STORE_CREATE,
            PlatformPermission.USER_READ,
            PlatformPermission.SUPPORT_RESET,
            PlatformPermission.SUPPORT_SESSIONS,
            PlatformPermission.STORE_BREAK_GLASS,
            PlatformPermission.USAGE_READ,
            PlatformPermission.AUDIT_READ,
            PlatformPermission.OPERATIONS_READ,
            PlatformPermission.OPERATIONS_WRITE,
            PlatformPermission.CONFIG_WRITE,
            PlatformPermission.DATA_OPERATION_REQUEST,
            PlatformPermission.DATA_OPERATION_APPROVE,
            PlatformPermission.OPERATORS_MANAGE)),
    ADMIN(Set.of(
            PlatformPermission.STORE_READ,
            PlatformPermission.STORE_WRITE,
            PlatformPermission.STORE_CREATE,
            PlatformPermission.USER_READ,
            PlatformPermission.SUPPORT_RESET,
            PlatformPermission.SUPPORT_SESSIONS,
            PlatformPermission.USAGE_READ,
            PlatformPermission.AUDIT_READ,
            PlatformPermission.OPERATIONS_READ,
            PlatformPermission.OPERATIONS_WRITE,
            PlatformPermission.CONFIG_WRITE,
            PlatformPermission.DATA_OPERATION_REQUEST)),
    SUPPORT(Set.of(
            PlatformPermission.STORE_READ,
            PlatformPermission.USER_READ,
            PlatformPermission.SUPPORT_RESET,
            PlatformPermission.USAGE_READ,
            PlatformPermission.AUDIT_READ,
            PlatformPermission.OPERATIONS_READ)),
    AUDITOR(Set.of(
            PlatformPermission.STORE_READ,
            PlatformPermission.USAGE_READ,
            PlatformPermission.AUDIT_READ,
            PlatformPermission.OPERATIONS_READ));

    private final Set<String> permissions;

    PlatformRole(Set<String> permissions) {
        this.permissions = Set.copyOf(permissions);
    }

    public boolean allows(String permission) {
        return permission != null && permissions.contains(permission);
    }

    public Set<String> permissions() {
        return permissions;
    }

    public static PlatformRole parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
