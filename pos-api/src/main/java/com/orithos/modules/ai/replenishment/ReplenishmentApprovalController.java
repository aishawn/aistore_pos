package com.orithos.modules.ai.replenishment;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AdminAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Server-side audit and single approval entry for native replenishment draft RFQs. */
@RestController
@RequestMapping("/api/replenishment/approvals")
public class ReplenishmentApprovalController {
    private final ReplenishmentApprovalService service;
    private final ReplenishmentHandoffApprovalService handoffApprovalService;
    private final TenantContextFactory tenantContextFactory;
    private final PermissionAccess permissions;

    public ReplenishmentApprovalController(ReplenishmentApprovalService service,
                                           ReplenishmentHandoffApprovalService handoffApprovalService,
                                           TenantContextFactory tenantContextFactory,
                                           PermissionAccess permissions) {
        this.service = service;
        this.handoffApprovalService = handoffApprovalService;
        this.tenantContextFactory = tenantContextFactory;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<ReplenishmentApprovalDtos.ApprovalView>> recent(
            @RequestParam(defaultValue = "8") int limit) {
        permissions.requirePermission("stock.replenishment");
        TenantContext tenant = tenantContextFactory.fromSecurity();
        return ApiResult.ok(service.recent(tenant, limit));
    }

    @PostMapping
    public ApiResult<ReplenishmentApprovalDtos.CreateResponse> create(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody ReplenishmentApprovalDtos.CreateRequest request,
            HttpServletRequest httpRequest) {
        permissions.requirePermission("stock.replenishment");
        TenantContext tenant = tenantContextFactory.fromSecurity();
        AuthUser actor = CurrentUser.get();
        String origin = request == null || request.origin() == null ? null : request.origin().trim();
        if ("AI_V2".equals(origin)) {
            // Creating a purchase draft from an AI recommendation is an admin decision.
            AdminAccess.requireAdmin();
            return ApiResult.ok(handoffApprovalService.create(
                    tenant, actor, idempotencyKey, requestHost(httpRequest), request));
        }
        return ApiResult.ok(service.create(tenant, actor, idempotencyKey, requestHost(httpRequest), request));
    }

    private static String requestHost(HttpServletRequest request) {
        String host = request.getHeader("x-forwarded-host");
        if (host == null || host.isBlank()) host = request.getHeader("host");
        if (host != null && host.contains(",")) host = host.split(",")[0].trim();
        return host;
    }
}
