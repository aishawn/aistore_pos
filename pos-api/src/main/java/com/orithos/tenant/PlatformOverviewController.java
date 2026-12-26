package com.orithos.tenant;

import com.orithos.common.ApiResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Operator-facing summary. Every number names its window and its source. */
@RestController
@RequestMapping("/api/platform/overview")
public class PlatformOverviewController {

    private final PlatformAccessService platformAccess;
    private final PlatformStoreMetricsService metrics;
    private final JdbcTemplate jdbc;

    public PlatformOverviewController(PlatformAccessService platformAccess,
                                      PlatformStoreMetricsService metrics,
                                      JdbcTemplate jdbc) {
        this.platformAccess = platformAccess;
        this.metrics = metrics;
        this.jdbc = jdbc;
    }

    @GetMapping
    public ApiResult<Map<String, Object>> overview() {
        platformAccess.requirePermission(PlatformPermission.STORE_READ);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("asOf", Instant.now().toString());
        body.put("windowDays", PlatformStoreMetricsService.WINDOW_DAYS);

        Map<String, Object> counts = jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE LOWER(status) <> 'deleted') AS total_stores,
                       COUNT(*) FILTER (WHERE LOWER(status) = 'trial') AS trial_stores,
                       COUNT(*) FILTER (WHERE LOWER(status) = 'suspended') AS suspended_stores,
                       COUNT(*) FILTER (WHERE LOWER(status) = 'active') AS active_stores,
                       COUNT(*) FILTER (
                           WHERE LOWER(status) <> 'deleted'
                             AND created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS new_stores_30d
                FROM vendor
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("total", rs.getLong("total_stores"));
            row.put("trial", rs.getLong("trial_stores"));
            row.put("suspended", rs.getLong("suspended_stores"));
            row.put("active", rs.getLong("active_stores"));
            row.put("new30d", rs.getLong("new_stores_30d"));
            return row;
        });

        Map<String, Object> activity = jdbc.queryForObject("""
                SELECT COUNT(s.id) FILTER (
                           WHERE s.status = 'COMPLETED'
                             AND s.created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS completed_sales_30d,
                       COUNT(DISTINCT o.vendor_id) FILTER (
                           WHERE s.status = 'COMPLETED'
                             AND s.created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS stores_with_sales_30d,
                       COUNT(DISTINCT s.user_id) FILTER (
                           WHERE s.status = 'COMPLETED'
                             AND s.created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS selling_staff_30d
                FROM outlet o
                LEFT JOIN sale s ON s.outlet_id = o.id
                WHERE o.deleted_at IS NULL
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("completedSales", rs.getLong("completed_sales_30d"));
            row.put("storesWithSales", rs.getLong("stores_with_sales_30d"));
            row.put("sellingStaff", rs.getLong("selling_staff_30d"));
            return row;
        });

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("stores", counts);
        summary.put("activity", activity);
        body.put("summary", summary);
        body.put("attention", attention());
        return ApiResult.ok(body);
    }

    private List<Map<String, Object>> attention() {
        List<Map<String, Object>> items = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        jdbc.query("""
                SELECT id, name, subdomain, trial_ends_at, contact_name
                FROM vendor
                WHERE LOWER(status) = 'trial'
                  AND trial_ends_at IS NOT NULL
                  AND trial_ends_at BETWEEN ? AND ?
                ORDER BY trial_ends_at ASC, id ASC
                LIMIT 8
                """, rs -> {
            Timestamp ends = rs.getTimestamp("trial_ends_at");
            long daysLeft = ends == null ? 0 : Math.max(0, Duration.between(now, ends.toLocalDateTime()).toDays());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kind", "TRIAL_EXPIRING");
            item.put("storeId", rs.getLong("id"));
            item.put("storeName", rs.getString("name"));
            item.put("subdomain", rs.getString("subdomain"));
            item.put("trialEndsAt", ends == null ? null : ends.toLocalDateTime());
            item.put("daysLeft", daysLeft);
            items.add(item);
        }, now, now.plusDays(7));
        return items;
    }
}
