package com.orithos.modules.analytics;

import com.orithos.common.ApiResult;
import com.orithos.modules.auth.OutletAccessService;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.user.UserService;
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
import java.util.List;

/**
 * Read-only analytics API. The vendor is always taken from the authenticated
 * principal. The store defaults to the principal's outlet; an explicit store
 * is accepted only after it is checked against that user's operable outlets.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsQueryService analytics;
    private final PermissionAccess permissions;
    private final OutletAccessService outletAccess;
    private final UserService users;

    public AnalyticsController(AnalyticsQueryService analytics, PermissionAccess permissions,
                               OutletAccessService outletAccess, UserService users) {
        this.analytics = analytics;
        this.permissions = permissions;
        this.outletAccess = outletAccess;
        this.users = users;
    }

    @GetMapping("/overview")
    public ApiResult<AnalyticsDtos.OverviewResponse> overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "none") String comparison,
            @RequestParam(required = false) Long outletId) {
        permissions.requirePermission("reports.dashboard");
        Long vendorId = CurrentUser.vendorId();
        if (!"none".equals(comparison) && !"previous_period".equals(comparison)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "comparison must be previous_period or none.");
        }
        long scopedOutletId = resolveOutlet(vendorId, outletId);
        try {
            return ApiResult.ok(analytics.overview(vendorId, scopedOutletId, from, to,
                    "previous_period".equals(comparison)));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    @GetMapping("/insights/overview")
    public ApiResult<AnalyticsContracts.InsightEnvelopeV1> insightOverview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "none") String comparison,
            @RequestParam(required = false) Long outletId) {
        permissions.requirePermission("reports.dashboard");
        Long vendorId = CurrentUser.vendorId();
        if (!"none".equals(comparison) && !"previous_period".equals(comparison)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "comparison must be previous_period or none.");
        }
        long scopedOutletId = resolveOutlet(vendorId, outletId);
        try {
            return ApiResult.ok(analytics.insightOverview(vendorId, scopedOutletId, from, to,
                    "previous_period".equals(comparison)));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    @GetMapping("/products")
    public ApiResult<AnalyticsContracts.ProductResultV1> products(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long outletId) {
        permissions.requirePermission("reports.dashboard");
        permissions.requirePermission("ai.report.cost");
        Long vendorId = CurrentUser.vendorId();
        long scopedOutletId = resolveOutlet(vendorId, outletId);
        try {
            return ApiResult.ok(analytics.products(vendorId, scopedOutletId, from, to, 10));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    /**
     * Cost/GST gap drill-down behind the product ranking quality warning.
     * Read-only and guarded by the same report and cost permissions as the
     * ranking it explains; the outlet is resolved against accessible stores.
     */
    @GetMapping("/products/data-quality")
    public ApiResult<AnalyticsContracts.DataQualityResultV1> productDataQuality(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long outletId,
            @RequestParam(required = false, defaultValue = "all") String issue,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "25") int pageSize) {
        permissions.requirePermission("reports.dashboard");
        permissions.requirePermission("ai.report.cost");
        Long vendorId = CurrentUser.vendorId();
        long scopedOutletId = resolveOutlet(vendorId, outletId);
        try {
            return ApiResult.ok(analytics.dataQuality(vendorId, scopedOutletId, from, to,
                    issue, productId, page, pageSize));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    @GetMapping("/outlets")
    public ApiResult<List<AnalyticsContracts.OutletOption>> outlets() {
        permissions.requirePermission("reports.dashboard");
        Long vendorId = CurrentUser.vendorId();
        return ApiResult.ok(operableOutlets(vendorId).stream()
                .filter(outlet -> outlet.getId() != null)
                .map(outlet -> new AnalyticsContracts.OutletOption(outlet.getId(), outlet.getName()))
                .toList());
    }

    private long resolveOutlet(Long vendorId, Long requestedOutletId) {
        Long assignedOutletId = requireReportContext(vendorId);
        long selected = requestedOutletId == null ? assignedOutletId : requestedOutletId;
        List<Outlet> allowed = operableOutlets(vendorId);
        if (!allowed.stream().anyMatch(outlet -> outlet.getId() != null && outlet.getId() == selected)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this outlet.");
        }
        return selected;
    }

    private List<Outlet> operableOutlets(Long vendorId) {
        Long userId = CurrentUser.id();
        if (vendorId == null || userId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        return outletAccess.listOperableOutlets(users.require(userId), vendorId);
    }

    private long requireReportContext(Long vendorId) {
        Long userId = CurrentUser.id();
        Long assignedOutletId = CurrentUser.outletId();
        if (vendorId == null || userId == null || assignedOutletId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        return assignedOutletId;
    }
}
