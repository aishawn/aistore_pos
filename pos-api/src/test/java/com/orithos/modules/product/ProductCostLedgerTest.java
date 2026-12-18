package com.orithos.modules.product;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductCostLedgerTest {

    @Test
    void dividesTheCasePriceByThePackSize() {
        assertEquals(new BigDecimal("2.3083"), ProductCostLedger.landedUnitCost(
                new BigDecimal("55.40"), new BigDecimal("24"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    @Test
    void spreadsFeesFreightAndRebateAcrossTheUnits() {
        // (55.40 + 6 + 4 - 2) / 24
        assertEquals(new BigDecimal("2.6417"), ProductCostLedger.landedUnitCost(
                new BigDecimal("55.40"), new BigDecimal("24"),
                new BigDecimal("6"), new BigDecimal("4"), new BigDecimal("2")));
    }

    @Test
    void keepsASingleUnitCaseUnchanged() {
        assertEquals(new BigDecimal("12.5000"), ProductCostLedger.landedUnitCost(
                new BigDecimal("12.5"), BigDecimal.ONE, null, null, null));
    }

    @Test
    void refusesInputsThatCannotProduceATrustworthyCost() {
        assertNull(ProductCostLedger.landedUnitCost(null, new BigDecimal("24"), null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("55.40"), null, null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(BigDecimal.ZERO, new BigDecimal("24"), null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("55.40"), BigDecimal.ZERO, null, null, null));
        // A rebate larger than the line total must not produce a negative cost.
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("10"), new BigDecimal("24"),
                null, null, new BigDecimal("11")));
    }

    @Test
    void shopfrontOrderCostSyncKeepsReceivedInventoryUnits() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), any(Object[].class))).thenReturn(List.of());

        new ProductCostLedger(jdbc).syncShopfrontOrderCosts(55L, 87L, 901L);

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(Object[].class));
        String insert = sql.getAllValues().stream()
                .filter(statement -> statement.contains("INSERT INTO product_cost_observation"))
                .findFirst()
                .orElseThrow();
        assertTrue(insert.contains("op.received_quantity,"));
        assertFalse(insert.contains("op.received_quantity * op.case_quantity"));
        assertTrue(sql.getAllValues().stream().anyMatch(statement ->
                statement.contains("DELETE FROM product_cost_observation")));
    }
}
