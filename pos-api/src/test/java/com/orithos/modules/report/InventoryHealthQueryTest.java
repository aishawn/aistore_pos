package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class InventoryHealthQueryTest {
    @Test
    void separatesPositiveNegativeZeroAndMissingRowsWithoutTreatingMissingAsZero() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(contains("FROM outlet"), eq(Integer.class), eq(87L), eq(55L));
        doReturn(Map.of(
                "tracked_skus", 100L, "positive_skus", 80L, "negative_skus", 5L,
                "zero_recorded_skus", 10L, "missing_inventory_rows", 5L,
                "positive_units", new BigDecimal("1234.5"), "negative_units", new BigDecimal("-12.5"),
                "data_as_of", Timestamp.from(Instant.parse("2026-12-24T12:00:00Z"))))
                .when(jdbc).queryForMap(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.InventoryHealthResult result = service.inventoryHealth(55L, 87L);

        assertEquals(100, result.trackedSkus());
        assertEquals(80, result.positiveSkus());
        assertEquals(5, result.negativeSkus());
        assertEquals(10, result.zeroRecordedSkus());
        assertEquals(5, result.missingInventoryRows());
        assertEquals(new BigDecimal("1234.5"), result.positiveUnits());
        assertEquals(new BigDecimal("-12.5"), result.negativeUnits());
        assertEquals("2026-12-24T12:00:00Z", result.dataAsOf());
        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForMap(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("p.deleted_at IS NULL"));
        assertTrue(sql.getValue().contains("status = 'ACTIVE'"));
        assertTrue(sql.getValue().contains("track_inventory"));
        assertTrue(sql.getValue().contains("missing_inventory_rows"));
    }
}
