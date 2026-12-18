package com.orithos.modules.report;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import com.orithos.security.CurrentUser;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Saved report CRUD plus POST /api/reports which runs real aggregates via {@link ReportQueryService}.
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final RedisTemplate<String, Object> redis;
    private final ReportMapper reportMapper;
    private final ReportQueryService reportQueryService;
    private final ShopfrontPurchaseReportService shopfrontPurchaseReportService;
    private final TenantContextFactory tenantContextFactory;
    private final PermissionAccess permissionAccess;
    private final ProfitLeakService profitLeakService;

    public ReportController(RedisTemplate<String, Object> redis, ReportMapper reportMapper,
                            ReportQueryService reportQueryService,
                            ShopfrontPurchaseReportService shopfrontPurchaseReportService,
                            TenantContextFactory tenantContextFactory,
                            PermissionAccess permissionAccess,
                            ProfitLeakService profitLeakService) {
        this.redis = redis;
        this.reportMapper = reportMapper;
        this.reportQueryService = reportQueryService;
        this.shopfrontPurchaseReportService = shopfrontPurchaseReportService;
        this.tenantContextFactory = tenantContextFactory;
        this.permissionAccess = permissionAccess;
        this.profitLeakService = profitLeakService;
    }

    @GetMapping("/daily-sales")
    public ApiResult<DailySalesReport> dailySales() {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        Long outletId = tenant.requireOutletId();
        LocalDate today = reportQueryService.today(tenant.vendorId());
        if (outletId == null) {
            return ApiResult.ok(DailySalesReport.of(today, null, null, 0));
        }
        return ApiResult.ok(reportQueryService.dailySales(outletId, today));
    }

    /** Products priced below their verified cost, loss-making lines and refund drift. */
    @GetMapping("/profit-leaks")
    public ApiResult<Map<String, Object>> profitLeaks(@RequestParam(required = false) Integer days) {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        return ApiResult.ok(profitLeakService.review(tenant, days == null ? 28 : days));
    }

    @GetMapping("/native-overview")
    public ApiResult<Map<String, Object>> nativeOverview(
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String period) {
        if (!permissionAccess.hasPermission("reports.dashboard")) {
            permissionAccess.requirePermission("sell.checkout");
        }
        Long outletId = CurrentUser.outletId();
        Long vendorId = CurrentUser.vendorId();
        if (outletId == null || vendorId == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        if ("this_week".equals(period) && from == null && to == null) {
            to = reportQueryService.today(vendorId);
            from = reportQueryService.weekStart(to, vendorId);
        } else if (period != null || from == null || to == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Choose a period or an explicit date range.");
        }
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 365) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Choose a valid range of up to 366 days.");
        }
        return ApiResult.ok(reportQueryService.nativeOverview(vendorId, outletId, from, to));
    }

    @GetMapping("/native-sales-history")
    public ApiResult<Map<String, Object>> nativeSalesHistory(@RequestParam LocalDate from,
                                                              @RequestParam LocalDate to) {
        permissionAccess.requirePermission("reports.dashboard");
        Long outletId = CurrentUser.outletId();
        Long vendorId = CurrentUser.vendorId();
        if (outletId == null || vendorId == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 800) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Choose a valid range of up to 801 days.");
        }
        return ApiResult.ok(reportQueryService.nativeSalesHistory(vendorId, outletId, from, to));
    }

    @GetMapping("/purchase")
    public ApiResult<Map<String, Object>> nativePurchaseReport(@RequestParam LocalDate from,
                                                                @RequestParam LocalDate to,
                                                                @RequestParam(defaultValue = "outlet") String groupBy) {
        permissionAccess.requirePermission("reports.dashboard");
        Long outletId = CurrentUser.outletId();
        Long vendorId = CurrentUser.vendorId();
        if (outletId == null || vendorId == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "A store outlet is required.");
        }
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Choose a purchase report range of up to 367 calendar days.");
        }
        return ApiResult.ok(shopfrontPurchaseReportService.purchaseReport(vendorId, outletId, from, to, groupBy));
    }

    @GetMapping("/weekly-sales")
    public ApiResult<List<DailySalesReport>> weeklySales() {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        Long outletId = tenant.requireOutletId();
        LocalDate today = reportQueryService.today(tenant.vendorId());
        if (outletId == null) {
            return ApiResult.ok(ReportQueryService.weekThrough(today,
                    reportQueryService.weekStart(today, tenant.vendorId())));
        }
        return ApiResult.ok(reportQueryService.weeklySales(outletId, today));
    }

    @GetMapping("/last-week-sales")
    public ApiResult<DailySalesReport> lastWeekSales() {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        Long outletId = tenant.requireOutletId();
        if (outletId == null) {
            return ApiResult.ok(ReportQueryService.lastWeekEmpty());
        }
        return ApiResult.ok(reportQueryService.lastWeekSales(outletId,
                reportQueryService.today(tenant.vendorId())));
    }

    @GetMapping("/last-month-sales")
    public ApiResult<DailySalesReport> lastMonthSales() {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        Long outletId = tenant.requireOutletId();
        if (outletId == null) {
            return ApiResult.ok(ReportQueryService.lastMonthEmpty());
        }
        return ApiResult.ok(reportQueryService.lastMonthSales(outletId,
                reportQueryService.today(tenant.vendorId())));
    }

    @GetMapping("/this-month-sales")
    public ApiResult<List<DailySalesReport>> thisMonthSales() {
        permissionAccess.requirePermission("reports.dashboard");
        var tenant = tenantContextFactory.fromSecurity();
        Long outletId = tenant.requireOutletId();
        LocalDate today = reportQueryService.today(tenant.vendorId());
        if (outletId == null) {
            return ApiResult.ok(ReportQueryService.thisMonthThroughToday(today));
        }
        return ApiResult.ok(reportQueryService.thisMonthSales(outletId, today));
    }

    // ---- saved reports ----
    @GetMapping
    public ApiResult<List<Report>> list() {
        return ApiResult.ok(reportMapper.findAll());
    }

    @GetMapping("/{id:\\d+}")
    public ApiResult<Report> get(@PathVariable Long id) {
        return ApiResult.ok(reportMapper.findById(id));
    }

    @PostMapping("/save")
    public ApiResult<Report> saveReport(@RequestBody Report r) {
        if (r.getSpecial() == null) r.setSpecial(false);
        reportMapper.insert(r);
        return ApiResult.ok(r);
    }

    @PostMapping("/save-special")
    public ApiResult<Report> saveSpecialReport(@RequestBody Report r) {
        r.setSpecial(true);
        reportMapper.insert(r);
        return ApiResult.ok(r);
    }

    @PutMapping("/{id}")
    public ApiResult<Report> update(@PathVariable Long id, @RequestBody Report r) {
        r.setId(id);
        reportMapper.update(r);
        return ApiResult.ok(r);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> deleteReport(@PathVariable Long id) {
        reportMapper.delete(id);
        return ApiResult.ok();
    }

    @PutMapping("/{id}/email-settings")
    public ApiResult<Void> updateReportEmailSettings(@PathVariable Long id,
                                                     @RequestBody EmailSettingsRequest body) {
        reportMapper.updateEmailSettings(id, body.emailSettings());
        return ApiResult.ok();
    }

    @GetMapping("/{id}/filter")
    public ApiResult<String> getReportFilter(@PathVariable Long id) {
        Report r = reportMapper.findById(id);
        return ApiResult.ok(r == null ? null : r.getFilter());
    }

    public record EmailSettingsRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Email delivery settings.")
            String emailSettings) {}

    @PostMapping
    @SuppressWarnings("unchecked")
    public ApiResult<Map<String, Object>> run(@RequestBody Map<String, Object> req) {
        Map<String, Object> cache = (Map<String, Object>) req.getOrDefault("cache", Map.of());
        String cacheId = cache.get("id") != null ? cache.get("id").toString() : null;

        if (cacheId != null) {
            Object cached = redis.opsForValue().get("report:" + cacheId);
            if (cached instanceof Map<?, ?> m) {
                return ApiResult.ok((Map<String, Object>) m);
            }
        }

        Map<String, Object> payload = reportQueryService.runDsl(
                String.valueOf(req.getOrDefault("query", "")),
                tenantContextFactory.fromSecurity());

        if (cacheId != null) {
            redis.opsForValue().set("report:" + cacheId, payload, Duration.ofMinutes(30));
        }
        return ApiResult.ok(payload);
    }
}
