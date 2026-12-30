package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The AI read-only purchase-order views must expose the same order population
 * as the Purchasing page (OrderMapper.xml filters): tenant-owned non-deleted
 * outlet, no hidden legacy duplicate Shopfront orders, and all statuses.
 */
class AiReportPurchaseViewSqlTest {

    @Test
    void purchaseOrderViewAppliesTheSameVisibilityRulesAsThePurchasingPage() {
        String sql = AiReportTenantProvisioner.PURCHASE_VIEW_SQL.get("ai_rpt_purchase_order")
                .formatted(87L);

        assertTrue(sql.contains("po.outlet_id = 87"));
        assertTrue(sql.contains("tenant_outlet.deleted_at IS NULL"));
        assertTrue(sql.contains("tenant_outlet.vendor_id ="));
        assertTrue(sql.contains("shopfront_purchase_order_business_mapping"));
        assertTrue(sql.contains("canonical.entered_as = 'SHOPFRONT'"));
        assertTrue(sql.contains("mapped.source_id = po.reference"));
        assertTrue(sql.contains("purchase_receipt"));
        assertTrue(sql.contains("receipt.vendor_id = tenant_outlet.vendor_id"));
        assertTrue(sql.contains("merged_into_id"));
        assertFalse(sql.contains("status <> 'CANCELLED'"));
        assertFalse(sql.contains("%1$d"));
    }

    @Test
    void purchaseOrderItemViewScopesByOutlet() {
        String sql = AiReportTenantProvisioner.PURCHASE_VIEW_SQL.get("ai_rpt_purchase_order_item")
                .formatted(205L);

        assertTrue(sql.contains("op.outlet_id = 205"));
        assertFalse(sql.contains("%1$d"));
    }
}
