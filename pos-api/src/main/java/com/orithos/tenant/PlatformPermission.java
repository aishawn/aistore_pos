package com.orithos.tenant;

/** Capability names checked against the live platform-operator role. */
public final class PlatformPermission {
    public static final String STORE_READ = "platform.store.read";
    public static final String STORE_WRITE = "platform.store.write";
    public static final String STORE_CREATE = "platform.store.create";
    public static final String USER_READ = "platform.user.read";
    public static final String SUPPORT_RESET = "platform.support.reset";
    public static final String SUPPORT_SESSIONS = "platform.support.sessions";
    public static final String STORE_BREAK_GLASS = "platform.store.break-glass";
    public static final String USAGE_READ = "platform.usage.read";
    public static final String AUDIT_READ = "platform.audit.read";
    public static final String OPERATIONS_READ = "platform.operations.read";
    public static final String OPERATIONS_WRITE = "platform.operations.write";
    public static final String CONFIG_WRITE = "platform.config.write";
    public static final String DATA_OPERATION_REQUEST = "platform.data.request";
    public static final String DATA_OPERATION_APPROVE = "platform.data.approve";
    public static final String OPERATORS_MANAGE = "platform.operators.manage";

    private PlatformPermission() {
    }
}
