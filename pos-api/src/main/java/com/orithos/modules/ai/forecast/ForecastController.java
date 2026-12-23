package com.orithos.modules.ai.forecast;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/forecast")
public class ForecastController {
    private final ForecastService service;
    private final StoreSalesForecastService storeSalesService;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public ForecastController(ForecastService service, StoreSalesForecastService storeSalesService,
                              TenantContextFactory tenantFactory,
                              PermissionAccess permissions) {
        this.service = service; this.storeSalesService = storeSalesService;
        this.tenantFactory = tenantFactory; this.permissions = permissions;
    }

    @PostMapping("/sales")
    public ApiResult<ForecastDtos.Response> sales(@RequestParam(defaultValue = "14") int horizonDays) {
        permissions.requirePermission("ai.report.query");
        return ApiResult.ok(service.forecast(tenantFactory.fromSecurity(), horizonDays));
    }

    /**
     * Transparent, store-level outlook for Reports and the Dashboard card.
     * It intentionally uses the reporting permission rather than an AI-agent
     * permission: the calculation is deterministic ledger arithmetic.
     */
    @GetMapping("/store-sales")
    public ApiResult<StoreSalesForecastDtos.Response> storeSales(
            @RequestParam(defaultValue = "7") int horizonDays) {
        permissions.requirePermission("reports.dashboard");
        return ApiResult.ok(storeSalesService.forecast(tenantFactory.fromSecurity(), horizonDays));
    }

    /**
     * Reconstructed walk-forward history for the current best store model.
     * Read-only: it does not create a forecast publication or change the ledger.
     */
    @GetMapping("/store-sales/backtest")
    public ApiResult<StoreSalesForecastDtos.BacktestHistory> storeSalesBacktest(
            @RequestParam(defaultValue = "7") int horizonDays) {
        permissions.requirePermission("reports.dashboard");
        return ApiResult.ok(storeSalesService.backtestHistory(tenantFactory.fromSecurity(), horizonDays));
    }

    /** Legacy per-product provider baseline. The product UI uses /store-sales. */
    @PostMapping("/revenue")
    public ApiResult<ForecastDtos.RevenueResponse> revenue(@RequestParam(defaultValue = "14") int horizonDays) {
        permissions.requirePermission("ai.report.query");
        return ApiResult.ok(service.revenueForecast(tenantFactory.fromSecurity(), horizonDays));
    }
}
