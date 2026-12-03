package com.orithos.modules.integration;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Read-only Shopfront → POS parity view for store administrators. */
@RestController
@RequestMapping("/api/sync-health")
public class SyncHealthController {
    private final SyncHealthService service;
    private final TenantContextFactory tenants;
    private final PermissionAccess permissions;

    public SyncHealthController(SyncHealthService service, TenantContextFactory tenants,
                                PermissionAccess permissions) {
        this.service = service;
        this.tenants = tenants;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<Map<String, Object>> snapshot() {
        permissions.requirePermission("reports.dashboard");
        return ApiResult.ok(service.snapshot(tenants.fromSecurity()));
    }
}
