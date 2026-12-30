package com.orithos.modules.ai.replenishment;

import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReplenishmentWorkspaceControllerTest {

    @Test
    void snapshotGapsIncludeMissedDaysAfterTheLatestCapture() {
        var first = java.time.LocalDate.of(2026, 11, 20);
        assertEquals(2, ReplenishmentWorkspaceService.missingSnapshotDays(
                first, 1, java.time.LocalDate.of(2026, 11, 22)));
        assertEquals(0, ReplenishmentWorkspaceService.missingSnapshotDays(
                first, 3, java.time.LocalDate.of(2026, 11, 22)));
        assertEquals(0, ReplenishmentWorkspaceService.missingSnapshotDays(
                null, 0, java.time.LocalDate.of(2026, 11, 22)));
    }

    @Test
    void workspaceUsesTheSameInclusiveSalesWindowsAsAssistant() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        var connection = mock(java.sql.Connection.class);
        var statement = mock(java.sql.PreparedStatement.class);
        when(zones.zoneForVendor(1L)).thenReturn(java.time.ZoneId.of("Australia/Melbourne"));
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenAnswer(invocation -> {
                    org.springframework.jdbc.core.PreparedStatementCreator creator = invocation.getArgument(0);
                    creator.createPreparedStatement(connection);
                    return List.of();
                });
        var plan = new ReplenishmentWorkspaceService(jdbc, "false", zones)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);
        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(connection).prepareStatement(sql.capture());
        assertTrue(sql.getValue().contains("BETWEEN period.today - 6 AND period.today"));
        assertTrue(sql.getValue().contains("BETWEEN period.today - 27 AND period.today"));
        assertTrue(sql.getValue().contains("BETWEEN period.today - 55 AND period.today - 28"));
        assertFalse(sql.getValue().contains("CASE WHEN pi.quantity < 0 THEN 0"));
        assertTrue(sql.getValue().contains("open_orders AS ("));
        assertTrue(sql.getValue().contains("LEFT JOIN open_orders ON open_orders.product_id = p.id"));
        assertTrue(sql.getValue().contains("COALESCE(open_orders.on_order, 0) AS on_order"));
        assertFalse(sql.getValue().contains("COALESCE(pi.on_order, 0) AS on_order"));
        var history = plan.salesHistory();
        var today = java.time.LocalDate.now(java.time.ZoneId.of("Australia/Melbourne"));
        assertEquals("ORITHOS_COMPLETED_POS_SALES", history.source());
        assertEquals(today.minusDays(55), history.startDate());
        assertEquals(today.plusDays(1), history.endDateExclusive());
        assertEquals(false, history.completeDaysOnly());
    }

    @Test
    void inventoryHistoryReportsObservedDatesGapsAndPartialCaptures() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        var connection = mock(java.sql.Connection.class);
        var statement = mock(java.sql.PreparedStatement.class);
        var zone = java.time.ZoneId.of("Australia/Melbourne");
        var today = java.time.LocalDate.now(zone);
        // The service does not expect today's snapshot before 23:45 local time.
        // Anchor the fixture to the same cut-off so the test is not flaky when
        // the build runs in the last 15 minutes of the Melbourne day.
        var expectedThrough = java.time.LocalTime.now(zone).isBefore(java.time.LocalTime.of(23, 45))
                ? today.minusDays(1) : today;
        var firstDate = expectedThrough.minusDays(2);
        var latestDate = expectedThrough;
        when(zones.zoneForVendor(1L)).thenReturn(zone);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenAnswer(invocation -> {
                    org.springframework.jdbc.core.PreparedStatementCreator creator = invocation.getArgument(0);
                    creator.createPreparedStatement(connection);
                    return List.of();
                });
        when(jdbc.queryForList(anyString(), org.mockito.ArgumentMatchers.any(Object[].class)))
                .thenReturn(List.of(
                        java.util.Map.of("business_date", java.sql.Date.valueOf(firstDate),
                                "expected_products", 10, "capture_status", "COMPLETE"),
                        java.util.Map.of("business_date", java.sql.Date.valueOf(latestDate),
                                "expected_products", 10, "capture_status", "PARTIAL")));

        var plan = new ReplenishmentWorkspaceService(jdbc, "false", zones)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);

        var history = plan.inventoryHistory();
        org.junit.jupiter.api.Assertions.assertEquals(2, history.observedDays());
        org.junit.jupiter.api.Assertions.assertEquals(1, history.gapDays());
        org.junit.jupiter.api.Assertions.assertEquals(1, history.invalidSnapshots());
        org.junit.jupiter.api.Assertions.assertEquals(firstDate, history.firstBusinessDate());
        org.junit.jupiter.api.Assertions.assertEquals(latestDate, history.latestBusinessDate());
    }

    @Test
    void outletInventoryAnomalyLookupCastsTheNumericOutletIdToTheMappingColumnType() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        when(zones.zoneForVendor(1L)).thenReturn(java.time.ZoneId.of("Australia/Melbourne"));
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(Integer.class),
                org.mockito.ArgumentMatchers.any(Object[].class))).thenReturn(0);
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(List.of());

        new ReplenishmentWorkspaceService(jdbc, "false", zones)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(jdbc).queryForObject(sql.capture(), org.mockito.ArgumentMatchers.eq(Integer.class),
                org.mockito.ArgumentMatchers.any(Object[].class));
        assertTrue(sql.getValue().contains("outlet_id=CAST(? AS TEXT)"));
        assertTrue(sql.getValue().contains("connector_product_link"));
        assertTrue(sql.getValue().contains("cs.status IN ('ACTIVE','PAUSED')"));
    }

    @Test
    void workspaceExcludesNegativeStockWithVerifiedSalesFromDraftSuggestions() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        var row = mock(java.sql.ResultSet.class);
        when(zones.zoneForVendor(1L)).thenReturn(java.time.ZoneId.of("Australia/Melbourne"));
        when(row.getString("name")).thenReturn("Milk");
        when(row.getObject("on_hand")).thenReturn(-2757d);
        when(row.getDouble("recent_units")).thenReturn(99d);
        when(row.getObject("supplier_id", Long.class)).thenReturn(7L);
        when(row.getObject("unit_cost")).thenReturn(2d);
        when(row.getTimestamp("inventory_updated_at")).thenReturn(java.sql.Timestamp.from(java.time.Instant.now()));
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(Integer.class),
                org.mockito.ArgumentMatchers.any(Object[].class))).thenReturn(0);
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenAnswer(invocation -> {
                    org.springframework.jdbc.core.RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        var plan = new ReplenishmentWorkspaceService(jdbc, "false", zones)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, true);
        var product = plan.products().getFirst();
        org.junit.jupiter.api.Assertions.assertEquals("REVIEW_DATA", product.recommendationStatus());
        org.junit.jupiter.api.Assertions.assertEquals(0d, product.suggestedQuantity());
        assertTrue(product.dataIssues().contains("NEGATIVE_STOCK"));
        assertTrue(plan.purchaseWorkflow().disabledReason().contains("Reconcile negative stock"));
    }

    @Test
    void freshInventoryRowDoesNotHideAnotherStaleRow() throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        when(zones.zoneForVendor(1L)).thenReturn(java.time.ZoneId.of("Australia/Melbourne"));
        var fresh = inventoryRow(501L, java.time.Instant.now().minusSeconds(60));
        var stale = inventoryRow(502L, java.time.Instant.now().minusSeconds(27 * 60 * 60));
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenAnswer(invocation -> {
                    org.springframework.jdbc.core.RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(fresh, 0), mapper.mapRow(stale, 1));
                });

        var plan = new ReplenishmentWorkspaceService(jdbc, "false", zones)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);

        org.junit.jupiter.api.Assertions.assertEquals("REVIEW", plan.inventoryHistory().status());
        org.junit.jupiter.api.Assertions.assertEquals(1,
                plan.inventoryHistory().missingFields().get("staleInventory"));
        org.junit.jupiter.api.Assertions.assertEquals(1d, plan.inventoryHistory().productCoverage());
    }

    private static java.sql.ResultSet inventoryRow(long id, java.time.Instant updatedAt) throws Exception {
        var row = mock(java.sql.ResultSet.class);
        when(row.getLong("id")).thenReturn(id);
        when(row.getString("name")).thenReturn("Product " + id);
        when(row.getObject("on_hand")).thenReturn(0d);
        when(row.getTimestamp("inventory_updated_at")).thenReturn(java.sql.Timestamp.from(updatedAt));
        return row;
    }

    @Test
    void zeroDemandAndZeroStockAreNotPresentedAsReadyToOrderOrAnException() throws Exception {
        var readyToOrder = singleProductWorkspace(0d, 0d, false);
        var exceptions = singleProductWorkspace(0d, 0d, true);

        org.junit.jupiter.api.Assertions.assertTrue(readyToOrder.products().isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(exceptions.products().isEmpty());
    }

    @Test
    void zeroStockWithVerifiedDemandStillGetsAReplenishmentSuggestion() throws Exception {
        var plan = singleProductWorkspace(28d, 0d, false);

        var product = plan.products().getFirst();
        org.junit.jupiter.api.Assertions.assertEquals("READY", product.recommendationStatus());
        org.junit.jupiter.api.Assertions.assertTrue(product.suggestedQuantity() > 0);
    }

    @Test
    void zeroRecentSalesWithEarlierDemandRequiresReviewInsteadOfReusingOldVelocity() throws Exception {
        var readyToOrder = singleProductWorkspace(0d, 24d, false);
        var exceptions = singleProductWorkspace(0d, 24d, true);

        org.junit.jupiter.api.Assertions.assertEquals("REVIEW_DATA",
                readyToOrder.products().getFirst().recommendationStatus());
        org.junit.jupiter.api.Assertions.assertEquals(0d, readyToOrder.products().getFirst().suggestedQuantity());
        var product = exceptions.products().getFirst();
        org.junit.jupiter.api.Assertions.assertEquals("REVIEW_DATA", product.recommendationStatus());
        org.junit.jupiter.api.Assertions.assertEquals(0d, product.suggestedQuantity());
        assertTrue(product.dataIssues().contains("RECENT_DEMAND_GAP"));
        assertTrue(product.reason().contains("Confirm whether the item was out of stock or discontinued"));
    }

    @Test
    void embeddedSnapshotMatchesCanonicalSnapshotAndOrderReadyRows() throws Exception {
        var tenant = new TenantContext(1L, 2L, 3L, List.of(3L), Set.of());
        var service = singleProductService(28d, 0d);
        var workspace = service.plan(tenant, 21, false, false);
        var snapshot = service.replenishmentSnapshot(tenant, 21, 3, false);
        var product = workspace.products().getFirst();

        org.junit.jupiter.api.Assertions.assertEquals(snapshot, workspace.snapshot());
        org.junit.jupiter.api.Assertions.assertEquals("VALID", snapshot.dataQualityStatus());
        org.junit.jupiter.api.Assertions.assertEquals(1, snapshot.itemsNeedingOrder());
        org.junit.jupiter.api.Assertions.assertEquals(product.suggestedQuantity(), snapshot.toOrderUnits(), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(1, snapshot.urgentStockoutCount());
        org.junit.jupiter.api.Assertions.assertEquals(0, snapshot.dataGapCount());
        org.junit.jupiter.api.Assertions.assertEquals(1, snapshot.top().size());
        org.junit.jupiter.api.Assertions.assertEquals(product.id(), snapshot.top().getFirst().productId());
        org.junit.jupiter.api.Assertions.assertEquals(product.suggestedQuantity(),
                snapshot.top().getFirst().suggestedQuantity(), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(workspace.reviewRequiredCount(), snapshot.dataGapCount());
        org.junit.jupiter.api.Assertions.assertEquals(workspace.reviewIssueCounts(), snapshot.reviewIssueCounts());
    }

    @Test
    void recentDemandGapIsExcludedFromOrderableCountsInBothSurfaces() throws Exception {
        var tenant = new TenantContext(1L, 2L, 3L, List.of(3L), Set.of());
        var service = singleProductService(0d, 24d);
        var workspace = service.plan(tenant, 21, false, false);
        var snapshot = service.replenishmentSnapshot(tenant, 21, 3, false);

        org.junit.jupiter.api.Assertions.assertEquals(0, snapshot.itemsNeedingOrder());
        org.junit.jupiter.api.Assertions.assertEquals(0d, snapshot.toOrderUnits(), 0d);
        org.junit.jupiter.api.Assertions.assertEquals(1, snapshot.dataGapCount());
        org.junit.jupiter.api.Assertions.assertEquals(1, snapshot.recentDemandGapCount());
        org.junit.jupiter.api.Assertions.assertEquals(1, workspace.reviewRequiredCount());
        org.junit.jupiter.api.Assertions.assertEquals(snapshot, workspace.snapshot());
        org.junit.jupiter.api.Assertions.assertEquals("DATA_INCOMPLETE", snapshot.dataQualityStatus());
        org.junit.jupiter.api.Assertions.assertTrue(snapshot.top().isEmpty());
    }

    @Test
    void zeroDemandWithMissingSupplierCostAndPriceIsNotPresentedAsReview() throws Exception {
        var service = singleProductService(0d, 0d, null, null, null, null);
        var tenant = new TenantContext(1L, 2L, 3L, List.of(3L), Set.of());

        var workspace = service.plan(tenant, 21, false, false);
        var exceptions = service.plan(tenant, 21, true, false);
        var snapshot = service.replenishmentSnapshot(tenant, 21, 3, false);

        assertTrue(workspace.products().isEmpty());
        assertTrue(exceptions.products().isEmpty());
        assertEquals(0, workspace.reviewRequiredCount());
        assertEquals(0, snapshot.dataGapCount());
        assertEquals("VALID", snapshot.dataQualityStatus());
    }

    @Test
    void missingLeadTimeIsDisclosedWithoutBlockingAnOrder() throws Exception {
        var product = singleProductWorkspace(28d, 0d, false).products().getFirst();

        assertEquals("READY", product.recommendationStatus());
        assertTrue(product.suggestedQuantity() > 0);
        assertTrue(product.warnings().contains("LEAD_TIME_MISSING"));
        assertTrue(product.shortReason().contains("coverage only"));
        assertTrue(product.reasonParts().stream().anyMatch(part -> part.contains("lead time is not recorded")));
        assertTrue(product.dataIssues().isEmpty());
    }

    @Test
    void derivedLeadTimeIsDisclosedButTreatedAsMissing() throws Exception {
        var product = singleProductWorkspace(28d, 0d, 2d, 4d, 7L, 14, "DERIVED_PO_DUE_DATE")
                .products().getFirst();
        var missing = singleProductWorkspace(28d, 0d, 2d, 4d, 7L, null).products().getFirst();

        assertEquals("READY", product.recommendationStatus());
        assertNull(product.leadTimeDays());
        assertEquals("DERIVED_PO_DUE_DATE", product.leadTimeSource());
        assertTrue(product.warnings().contains("LEAD_TIME_MISSING"));
        assertTrue(product.warnings().contains("LEAD_TIME_UNCONFIRMED"));
        assertEquals(missing.suggestedQuantity(), product.suggestedQuantity(), 1e-9);

        var legacy = singleProductWorkspace(28d, 0d, 2d, 4d, 7L, 14, null).products().getFirst();
        assertNull(legacy.leadTimeDays());
        assertTrue(legacy.warnings().contains("LEAD_TIME_UNCONFIRMED"));
        assertEquals(missing.suggestedQuantity(), legacy.suggestedQuantity(), 1e-9);

        var manual = singleProductWorkspace(28d, 0d, 2d, 4d, 7L, 14, "MANUAL").products().getFirst();
        assertEquals(14, manual.leadTimeDays());
        assertEquals("MANUAL", manual.leadTimeSource());
        assertFalse(manual.warnings().contains("LEAD_TIME_MISSING"));
        assertFalse(manual.warnings().contains("LEAD_TIME_UNCONFIRMED"));
    }

    @Test
    void missingCostOrPriceAndNegativeMarginBlockOnlyWhenAnOrderIsNeeded() throws Exception {
        var missingCost = singleProductWorkspace(28d, 0d, null, 4d, 7L, 2).products().getFirst();
        assertEquals("REVIEW_DATA", missingCost.recommendationStatus());
        assertEquals(0d, missingCost.suggestedQuantity());
        assertTrue(missingCost.dataIssues().contains("REVIEW_COST_PRICE"));
        assertTrue(missingCost.shortReason().contains("Record a positive landed cost"));

        var missingPrice = singleProductWorkspace(28d, 0d, 2d, null, 7L, 2).products().getFirst();
        assertEquals("REVIEW_DATA", missingPrice.recommendationStatus());
        assertEquals(0d, missingPrice.suggestedQuantity());
        assertTrue(missingPrice.dataIssues().contains("REVIEW_SELLING_PRICE"));

        var negativeMargin = singleProductWorkspace(28d, 0d, 2d, 2.1d, 7L, 2).products().getFirst();
        assertEquals("REVIEW_DATA", negativeMargin.recommendationStatus());
        assertEquals(0d, negativeMargin.suggestedQuantity());
        assertTrue(negativeMargin.dataIssues().contains("PRICE_BELOW_COST"));
        assertTrue(negativeMargin.shortReason().contains("below the GST-exclusive landed cost"));
    }

    private static ReplenishmentWorkspaceService singleProductService(
            double recentUnits, double previousUnits) throws Exception {
        return singleProductService(recentUnits, previousUnits, 2d, 4d, 7L, null);
    }

    private static ReplenishmentWorkspaceService singleProductService(
            double recentUnits, double previousUnits, Double unitCost, Double unitPrice,
            Long supplierId, Integer leadTimeDays) throws Exception {
        return singleProductService(recentUnits, previousUnits, unitCost, unitPrice,
                supplierId, leadTimeDays, null);
    }

    private static ReplenishmentWorkspaceService singleProductService(
            double recentUnits, double previousUnits, Double unitCost, Double unitPrice,
            Long supplierId, Integer leadTimeDays, String leadTimeSource) throws Exception {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var zones = mock(com.orithos.common.BusinessTimezoneService.class);
        var row = mock(java.sql.ResultSet.class);
        when(zones.zoneForVendor(1L)).thenReturn(java.time.ZoneId.of("Australia/Melbourne"));
        when(row.getLong("id")).thenReturn(501L);
        when(row.getString("name")).thenReturn("Test product");
        when(row.getString("sku")).thenReturn("TEST-501");
        when(row.getDouble("case_quantity")).thenReturn(6d);
        when(row.getObject("on_hand")).thenReturn(0d);
        when(row.getDouble("on_order")).thenReturn(0d);
        when(row.getTimestamp("inventory_updated_at"))
                .thenReturn(java.sql.Timestamp.from(java.time.Instant.now()));
        when(row.getTimestamp("sales_data_as_of"))
                .thenReturn(java.sql.Timestamp.from(java.time.Instant.now()));
        when(row.getDouble("sold_7d")).thenReturn(recentUnits / 4d);
        when(row.getDouble("recent_units")).thenReturn(recentUnits);
        when(row.getDouble("previous_units")).thenReturn(previousUnits);
        when(row.getObject("unit_cost")).thenReturn(unitCost);
        when(row.getObject("unit_price")).thenReturn(unitPrice);
        when(row.getObject("supplier_id", Long.class)).thenReturn(supplierId);
        when(row.getString("supplier_name")).thenReturn("Test supplier");
        when(row.getLong("supplier_link_count")).thenReturn(1L);
        when(row.getDouble("minimum_order")).thenReturn(1d);
        if (leadTimeDays != null) {
            when(row.getObject("lead_time_days", Integer.class)).thenReturn(leadTimeDays);
        }
        when(row.getString("lead_time_source")).thenReturn(leadTimeSource);
        when(jdbc.query(org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class)))
                .thenAnswer(invocation -> {
                    org.springframework.jdbc.core.RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        return new ReplenishmentWorkspaceService(jdbc, "false", zones);
    }

    private static ReplenishmentWorkspaceView singleProductWorkspace(
            double recentUnits, double previousUnits, boolean exceptionOnly) throws Exception {
        return singleProductService(recentUnits, previousUnits)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, exceptionOnly, false);
    }

    private static ReplenishmentWorkspaceView singleProductWorkspace(
            double recentUnits, double previousUnits, Double unitCost, Double unitPrice,
            Long supplierId, Integer leadTimeDays) throws Exception {
        return singleProductService(recentUnits, previousUnits, unitCost, unitPrice, supplierId, leadTimeDays)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);
    }

    private static ReplenishmentWorkspaceView singleProductWorkspace(
            double recentUnits, double previousUnits, Double unitCost, Double unitPrice,
            Long supplierId, Integer leadTimeDays, String leadTimeSource) throws Exception {
        return singleProductService(recentUnits, previousUnits, unitCost, unitPrice,
                supplierId, leadTimeDays, leadTimeSource)
                .plan(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 21, false, false);
    }

    @Test
    void draftEnabledForSkrHost() {
        ReplenishmentWorkspaceService service = mock(ReplenishmentWorkspaceService.class);
        TenantContextFactory tenantFactory = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        PurchaseDraftGate gate = new PurchaseDraftGate("true", "skr.orithos.com.au");
        doNothing().when(permissions).requirePermission(anyString());
        when(tenantFactory.fromSecurity()).thenReturn(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()));
        when(service.plan(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new ReplenishmentWorkspaceView(
                        "SKR", 56, 21, 21, List.of(),
                        false, 0, false,
                        new ReplenishmentWorkspaceView.SalesHistory("Australia/Melbourne", true,
                                "ORITHOS_COMPLETED_POS_SALES", java.time.LocalDate.now().minusDays(55),
                                java.time.LocalDate.now().plusDays(1), false, "SIGNED_NET_UNITS"),
                        0, java.util.Map.of(), java.time.Instant.now().toString(),
                        new ReplenishmentWorkspaceView.InventoryHistory("REVIEW", null, "Australia/Melbourne",
                                1, 1, 1d, null, null, null, java.util.Map.of(), null, null),
                        new ReplenishmentWorkspaceView.Forecast(false, "rules_v1_weighted_velocity", "UNAVAILABLE", null),
                        new ReplenishmentWorkspaceView.PurchaseWorkflow(true, "DRAFT_RFQ", null),
                        new ReplenishmentWorkspaceView.CatalogueCoverage("COMPLETE", 0, 0, 0)));

        ReplenishmentWorkspaceController controller = new ReplenishmentWorkspaceController(
                service, tenantFactory, permissions, gate);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("host", "skr.orithos.com.au");
        var result = controller.plan(21, null, null, request);
        assertTrue(result.data().purchaseWorkflow().draftEnabled());
    }
}
