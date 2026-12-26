package com.orithos.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small, explicit usage facts for the platform console. The first version uses completed
 * sale records as the activity signal; it does not claim page-view or login activity.
 */
@Service
public class PlatformStoreMetricsService {

    public static final int WINDOW_DAYS = 30;

    private final JdbcTemplate jdbc;

    public PlatformStoreMetricsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Long, Map<String, Object>> summarize(Collection<Long> vendorIds) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        if (vendorIds == null || vendorIds.isEmpty()) return result;
        List<Long> ids = new ArrayList<>(vendorIds);
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        String sql = """
                SELECT o.vendor_id,
                       COUNT(s.id) FILTER (
                           WHERE s.status = 'COMPLETED'
                             AND s.created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS completed_sales_30d,
                       COUNT(DISTINCT s.user_id) FILTER (
                           WHERE s.status = 'COMPLETED'
                             AND s.created_at >= LOCALTIMESTAMP - INTERVAL '30 days'
                       ) AS selling_staff_30d,
                       MAX(s.created_at) FILTER (WHERE s.status = 'COMPLETED') AS last_sale_at
                FROM outlet o
                LEFT JOIN sale s ON s.outlet_id = o.id
                WHERE o.vendor_id IN (%s) AND o.deleted_at IS NULL
                GROUP BY o.vendor_id
                """.formatted(placeholders);
        jdbc.query(sql, rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("windowDays", WINDOW_DAYS);
            row.put("completedSales", rs.getLong("completed_sales_30d"));
            row.put("sellingStaff", rs.getInt("selling_staff_30d"));
            Timestamp last = rs.getTimestamp("last_sale_at");
            row.put("lastSaleAt", last == null ? null : last.toLocalDateTime());
            result.put(rs.getLong("vendor_id"), row);
        }, ids.toArray());
        return result;
    }

    public Map<String, Object> forVendor(Long vendorId) {
        Map<Long, Map<String, Object>> found = summarize(List.of(vendorId));
        return found.getOrDefault(vendorId, empty());
    }

    public static Map<String, Object> empty() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("windowDays", WINDOW_DAYS);
        row.put("completedSales", 0L);
        row.put("sellingStaff", 0);
        row.put("lastSaleAt", null);
        return row;
    }
}
