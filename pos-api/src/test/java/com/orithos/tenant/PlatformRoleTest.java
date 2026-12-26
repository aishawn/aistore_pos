package com.orithos.tenant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformRoleTest {

    @Test
    void supportCannotChangeLifecycleOrEraseData() {
        assertTrue(PlatformRole.SUPPORT.allows(PlatformPermission.STORE_READ));
        assertTrue(PlatformRole.SUPPORT.allows(PlatformPermission.SUPPORT_RESET));
        assertFalse(PlatformRole.SUPPORT.allows(PlatformPermission.STORE_WRITE));
        assertFalse(PlatformRole.SUPPORT.allows(PlatformPermission.DATA_OPERATION_REQUEST));
        assertFalse(PlatformRole.SUPPORT.allows(PlatformPermission.SUPPORT_SESSIONS));
    }

    @Test
    void onlyOwnersCanApproveOrManageOperators() {
        assertTrue(PlatformRole.OWNER.allows(PlatformPermission.DATA_OPERATION_APPROVE));
        assertTrue(PlatformRole.OWNER.allows(PlatformPermission.OPERATORS_MANAGE));
        assertFalse(PlatformRole.ADMIN.allows(PlatformPermission.DATA_OPERATION_APPROVE));
        assertFalse(PlatformRole.ADMIN.allows(PlatformPermission.OPERATORS_MANAGE));
    }

    @Test
    void auditorIsReadOnly() {
        assertTrue(PlatformRole.AUDITOR.allows(PlatformPermission.AUDIT_READ));
        assertTrue(PlatformRole.AUDITOR.allows(PlatformPermission.STORE_READ));
        assertFalse(PlatformRole.AUDITOR.allows(PlatformPermission.STORE_WRITE));
        assertFalse(PlatformRole.AUDITOR.allows(PlatformPermission.SUPPORT_RESET));
    }
}
