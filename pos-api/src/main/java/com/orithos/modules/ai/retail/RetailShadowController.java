package com.orithos.modules.ai.retail;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only dashboard entry for the retail-platform shadow run.
 *
 * <p>Gated by the existing {@code stock.replenishment} permission so no new
 * permission row or migration is required. The endpoint never writes.
 */
@RestController
@RequestMapping("/api/ai/retail")
public class RetailShadowController {

    private final RetailShadowService service;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public RetailShadowController(RetailShadowService service, TenantContextFactory tenantFactory,
                                  PermissionAccess permissions) {
        this.service = service;
        this.tenantFactory = tenantFactory;
        this.permissions = permissions;
    }

    @GetMapping("/shadow")
    public ApiResult<RetailShadowDtos.Snapshot> shadow(
            @RequestParam(name = "refresh", defaultValue = "false") boolean refresh) {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        return ApiResult.ok(service.snapshot(context.vendorId(), context.currentOutletId(), refresh));
    }
}
