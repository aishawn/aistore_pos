package com.orithos.modules.ai.forecast;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** On-demand, evidence-grounded LLM explanation for the store-sales outlook. */
@RestController
@RequestMapping("/api/ai/forecast")
public class StoreSalesForecastExplanationController {
    private final StoreSalesForecastExplanationService service;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public StoreSalesForecastExplanationController(StoreSalesForecastExplanationService service,
                                                    TenantContextFactory tenantFactory,
                                                    PermissionAccess permissions) {
        this.service = service;
        this.tenantFactory = tenantFactory;
        this.permissions = permissions;
    }

    /**
     * POST is intentional: a cache miss can call a billed language model. The
     * forecast itself remains the read-only /store-sales GET endpoint.
     */
    @PostMapping("/store-sales/explanation")
    public ApiResult<StoreSalesForecastExplanationDtos.Response> explanation(
            @RequestParam(defaultValue = "7") int horizonDays,
            @RequestParam(required = false) String date) {
        permissions.requirePermission("reports.dashboard");
        LocalDate forecastDate = null;
        if (StringUtils.hasText(date)) {
            try {
                forecastDate = LocalDate.parse(date.trim());
            } catch (DateTimeParseException invalid) {
                throw new BusinessException("date must be an ISO date (yyyy-MM-dd).");
            }
        }
        return ApiResult.ok(service.explain(tenantFactory.fromSecurity(), horizonDays, forecastDate));
    }
}
