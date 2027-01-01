package com.orithos.modules.ai.retail;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AdminAccess;
import com.orithos.security.PermissionAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only administrator benchmark for the retail-platform shadow run.
 *
 * <p>Platform pricing and replenishment comparisons are admin-only. The
 * operations ordering path is the native replenishment workspace, while price
 * review is the native price-suggestions queue. The endpoint never writes.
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
        AdminAccess.requireAdmin();
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        return ApiResult.ok(service.snapshot(context.vendorId(), context.currentOutletId(), refresh));
    }

    /**
     * Read-only preview of an approved V2 replenishment handoff. It resolves
     * POS ids for the operator but never approves a recommendation or drafts a
     * purchase order.
     */
    @GetMapping("/replenishment/handoff/{recommendationId}")
    public ApiResult<RetailReplenishmentHandoffDtos.Preview> replenishmentHandoffPreview(
            @PathVariable("recommendationId") String recommendationId) {
        AdminAccess.requireAdmin();
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        return ApiResult.ok(service.handoffPreview(context.vendorId(), context.currentOutletId(), recommendationId));
    }

    /**
     * Explicit operator approval of a pending platform recommendation. It only
     * changes the recommendation status in the platform; POS ordering remains a
     * separate action in the replenishment approval flow.
     */
    @PostMapping("/replenishment/handoff/{recommendationId}/approve")
    public ApiResult<RetailReplenishmentHandoffDtos.Preview> approveReplenishmentRecommendation(
            @PathVariable("recommendationId") String recommendationId) {
        AdminAccess.requireAdmin();
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        RetailShadowService.ApproveOutcome outcome =
                service.approveRecommendation(context.vendorId(), recommendationId);
        if (!outcome.ok() && outcome.status() != 409) {
            int code = outcome.status() == 0 ? 50301 : outcome.status() == 404 ? 40400 : 50210;
            throw new BusinessException(code, outcome.message());
        }
        RetailReplenishmentHandoffDtos.Preview preview =
                service.handoffPreview(context.vendorId(), context.currentOutletId(), recommendationId);
        if (RetailReplenishmentHandoffDtos.STATE_READY.equals(preview.state())) {
            return ApiResult.ok(preview);
        }
        if (!outcome.ok()) {
            throw new BusinessException(40900, outcome.message());
        }
        return ApiResult.ok(preview);
    }

    @PostMapping("/replenishment/drafts")
    public ApiResult<AiReplenishmentDraftDtos.Result> createDraft(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) AiReplenishmentDraftDtos.Request request) {
        permissions.requirePermission("stock.replenishment");
        // The platform shadow run is an administrator benchmark only. The single
        // operator ordering path is Stock → Replenishment (native Draft RFQ).
        throw new BusinessException(40900,
                "Platform shadow draft POs are read-only benchmark data. Create replenishment drafts from Stock → Replenishment.");
    }
}
