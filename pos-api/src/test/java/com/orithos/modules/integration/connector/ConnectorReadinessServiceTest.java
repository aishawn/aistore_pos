package com.orithos.modules.integration.connector;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorReadinessServiceTest {
    private final ConnectorReadinessService service = new ConnectorReadinessService(null);

    @Test
    void readyOnlyWhenMappedStockImportedSalesAndEnoughHistoryAllExist() {
        var ready = service.inventoryAdvice(25, 25, 420, 70, true, true);
        assertTrue(ready.ready());
        assertEquals("READY", ready.level());
        assertTrue(ready.reasons().isEmpty());
    }

    @Test
    void stagedSalesAloneAreNotReadyBecauseTheAiReadsTheCanonicalFacts() {
        var partial = service.inventoryAdvice(25, 25, 0, 0, true, true);
        assertFalse(partial.ready());
        assertEquals("PARTIAL", partial.level());
        assertTrue(partial.reasons().stream().anyMatch(reason -> reason.contains("staged")));
    }

    @Test
    void shortHistoryAndMissingCostsAreExplicitLimitsNotFakeReadiness() {
        var shortHistory = service.inventoryAdvice(25, 25, 120, 12, true, true);
        assertFalse(shortHistory.ready());
        assertTrue(shortHistory.reasons().stream().anyMatch(reason -> reason.contains("12 days")));

        var noStock = service.inventoryAdvice(25, 0, 120, 70, true, false);
        assertFalse(noStock.ready());
        assertTrue(noStock.reasons().stream().anyMatch(reason -> reason.contains("stock")));
    }

    @Test
    void noMappedDataIsBlockedRatherThanPartial() {
        var blocked = service.inventoryAdvice(0, 0, 0, 0, false, false);
        assertFalse(blocked.ready());
        assertEquals("BLOCKED", blocked.level());
    }

    @Test
    void pricingAdviceNeedsPricesCostsTaxActiveProductsAndSales() {
        var ready = service.pricingAdvice(25, 25, 25, 25, 25, 120);
        assertTrue(ready.ready());
        assertEquals("READY", ready.level());

        var missingCosts = service.pricingAdvice(25, 25, 10, 25, 25, 120);
        assertFalse(missingCosts.ready());
        assertEquals("PARTIAL", missingCosts.level());
        assertTrue(missingCosts.reasons().stream().anyMatch(reason -> reason.contains("15 mapped product(s) have no cost")));

        var noEconomics = service.pricingAdvice(25, 0, 0, 0, 0, 0);
        assertFalse(noEconomics.ready());
        assertEquals("BLOCKED", noEconomics.level());
        assertTrue(noEconomics.reasons().stream().anyMatch(reason -> reason.contains("shelf price")));
    }

    @Test
    void shopfrontStagesKeepNinetyDaysPendingUntilInitialSalesActuallyFinish() throws Exception {
        Instant snapshotAt = Instant.parse("2026-12-28T09:00:00Z");
        Map<String, Object> sync = shopfrontStatus(false, null, null, null, null, snapshotAt, null, null);

        assertStageStates(sync, "snapshot", "ready", "sales90d", "queued", "fullHistory", "waiting");
        assertEquals("PENDING", capabilities(sync).get("sales90d"));
        assertEquals("PENDING", capabilities(sync).get("fullHistory"));
        assertEquals(2, sync.get("step"));
        assertEquals(3, sync.get("totalSteps"));
    }

    @Test
    void shopfrontStagesShowHistoryRunningAfterSalesAreReady() throws Exception {
        Instant snapshotAt = Instant.parse("2026-12-28T09:00:00Z");
        Instant salesDoneAt = Instant.parse("2026-12-28T09:03:00Z");
        Instant historyStartedAt = Instant.parse("2026-12-28T09:03:01Z");
        Map<String, Object> sync = shopfrontStatus(true, salesDoneAt, historyStartedAt, null, null, snapshotAt,
                null, null);

        assertStageStates(sync, "snapshot", "ready", "sales90d", "ready", "fullHistory", "running");
        assertEquals("READY", capabilities(sync).get("sales90d"));
        assertEquals("RUNNING", capabilities(sync).get("fullHistory"));
    }

    @Test
    void shopfrontStagesDoNotClaimHistoryCompleteWhileItIsStillRunning() throws Exception {
        Instant snapshotAt = Instant.parse("2026-12-28T09:00:00Z");
        Instant salesDoneAt = Instant.parse("2026-12-28T09:03:00Z");
        Instant historyStartedAt = Instant.parse("2026-12-28T09:03:01Z");
        Map<String, Object> sync = shopfrontStatus(true, salesDoneAt, historyStartedAt, null, "HISTORY_SALES", snapshotAt,
                null, null);

        assertStageStates(sync, "snapshot", "ready", "sales90d", "ready", "fullHistory", "retrying");
        assertEquals("RUNNING", capabilities(sync).get("fullHistory"));
        assertEquals("retrying", sync.get("stage"));
    }

    @Test
    void runningSnapshotPublishesMeasuredEtaFromItsManagedRunStart() throws Exception {
        Instant startedAt = Instant.now().minusSeconds(120);
        Map<String, Object> sync = shopfrontStatus(false, null, null, null, null, null,
                88L, startedAt);

        assertStageStates(sync, "snapshot", "running", "sales90d", "waiting", "fullHistory", "waiting");
        assertEquals("snapshot", sync.get("stage"));
        Map<String, Object> snapshot = stage(sync, "snapshot");
        assertEquals(startedAt, snapshot.get("startedAt"));
        Map<String, Object> eta = (Map<String, Object>) snapshot.get("eta");
        assertNotNull(eta, "a running snapshot with a real start gets an estimate");
        int min = (Integer) eta.get("minutesMin");
        int max = (Integer) eta.get("minutesMax");
        assertTrue(min >= 4 && min <= 5, "min=" + min);
        assertTrue(max >= 8 && max <= 9, "max=" + max);
        assertEquals(startedAt.plusSeconds(390), eta.get("earliestReadyAt"));
        assertEquals(startedAt.plusSeconds(660), eta.get("latestReadyAt"));
        assertNull(stage(sync, "sales90d").get("eta"), "the waiting sales stage must not borrow the snapshot ETA");
        assertNull(stage(sync, "fullHistory").get("eta"));
    }

    @Test
    void runningSnapshotStopsPublishingMinutesAfterItsMeasuredWindow() throws Exception {
        Instant startedAt = Instant.now().minusSeconds(700);
        Map<String, Object> sync = shopfrontStatus(false, null, null, null, null, null,
                88L, startedAt);

        Map<String, Object> snapshot = stage(sync, "snapshot");
        assertEquals("running", snapshot.get("state"));
        assertEquals(startedAt, snapshot.get("startedAt"), "the elapsed time remains explainable");
        assertNull(snapshot.get("eta"), "do not keep promising another minute after the measured window");
    }

    private Map<String, Object> shopfrontStatus(
            boolean initialSalesDone, Instant initialSalesCompletedAt, Instant historyStartedAt,
            Instant historyCompletedAt, String errorCode, Instant snapshotAt,
            Long pendingJobId, Instant backfillStartedAt) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public <T> T query(String sql, ResultSetExtractor<T> extractor, Object... args) {
                try {
                    return extractor.extractData(rs);
                } catch (java.sql.SQLException error) {
                    throw new RuntimeException(error);
                }
            }
        };
        for (String ignored : new String[]{"pending_kind", "last_error_code", "backfill_started_at"}) {
            when(rs.getString(ignored)).thenReturn(null);
        }
        when(rs.getObject("pending_job_id")).thenReturn(pendingJobId);
        when(rs.next()).thenReturn(true);
        when(rs.getBoolean("initial_sales_done")).thenReturn(initialSalesDone);
        when(rs.getTimestamp("last_full_snapshot_at"))
                .thenReturn(snapshotAt == null ? null : Timestamp.from(snapshotAt));
        when(rs.getTimestamp("initial_sales_completed_at"))
                .thenReturn(initialSalesCompletedAt == null ? null : Timestamp.from(initialSalesCompletedAt));
        when(rs.getTimestamp("history_started_at"))
                .thenReturn(historyStartedAt == null ? null : Timestamp.from(historyStartedAt));
        when(rs.getTimestamp("history_completed_at"))
                .thenReturn(historyCompletedAt == null ? null : Timestamp.from(historyCompletedAt));
        when(rs.getString("pending_kind")).thenReturn(initialSalesDone ? "HISTORY_SALES" : "INITIAL_SALES");
        when(rs.getString("last_error_code")).thenReturn(errorCode);
        when(rs.getTimestamp("backfill_started_at"))
                .thenReturn(backfillStartedAt == null ? null : Timestamp.from(backfillStartedAt));
        return new ConnectorReadinessService(jdbc).shopfrontSyncStatus(1L);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> capabilities(Map<String, Object> sync) {
        return (Map<String, Object>) sync.get("capabilities");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> stage(Map<String, Object> sync, String key) {
        List<Map<String, Object>> stages = (List<Map<String, Object>>) sync.get("stages");
        return stages.stream().filter(stage -> key.equals(stage.get("key"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static void assertStageStates(Map<String, Object> sync, String... expected) {
        List<Map<String, Object>> stages = (List<Map<String, Object>>) sync.get("stages");
        assertEquals(expected.length / 2, stages.size());
        for (int i = 0; i < expected.length; i += 2) {
            assertEquals(expected[i], stages.get(i / 2).get("key"));
            assertEquals(expected[i + 1], stages.get(i / 2).get("state"), expected[i] + " state");
        }
    }
}
