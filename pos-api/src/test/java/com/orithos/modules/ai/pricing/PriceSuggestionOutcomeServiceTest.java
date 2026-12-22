package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PriceSuggestionOutcomeServiceTest {

    @Test
    void comparesReadbackAndAppliedPricesExactly() {
        assertEquals("APPLIED", PriceSuggestionOutcomeService.outcomeFor(
                new BigDecimal("12.60"), new BigDecimal("12.6000")));
        assertEquals("MISMATCH", PriceSuggestionOutcomeService.outcomeFor(
                new BigDecimal("12.60"), new BigDecimal("12.55")));
        assertEquals("MISMATCH", PriceSuggestionOutcomeService.outcomeFor(
                new BigDecimal("12.60"), null));
    }

    @Test
    void appliedOutcomeRecordsServerReadbackAndPriorSuggestionEvidence() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(new BigDecimal("12.6000")))
                .thenReturn(List.of(new PriceSuggestionOutcomeService.Previous(
                        new BigDecimal("10.00"), new BigDecimal("12.60"), "margin-review-v2")));
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(77L);
        PriceSuggestionOutcomeService service = new PriceSuggestionOutcomeService(jdbc);

        var outcome = service.record(1L, 87L, 5L, 42L, "pr-" + "a".repeat(64),
                new BigDecimal("12.60"), "ignored-old-version");

        assertEquals(77L, outcome.id());
        assertEquals("APPLIED", outcome.outcome());
        assertEquals(new BigDecimal("12.6000"), outcome.readbackPrice());
        assertEquals(new BigDecimal("10.00"), outcome.previousPrice());
        assertEquals(new BigDecimal("12.60"), outcome.suggestedPrice());
        assertEquals("margin-review-v2", outcome.engineVersion());

        ArgumentCaptor<Object[]> insertArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(anyString(), eq(Long.class), insertArgs.capture());
        assertEquals(1L, insertArgs.getValue()[0]);
        assertEquals(87L, insertArgs.getValue()[1]);
        assertEquals(42L, insertArgs.getValue()[2]);
        assertEquals(5L, insertArgs.getValue()[3]);
        assertEquals("margin-review-v2", insertArgs.getValue()[5]);
        assertEquals(new BigDecimal("10.00"), insertArgs.getValue()[6]);
        assertEquals(new BigDecimal("12.60"), insertArgs.getValue()[7]);
        assertEquals(new BigDecimal("12.60"), insertArgs.getValue()[8]);
        assertEquals(new BigDecimal("12.6000"), insertArgs.getValue()[9]);
        assertEquals("APPLIED", insertArgs.getValue()[10]);
    }

    @Test
    void mismatchedReadbackIsRecordedAsMismatchNotApplied() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(new BigDecimal("12.55")))
                .thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(78L);
        PriceSuggestionOutcomeService service = new PriceSuggestionOutcomeService(jdbc);

        var outcome = service.record(1L, 87L, 5L, 42L, "pr-" + "b".repeat(64),
                new BigDecimal("12.60"), "margin-review-v2");

        assertEquals("MISMATCH", outcome.outcome());
        assertEquals(new BigDecimal("12.55"), outcome.readbackPrice());
        assertNull(outcome.previousPrice());
        assertNull(outcome.suggestedPrice());
        assertEquals("margin-review-v2", outcome.engineVersion());
    }

    @Test
    void outOfScopeOrMissingProductIsRejectedBeforeAnyInsert() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        PriceSuggestionOutcomeService service = new PriceSuggestionOutcomeService(jdbc);

        BusinessException error = assertThrows(BusinessException.class, () -> service.record(
                1L, 87L, 5L, 999L, "pr-" + "c".repeat(64), new BigDecimal("12.60"), null));

        assertEquals(40410, error.getCode());
    }
}
