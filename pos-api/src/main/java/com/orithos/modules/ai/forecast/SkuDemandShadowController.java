package com.orithos.modules.ai.forecast;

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
 * Administrator-only monitoring/repair surface for the SKU demand shadow.
 * No endpoint here changes a forecast used by replenishment ordering.
 */
@RestController
@RequestMapping("/api/ai/forecast/sku-shadow")
public class SkuDemandShadowController {
    private final SkuDemandShadowService shadow;
    private final TenantContextFactory tenants;

    public SkuDemandShadowController(SkuDemandShadowService shadow, TenantContextFactory tenants) {
        this.shadow = shadow;
        this.tenants = tenants;
    }

    @PostMapping("/run")
    public ApiResult<List<SkuDemandShadowService.RunOutcome>> run() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(shadow.runSupportedHorizons(tenants.fromSecurity()));
    }

    @GetMapping("/report")
    public ApiResult<SkuDemandShadowService.Report> report(@RequestParam(defaultValue = "80") int limit) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(shadow.report(tenants.fromSecurity(), limit));
    }
}
