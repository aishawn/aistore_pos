package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiReportTenantSchemaTest {

    @Test
    void namesSchemaAndUserByOutletId() {
        assertEquals("orithos_o12", AiReportTenantSchema.schemaName(12L));
        assertEquals("orithos_ai_ro_o15", AiReportTenantSchema.username("orithos_ai_ro", 15L));
    }

    @Test
    void rewritesJdbcUrlDatabase() {
        String url = "jdbc:postgresql://localhost:5432/orithos?sslmode=disable";
        assertEquals("jdbc:postgresql://localhost:5432/orithos?sslmode=disable&currentSchema=orithos_o12",
                AiReportTenantSchema.jdbcUrl(url, 12L));
    }

    @Test
    void rejectsNonPositiveOutlet() {
        assertThrows(SqlGuardException.class, () -> AiReportTenantSchema.schemaName(0));
    }

    @Test
    void provisionsTheMinimalProductCountViewForEachOutlet() {
        assertTrue(Arrays.asList(AiReportTenantProvisioner.VIEWS).contains("ai_rpt_product_count"));
        assertTrue(Arrays.asList(AiReportTenantProvisioner.VIEWS).contains("ai_rpt_product_barcode"));
        assertTrue(Arrays.asList(AiReportTenantProvisioner.VIEWS).contains("ai_rpt_product_core"));
        assertTrue(AiReportTenantProvisioner.VIEW_COLUMNS.get("ai_rpt_inventory").contains("updated_at"));
        assertTrue(AiReportTenantProvisioner.VIEW_COLUMNS.get("ai_rpt_inventory_cost").contains("case_cost"));
        assertTrue(AiReportTenantProvisioner.VIEW_COLUMNS.get("ai_rpt_inventory_cost").contains("case_quantity"));
    }

    @Test
    void provisionsOutletScopedPurchaseViewsForTheReadOnlyAiRole() {
        assertTrue(AiReportTenantProvisioner.PURCHASE_VIEW_SQL.containsKey("ai_rpt_purchase_order"));
        assertTrue(AiReportTenantProvisioner.PURCHASE_VIEW_SQL.containsKey("ai_rpt_purchase_order_item"));
        String orderSql = AiReportTenantProvisioner.PURCHASE_VIEW_SQL.get("ai_rpt_purchase_order").formatted(87);
        assertTrue(orderSql.contains("WHERE po.outlet_id = 87"));
        assertTrue(orderSql.contains("supplier_name"));
        String itemSql = AiReportTenantProvisioner.PURCHASE_VIEW_SQL.get("ai_rpt_purchase_order_item").formatted(87);
        assertTrue(itemSql.contains("WHERE op.outlet_id = 87"));
    }

    @Test
    void inventoryCostMigrationKeepsTheExistingViewColumnType() throws IOException {
        try (var stream = AiReportTenantSchemaTest.class.getResourceAsStream(
                "/db/migration_ai_report_views.sql")) {
            assertNotNull(stream);
            String migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(migration.contains(")::NUMERIC(14,4) AS cost"));
            assertTrue(migration.contains("END AS case_cost"));
            assertTrue(migration.contains("p.case_quantity"));
        }
    }

    @Test
    void aiReportInventoryViewClampsNegativeOnHand() throws IOException {
        try (var stream = AiReportTenantSchemaTest.class.getResourceAsStream(
                "/db/migration_ai_report_views.sql")) {
            assertNotNull(stream);
            String migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(migration.contains(
                    "CASE WHEN pi.quantity < 0 THEN 0 ELSE pi.quantity END AS quantity"));
        }
    }
}
