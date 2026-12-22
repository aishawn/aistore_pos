package com.orithos.modules.ai.forecast;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AdminAccess;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Operator-triggered repair path for the daily publisher. A normal scheduled
 * run is idempotent; forcing a revision appends a new immutable version so a
 * late data correction can be compared with, rather than overwrite, the old.
 */
@RestController
@RequestMapping("/api/ai/forecast/store-sales/finalization")
public class StoreSalesForecastFinalizationController {
    private final StoreSalesForecastFinalizationService finalization;
    private final TenantContextFactory tenantFactory;

    public StoreSalesForecastFinalizationController(StoreSalesForecastFinalizationService finalization,
                                                     TenantContextFactory tenantFactory) {
        this.finalization = finalization;
        this.tenantFactory = tenantFactory;
    }

    @PostMapping
    public ApiResult<List<StoreSalesForecastFinalizationService.HorizonResult>> publish(
            @RequestParam(defaultValue = "false") boolean forceRevision) {
        AdminAccess.requireAdmin();
        TenantContext tenant = tenantFactory.fromSecurity();
        String trigger = forceRevision ? "MANUAL_REVISION" : "MANUAL_INITIAL";
        return ApiResult.ok(finalization.finalizeDaily(tenant, trigger, "user:" + tenant.userId(), forceRevision));
    }
}
