package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.report.ReportQueryService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NativeReportQueryNodeTest {

    @Test
    void staleProductStockSnapshotIsMarkedIncomplete() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), mock(ReportQueryService.class), mock(ShopfrontSyncWatermark.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("How many Amstel are in stock?"));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("query", "Amstel")));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(queryService.query(any(TenantContext.class), eq("report_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(Map.of("name", "Amstel 5% Dutch Pale Lager 500mL",
                                "quantity", 120, "dataAsOf", "2026-11-26T23:49:42Z")),
                        null, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME));

        Map<String, Object> result = node.apply(state);

        assertEquals("incomplete", result.get("report_data_status"));
        assertEquals("2026-11-26T23:49:42Z", result.get("report_data_as_of"));
    }

    @Test
    void deadStockDoesNotReadWatermarkWithoutReportPermission() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ShopfrontSyncWatermark syncWatermark = mock(ShopfrontSyncWatermark.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), mock(ReportQueryService.class), syncWatermark);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("dead stock last 30 days"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 20, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 11, 19, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(false));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("days", "30")));
        when(queryService.query(any(TenantContext.class), eq("report_dead_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(), "NO_PERMISSION"));

        Map<String, Object> result = node.apply(state);

        assertEquals("unavailable", result.get("report_data_status"));
        verify(syncWatermark, never()).read(any(TenantContext.class));
    }

    @Test
    void deadStockUsesTenantSyncWatermarkAndMarksStaleDataIncomplete() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ShopfrontSyncWatermark syncWatermark = mock(ShopfrontSyncWatermark.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), mock(ReportQueryService.class), syncWatermark);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("dead stock last 30 days"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 20, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 11, 19, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("days", "30", "from", "2026-10-20", "to", "2026-11-19")));
        when(queryService.query(any(TenantContext.class), eq("report_dead_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(Map.of("name", "Test wine")), null, null,
                        AiReportDataSourceRegistry.DATA_SOURCE_NAME));
        Set<LocalDate> fullWindow = LocalDate.parse("2026-10-20")
                .datesUntil(LocalDate.parse("2026-11-19")).collect(java.util.stream.Collectors.toSet());
        when(syncWatermark.read(any(TenantContext.class), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Optional.of(new ShopfrontSyncWatermark.Snapshot(
                                Instant.parse("2026-11-20T01:30:00Z"), true, fullWindow,
                                LocalDate.parse("2026-11-19"))))
                .thenReturn(Optional.of(new ShopfrontSyncWatermark.Snapshot(
                                Instant.parse("2026-11-20T00:00:00Z"), false, fullWindow,
                                LocalDate.parse("2026-11-19"))));

        Map<String, Object> fresh = node.apply(state);
        Map<String, Object> stale = node.apply(state);

        assertEquals("available", fresh.get("report_data_status"));
        assertEquals("2026-11-20T01:30:00Z", fresh.get("report_data_as_of"));
        assertEquals("incomplete", stale.get("report_data_status"));
        assertEquals("2026-11-20T00:00:00Z", stale.get("report_data_as_of"));
    }

    @Test
    void recentTwoDaySyncDoesNotProveThirtyDayDeadStockCoverage() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ShopfrontSyncWatermark syncWatermark = mock(ShopfrontSyncWatermark.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), mock(ReportQueryService.class), syncWatermark);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("dead stock last 30 days"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 20, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 11, 19, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("days", "30")));
        when(queryService.query(any(TenantContext.class), eq("report_dead_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(Map.of("name", "Test wine")), null, null,
                        AiReportDataSourceRegistry.DATA_SOURCE_NAME));
        when(syncWatermark.read(any(TenantContext.class), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Optional.of(new ShopfrontSyncWatermark.Snapshot(
                        Instant.parse("2026-11-20T01:30:00Z"), true,
                        Set.of(LocalDate.parse("2026-11-18"), LocalDate.parse("2026-11-19")),
                        LocalDate.parse("2026-11-19"))));

        Map<String, Object> result = node.apply(state);

        assertEquals("incomplete", result.get("report_data_status"));
    }

    @Test
    void recentHistoricalBackfillDoesNotProveReportWindowEndIsCurrent() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ShopfrontSyncWatermark syncWatermark = mock(ShopfrontSyncWatermark.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), mock(ReportQueryService.class), syncWatermark);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("dead stock last 30 days"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 20, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 11, 19, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("days", "30")));
        when(queryService.query(any(TenantContext.class), eq("report_dead_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(Map.of("name", "Test wine")), null, null,
                        AiReportDataSourceRegistry.DATA_SOURCE_NAME));
        Set<LocalDate> fullWindow = LocalDate.parse("2026-10-20")
                .datesUntil(LocalDate.parse("2026-11-19")).collect(java.util.stream.Collectors.toSet());
        when(syncWatermark.read(any(TenantContext.class), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Optional.of(new ShopfrontSyncWatermark.Snapshot(
                        Instant.parse("2026-11-20T01:30:00Z"), true, fullWindow,
                        LocalDate.parse("2026-11-17"))));

        Map<String, Object> result = node.apply(state);

        assertEquals("incomplete", result.get("report_data_status"));
    }

    @Test
    void emptyDeadStockResultWithoutFreshnessIsIncompleteInsteadOfNoData() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 20, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 19, 0, 0);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("Which items had no sales in 30 days?"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of(
                "days", "30", "from", "2026-10-20", "to", "2026-11-18")));
        when(queryService.query(any(TenantContext.class), eq("report_dead_stock"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(), null, null,
                        AiReportDataSourceRegistry.DATA_SOURCE_NAME));

        Map<String, Object> result = node.apply(state);

        assertEquals("incomplete", result.get("report_data_status"));
        assertNull(result.get("report_data_as_of"));
    }

    @Test
    void salesIntentUsesTheSharedReportAggregateForTheAuthenticatedOutlet() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 16, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 17, 0, 0);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天利润如何？"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-10-16"), LocalDate.parse("2026-10-16")))
                .thenReturn(Map.of("revenue", 100.00, "grossProfit", 30.00, "profitMargin", 30.00,
                        "costAvailable", true, "transactions", 3,
                        "dataAsOf", "2026-10-16T14:30:00+10:30", "dataSource", "orithos_ledger",
                        "reportDataStatus", "available"));

        Map<String, Object> result = node.apply(state);

        verify(reportQuery).nativeOverview(55L, 87L, LocalDate.parse("2026-10-16"), LocalDate.parse("2026-10-16"));
        verify(queryService, never()).query(any(), anyString(), any(), any());
        assertEquals("available", result.get("report_data_status"));
        assertEquals("2026-10-16T14:30:00+10:30", result.get("report_data_as_of"));
        assertEquals(30.00, ((Map<?, ?>) ((List<?>) result.get("report_rows")).get(0)).get("grossProfit"));
    }

    @Test
    void salesOverviewWithoutAnAuthoritativeDataStatusIsIncomplete() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 16, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 17, 0, 0);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("yesterday sales"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-10-16"), LocalDate.parse("2026-10-16")))
                .thenReturn(Map.of("revenue", 100.00, "transactions", 3,
                        "dataAsOf", "2026-10-16T14:30:00+10:30", "dataSource", "orithos_ledger"));

        Map<String, Object> result = node.apply(state);

        assertEquals("incomplete", result.get("report_data_status"));
    }

    @Test
    void refundOnlySalesDayIsNotMarkedAsNoDataAndKeepsRefundMetrics() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDate date = LocalDate.parse("2026-11-14");
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("sales on 14 November 2026"));
        when(state.value("report_from")).thenReturn(Optional.of(date.atStartOfDay()));
        when(state.value("report_to")).thenReturn(Optional.of(date.plusDays(1).atStartOfDay()));
        when(state.value("vendor_id")).thenReturn(Optional.of(1L));
        when(state.value("outlet_id")).thenReturn(Optional.of(1L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", date.toString(), "to", date.toString())));
        when(reportQuery.nativeOverview(1L, 1L, date, date)).thenReturn(Map.ofEntries(
                Map.entry("revenue", -9.48), Map.entry("grossSales", 0.0), Map.entry("refunds", 9.48),
                Map.entry("refundTransactions", 1), Map.entry("transactions", 0), Map.entry("grossProfit", -8.62),
                Map.entry("tickets", 0),
                Map.entry("costAvailable", true), Map.entry("taxAvailable", true),
                Map.entry("dataAsOf", "2026-11-14T14:30:00Z"), Map.entry("dataSource", "orithos_ledger"),
                Map.entry("reportDataStatus", "available")));

        Map<String, Object> result = node.apply(state);

        assertEquals("available", result.get("report_data_status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);
        assertEquals(9.48, row.get("refunds"));
        assertEquals(1, row.get("refundTransactions"));
    }

    @Test
    void averageTicketIntentUsesTheSharedNativeQueryService() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 11, 12, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 13, 0, 0);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));
        when(state.value("question", String.class)).thenReturn(Optional.of("What was our average sale yesterday?"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-11-12", "to", "2026-11-12")));
        when(queryService.query(any(TenantContext.class), eq("report_aov"), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(Map.of("aov", 27.99, "tickets", 185, "sales", 5178.94)), null,
                        "2026-11-12T14:30:00Z", "orithos_ledger"));

        Map<String, Object> result = node.apply(state);

        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);
        assertEquals(27.99, row.get("aov"));
        assertEquals(185, row.get("tickets"));
        assertEquals("available", result.get("report_data_status"));
        assertEquals("2026-11-12T14:30:00Z", result.get("report_data_as_of"));
        verify(queryService).query(any(TenantContext.class), eq("report_aov"), any(), any());
        verify(reportQuery, never()).nativeOverview(any(Long.class), any(Long.class), any(LocalDate.class), any(LocalDate.class));
    }

    @Test
    void unsupportedQuestionsRemainReadOnlyAndCarryUnavailableProvenance() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService,
                mock(ReportPeriodResolver.class), mock(ReportQueryService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_adhoc"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 16, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 17, 0, 0)));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));

        Map<String, Object> result = node.apply(state);

        assertEquals("unavailable", result.get("report_data_status"));
        assertEquals("2026-10-16", result.get("report_period_from"));
        assertEquals("Australia/Melbourne", result.get("report_time_zone"));
        verify(queryService, never()).query(any(), anyString(), any(), any());
    }

    @Test
    void explicitDateComparisonQueriesBothDatesFromTheSharedOverview() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of(
                "Compare sales on 14 Oct 2026 with 15 Oct 2026"));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of()));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-10-14"), LocalDate.parse("2026-10-14")))
                .thenReturn(Map.of("revenue", 100.0, "grossProfit", 30.0, "costAvailable", true,
                        "transactions", 2, "dataAsOf", "2026-10-14T12:00:00Z", "dataSource", "orithos_ledger",
                        "reportDataStatus", "available"));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-10-15"), LocalDate.parse("2026-10-15")))
                .thenReturn(Map.of("revenue", 120.0, "grossProfit", 35.0, "costAvailable", true,
                        "transactions", 3, "dataAsOf", "2026-10-15T12:00:00Z", "dataSource", "orithos_ledger",
                        "reportDataStatus", "available"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);

        assertEquals(true, row.get("comparison"));
        assertEquals("2026-10-14", row.get("firstDate"));
        assertEquals("2026-10-15", row.get("secondDate"));
        assertEquals("available", result.get("report_data_status"));
        assertEquals("2026-10-14", result.get("report_period_from"));
        assertEquals("2026-10-15", result.get("report_period_to"));
        verify(queryService, never()).query(any(), anyString(), any(), any());
    }

    @Test
    void relativePeriodComparisonQueriesBothCompletedPeriodsFromTheSharedOverview() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        ZoneId melbourne = ZoneId.of("Australia/Melbourne");
        when(reportQuery.zoneForVendor(55L)).thenReturn(melbourne);
        Clock fixed = Clock.fixed(Instant.parse("2026-12-30T02:00:00Z"), melbourne);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, new ReportPeriodResolver(fixed), reportQuery);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("上周和上上周营业额对比"));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of()));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-12-21"), LocalDate.parse("2026-12-27")))
                .thenReturn(Map.of("revenue", 500.0, "grossProfit", 100.0, "costAvailable", true,
                        "transactions", 2, "dataAsOf", "2026-12-27T12:00:00Z", "dataSource", "orithos_ledger",
                        "reportDataStatus", "available"));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-20")))
                .thenReturn(Map.of("revenue", 450.0, "grossProfit", 90.0, "costAvailable", true,
                        "transactions", 3, "dataAsOf", "2026-12-20T12:00:00Z", "dataSource", "orithos_ledger",
                        "reportDataStatus", "available"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);

        assertEquals(true, row.get("comparison"));
        assertEquals("上周", row.get("firstLabel"));
        assertEquals("上上周", row.get("secondLabel"));
        assertEquals("last week", row.get("firstEnglishLabel"));
        assertEquals("the week before last", row.get("secondEnglishLabel"));
        assertEquals("2026-12-21", row.get("firstFrom"));
        assertEquals("2026-12-27", row.get("firstTo"));
        assertEquals("2026-12-14", row.get("secondFrom"));
        assertEquals("2026-12-20", row.get("secondTo"));
        assertEquals("available", result.get("report_data_status"));
        verify(queryService, never()).query(any(), anyString(), any(), any());
    }

    @Test
    void explicitSalesDateRangeUsesOneAggregateInsteadOfAComparison() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("Sales from 14 October to 16 October 2026"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 14, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 10, 17, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("can_report_cost")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-14", "to", "2026-10-16")));
        when(reportQuery.nativeOverview(55L, 87L, LocalDate.parse("2026-10-14"), LocalDate.parse("2026-10-16")))
                .thenReturn(Map.of("revenue", 360.0, "grossProfit", 100.0, "costAvailable", true,
                        "transactions", 9));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);

        assertNull(row.get("comparison"));
        assertEquals(360.0, row.get("sales"));
        assertEquals("2026-10-14", result.get("report_period_from"));
        assertEquals("2026-10-16", result.get("report_period_to"));
        verify(reportQuery).nativeOverview(55L, 87L, LocalDate.parse("2026-10-14"), LocalDate.parse("2026-10-16"));
        verify(reportQuery, never()).nativeOverview(any(Long.class), any(Long.class),
                eq(LocalDate.parse("2026-10-14")), eq(LocalDate.parse("2026-10-14")));
        verify(reportQuery, never()).nativeOverview(any(Long.class), any(Long.class),
                eq(LocalDate.parse("2026-10-16")), eq(LocalDate.parse("2026-10-16")));
    }

    @Test
    void salesRemainAvailableButProfitIsRedactedWithoutCostPermission() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, new ReportPeriodResolver(), reportQuery);
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("yesterday sales and profit"));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(reportQuery.nativeOverview(any(Long.class), any(Long.class), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Map.of("revenue", 100.0, "grossProfit", 30.0, "costAvailable", true, "transactions", 2));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<?>) result.get("report_rows")).get(0);

        assertEquals(100.0, row.get("sales"));
        assertEquals(null, row.get("grossProfit"));
        assertEquals(false, row.get("costAvailable"));
        assertEquals("permission", row.get("profitUnavailableReason"));
    }

    @Test
    void reportResultCarriesReadonlyProvenanceMetadata() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 16, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 17, 0, 0);
        String recentSnapshot = java.time.Instant.now().minusSeconds(3600).toString();

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(Map.of("name", "Wine", "quantity", 3,
                                "dataAsOf", recentSnapshot,
                                "dataSource", "authoritative_api_source")), null));

        Map<String, Object> result = node.apply(state);

        assertEquals("authoritative_api_source", result.get("report_data_source"));
        assertEquals("orithos_template", result.get("sql_path"));
        assertEquals("current_authenticated_store", result.get("report_store_scope"));
        assertEquals(recentSnapshot, result.get("report_data_as_of"));
        assertEquals("2026-10-16", result.get("report_period_from"));
        assertEquals("Australia/Melbourne", result.get("report_time_zone"));
        assertEquals("available", result.get("report_data_status"));
    }

    @Test
    void reportSourceIsNotInventedWhenTheDataServiceOmitsIt() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 16, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 17, 0, 0);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(Map.of("date", "2026-10-16", "sales", 7738.14)), null,
                        "2026-10-16T12:00:00Z"));

        Map<String, Object> result = node.apply(state);

        assertNull(result.get("report_data_source"));
        assertEquals("incomplete", result.get("report_data_status"));
    }

    @Test
    void conflictingRowSourcesAreIncompleteAndNotCollapsedToOneSource() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);
        LocalDateTime from = LocalDateTime.of(2026, 10, 16, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 17, 0, 0);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("report_from")).thenReturn(Optional.of(from));
        when(state.value("report_to")).thenReturn(Optional.of(to));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("from", "2026-10-16", "to", "2026-10-16")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(
                        Map.of("date", "2026-10-16", "dataSource", "ledger_a", "dataAsOf", "2026-10-16T12:00:00Z"),
                        Map.of("date", "2026-10-17", "dataSource", "ledger_b", "dataAsOf", "2026-10-17T12:00:00Z")), null));

        Map<String, Object> result = node.apply(state);

        assertNull(result.get("report_data_source"));
        assertEquals("incomplete", result.get("report_data_status"));
    }

    @Test
    void noDataSalesAnswerUsesLedgerWatermarkAsDataTime() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        when(reportQuery.ledgerDataAsOf(87L)).thenReturn(Instant.parse("2026-12-04T03:10:00Z"));
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of("How many Amstel were sold yesterday?"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 3, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 4, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("query", "Amstel")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(), null, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME));

        Map<String, Object> result = node.apply(state);

        assertEquals("2026-12-04T03:10:00Z", result.get("report_data_as_of"));
        assertEquals("no_data", result.get("report_data_status"));
    }

    @Test
    void noDataStockAnswerUsesInventoryWatermarkAsDataTime() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        when(reportQuery.inventoryDataAsOf(87L)).thenReturn(Instant.parse("2026-12-04T01:30:00Z"));
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("How many Amstel are in stock?"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 3, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 4, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("query", "Amstel")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(
                        List.of(), null, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME));

        Map<String, Object> result = node.apply(state);

        assertEquals("2026-12-04T01:30:00Z", result.get("report_data_as_of"));
        assertEquals("no_data", result.get("report_data_status"));
    }

    @Test
    void unavailableReportDoesNotFabricateDataTime() {
        NativeAiReportQueryService queryService = mock(NativeAiReportQueryService.class);
        ReportPeriodResolver resolver = mock(ReportPeriodResolver.class);
        ReportQueryService reportQuery = mock(ReportQueryService.class);
        NativeReportQueryNode node = new NativeReportQueryNode(queryService, resolver, reportQuery);
        OverAllState state = mock(OverAllState.class);

        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of("How many Amstel were sold yesterday?"));
        when(state.value("report_from")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 3, 0, 0)));
        when(state.value("report_to")).thenReturn(Optional.of(LocalDateTime.of(2026, 12, 4, 0, 0)));
        when(state.value("vendor_id")).thenReturn(Optional.of(55L));
        when(state.value("outlet_id")).thenReturn(Optional.of(87L));
        when(state.value("can_report_query")).thenReturn(Optional.of(true));
        when(state.value("slots")).thenReturn(Optional.of(Map.of("query", "Amstel")));
        when(queryService.query(any(TenantContext.class), anyString(), any(), any()))
                .thenReturn(new NativeAiReportQueryService.Result(List.of(), "NATIVE_REPORT_UNAVAILABLE"));

        Map<String, Object> result = node.apply(state);

        assertNull(result.get("report_data_as_of"));
        assertEquals("unavailable", result.get("report_data_status"));
    }
}
