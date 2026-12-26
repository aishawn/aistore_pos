package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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

class PaymentMixQueryTest {
    @Test
    void paymentMixKeepsSignedAmountsSubtypeFallbackAndExplicitNonDoubleCountSemantics() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(contains("FROM outlet"), eq(Integer.class), eq(87L), eq(55L));
        doReturn(List.of(
                Map.of("payment_method", "Cash", "amount", new BigDecimal("80.00"), "payment_rows", 2,
                        "sale_count", 2, "data_as_of", Timestamp.from(Instant.parse("2026-12-24T10:00:00Z"))),
                Map.of("payment_method", "EFTPOS", "amount", new BigDecimal("42.50"), "payment_rows", 1,
                        "sale_count", 1, "data_as_of", Timestamp.from(Instant.parse("2026-12-24T09:00:00Z"))),
                Map.of("payment_method", "Card refund", "amount", new BigDecimal("-10.00"), "payment_rows", 1,
                        "sale_count", 1, "data_as_of", Timestamp.from(Instant.parse("2026-12-24T08:00:00Z")))))
                .when(jdbc).queryForList(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.PaymentMixResult result = service.paymentMix(
                55L, 87L, LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 24));

        assertEquals(3, result.rows().size());
        assertEquals(new BigDecimal("112.50"), result.total());
        assertEquals(4L, result.paymentRows());
        assertEquals("2026-12-24T10:00:00Z", result.dataAsOf());
        assertEquals("Cash", result.rows().get(0).get("payment_method"));
        assertEquals(new BigDecimal("-10.00"), result.rows().get(2).get("amount"));

        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("s.status = 'REFUNDED'"));
        assertTrue(sql.getValue().contains("sp.subtype"));
        assertTrue(sql.getValue().contains("UPPER(COALESCE(sp.status, 'COMPLETED')) = 'COMPLETED'"));
        assertTrue(sql.getValue().contains("SUM(sp.amount)"));
    }
}
