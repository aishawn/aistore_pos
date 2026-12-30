package com.orithos.modules.ai.replenishment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenOrderStockQueryTest {

    @Test
    void derivesOnOrderFromOpenSupplierOrdersOnly() {
        String sql = OpenOrderStockQuery.CTE;
        assertTrue(sql.contains("po.type = 'ORDER'"));
        assertTrue(sql.contains("po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')"));
        assertTrue(sql.contains("JOIN purchase_order po ON po.id = op.order_id AND po.outlet_id = op.outlet_id"));
        assertTrue(sql.contains("GROUP BY op.outlet_id, op.product_id"));
    }

    @Test
    void convertsNativeCasesButNotShopfrontStockingUnits() {
        String sql = OpenOrderStockQuery.CTE;
        assertTrue(sql.contains("UPPER(COALESCE(po.entered_as, '')) = 'SHOPFRONT'"));
        assertTrue(sql.contains("CASE WHEN op.case_quantity > 0 THEN op.case_quantity ELSE 1 END"));
        assertTrue(sql.contains("COALESCE(op.ordered_quantity, 0)"));
        assertTrue(sql.contains("COALESCE(op.received_quantity, 0)"));
    }
}
