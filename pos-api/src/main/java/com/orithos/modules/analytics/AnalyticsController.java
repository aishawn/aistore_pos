package com.orithos.modules.analytics;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

/**
 * Read-only analytics API. The vendor and outlet are always taken from the
 * authenticated principal; this endpoint has no tenant or store parameter.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsQueryService analytics;
    private final PermissionAccess permissions;

    public AnalyticsController(AnalyticsQueryService analytics, PermissionAccess permissions) {
        this.analytics = analytics;
        this.permissions = permissions;
    }

    @GetMapping("/overview")
    public ApiResult<AnalyticsDtos.OverviewResponse> overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "none") String comparison) {
        permissions.requirePermission("reports.dashboard");
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        if (!"none".equals(comparison) && !"previous_period".equals(comparison)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "comparison must be previous_period or none.");
        }
        try {
            return ApiResult.ok(analytics.overview(vendorId, outletId, from, to,
                    "previous_period".equals(comparison)));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }
}
