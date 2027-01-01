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
 * Read-only supplier lead-time work queue for the replenishment workspace.
 * Any lead-time edit still happens through the normal POS supplier form.
 */
@RestController
@RequestMapping("/api/replenishment/lead-time-backlog")
public class ReplenishmentLeadTimeBacklogController {

    private final RetailShadowService service;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public ReplenishmentLeadTimeBacklogController(RetailShadowService service,
                                                  TenantContextFactory tenantFactory,
                                                  PermissionAccess permissions) {
        this.service = service;
        this.tenantFactory = tenantFactory;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<RetailLeadTimeBacklogDtos.Backlog> backlog(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        return ApiResult.ok(service.leadTimeBacklog(context.vendorId(), context.currentOutletId(), limit));
    }
}
