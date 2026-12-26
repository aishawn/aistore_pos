package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RegisterClosureQueryTest {
    @Test
    void closureSummaryUsesStoredReceivedMinusExpectedAndKeepsIncompleteRowsVisible() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(contains("FROM outlet"), eq(Integer.class), eq(87L), eq(55L));
        doReturn(List.of(
                Map.of("id", 1L, "register_id", 11L, "register_name", "Front",
                        "total_expected", new BigDecimal("500.00"), "total_received", new BigDecimal("498.00"),
                        "movement", new BigDecimal("-2.00"), "closed_at", Timestamp.valueOf(LocalDateTime.of(2026, 12, 24, 18, 0))),
                Map.of("id", 2L, "register_id", 12L, "register_name", "Back",
                        "total_expected", new BigDecimal("300.00"), "total_received", new BigDecimal("300.00"),
                        "movement", BigDecimal.ZERO, "closed_at", Timestamp.valueOf(LocalDateTime.of(2026, 12, 24, 19, 0))),
                Map.of("id", 3L, "register_id", 13L, "total_expected", new BigDecimal("100.00"),
                        "closed_at", Timestamp.valueOf(LocalDateTime.of(2026, 12, 23, 19, 0)))))
                .when(jdbc).queryForList(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.RegisterClosureResult result = service.registerClosures(
                55L, 87L, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24));

        assertEquals(3, result.rows().size());
        assertEquals(new BigDecimal("900.00"), result.expected());
        assertEquals(new BigDecimal("798.00"), result.received());
        assertEquals(new BigDecimal("-2.00"), result.variance());
        assertEquals(1, result.missingAmountCount());
        assertEquals("2026-12-24T08:00:00Z", result.dataAsOf());
        assertTrue(result.rows().stream().anyMatch(r -> Boolean.FALSE.equals(r.get("data_complete"))));
        assertEquals("Front", result.rows().get(0).get("register_name"));

        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("rc.total_expected"));
        assertTrue(sql.getValue().contains("rc.movement"));
        assertFalse(sql.getValue().contains("total_transactions"));
    }
}
