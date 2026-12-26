package com.orithos.modules.ai.replenishment;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AdminAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Administrator-only counterfactual replenishment evidence. Does not change live plan quantities.
 */
@RestController
@RequestMapping("/api/ai/forecast/replenishment-shadow")
public class ReplenishmentDecisionShadowController {
    private final ReplenishmentDecisionShadowService shadow;
    private final TenantContextFactory tenants;

    public ReplenishmentDecisionShadowController(ReplenishmentDecisionShadowService shadow,
            TenantContextFactory tenants) {
        this.shadow = shadow;
        this.tenants = tenants;
    }

    @PostMapping("/backfill")
    public ApiResult<List<ReplenishmentDecisionShadowService.RunOutcome>> backfill() {
        AdminAccess.requireAdmin();
        var tenant = tenants.fromSecurity();
        return ApiResult.ok(shadow.backfillForOutlet(tenant.requireOutletId()));
    }

    @GetMapping("/report")
    public ApiResult<ReplenishmentDecisionShadowService.Report> report(
            @RequestParam(defaultValue = "80") int limit) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(shadow.report(tenants.fromSecurity(), limit));
    }
}