package com.orithos.modules.ai.retail;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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
    private final AiReplenishmentDraftService draftService;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public RetailShadowController(RetailShadowService service, AiReplenishmentDraftService draftService,
                                  TenantContextFactory tenantFactory, PermissionAccess permissions) {
        this.service = service;
        this.draftService = draftService;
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

    @PostMapping("/replenishment/drafts")
    public ApiResult<AiReplenishmentDraftDtos.Result> createDraft(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) AiReplenishmentDraftDtos.Request request) {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        Long outletId = context.currentOutletId();
        if (outletId == null) {
            throw new BusinessException(40010, "Select a store before creating a draft PO.");
        }
        AuthUser approver = CurrentUser.get();
        return ApiResult.ok(draftService.create(
                context.vendorId(),
                outletId,
                idempotencyKey,
                request == null ? null : request.recommendationId(),
                approver));
    }
}
