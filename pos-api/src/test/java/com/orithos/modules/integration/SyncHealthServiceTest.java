package com.orithos.modules.integration;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SyncHealthServiceTest {

    @Test
    void separatesVerifiedCostAndCatalogueOnlyCostCoverage() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            if (sql.contains("LEFT JOIN product_cost pc")) {
                return 3518L;
            }
            if (sql.contains("FROM product_cost WHERE outlet_id=? AND landed_cost>0")) {
                return 1176L;
            }
            if (sql.contains("SELECT COUNT(*) FROM product p")
                    && !sql.contains("product_cost") && !sql.contains("product_inventory")
                    && !sql.contains("status='ACTIVE'")) {
                return 5313L;
            }
            return 1L;
        });
        when(jdbc.queryForObject(anyString(), eq(Timestamp.class), any(Object[].class)))
                .thenAnswer(invocation -> null);
        BusinessTimezoneService timezones = mock(BusinessTimezoneService.class);
        when(timezones.zoneForVendor(152L)).thenReturn(ZoneId.of("Australia/Melbourne"));
        TenantContext tenant = new TenantContext(
                152L, 1L, 205L, List.of(205L), Set.of());

        Map<String, Object> result = new SyncHealthService(jdbc, timezones).snapshot(tenant);

        @SuppressWarnings("unchecked")
        Map<String, Object> cost = (Map<String, Object>) result.get("cost");
        assertEquals(1176L, cost.get("landedProducts"));
        assertEquals(3518L, cost.get("catalogueProducts"));
        assertEquals(0.2213d, cost.get("landedShare"));
    }
}
