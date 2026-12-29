package com.orithos.modules.report;

import com.orithos.modules.integration.connector.ConnectorReadinessService;
import com.orithos.modules.workspace.AiTrialService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OwnerFirstLookServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

    @Test
    void waitUsesTheMeasuredBackfillWindowAndNeverInventsOnePastIt() {
        OwnerFirstLookService.WaitInfo initial = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "INITIAL_SALES", "backfillStartedAt", NOW,
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertTrue(initial.active());
        assertEquals(6, initial.minutesMin());
        assertEquals(8, initial.minutesMax());
        assertEquals(NOW.plusSeconds(330), initial.earliestReadyAt());
        assertEquals(NOW.plusSeconds(480), initial.latestReadyAt());

        OwnerFirstLookService.WaitInfo underway = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "INITIAL_SALES",
                "backfillStartedAt", NOW.minus(Duration.ofMinutes(1)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertEquals(5, underway.minutesMin());
        assertEquals(7, underway.minutesMax());

        OwnerFirstLookService.WaitInfo retry = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "retrying", "nextRunAt", NOW.plus(Duration.ofMinutes(2)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertTrue(retry.active());
        assertNull(retry.minutesMin());
        assertNull(retry.minutesMax());
        assertEquals(NOW.plus(Duration.ofMinutes(2)), retry.nextRetryAt());

        OwnerFirstLookService.WaitInfo stalled = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "INITIAL_SALES",
                "backfillStartedAt", NOW.minus(Duration.ofMinutes(9)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertTrue(stalled.active());
        assertNull(stalled.minutesMin());
        assertNull(stalled.minutesMax());
    }

    @Test
    void snapshotWaitUsesTheMeasuredFirstSnapshotWindow() {
        OwnerFirstLookService.WaitInfo initial = OwnerFirstLookService.estimateSnapshot(NOW, NOW);
        assertTrue(initial.active());
        assertEquals("snapshot", initial.stage());
        assertEquals(7, initial.minutesMin());
        assertEquals(11, initial.minutesMax());
        assertEquals(NOW.plusSeconds(390), initial.earliestReadyAt());
        assertEquals(NOW.plusSeconds(660), initial.latestReadyAt());

        OwnerFirstLookService.WaitInfo underway = OwnerFirstLookService.estimateSnapshot(
                NOW, NOW.minus(Duration.ofMinutes(2)));
        assertEquals(5, underway.minutesMin());
        assertEquals(9, underway.minutesMax());
        assertEquals(NOW.plusSeconds(270), underway.earliestReadyAt());
        assertEquals(NOW.plusSeconds(540), underway.latestReadyAt());

        OwnerFirstLookService.WaitInfo noStart = OwnerFirstLookService.estimateSnapshot(NOW, null);
        assertTrue(noStart.active());
        assertNull(noStart.minutesMin());
        assertNull(noStart.minutesMax());

        OwnerFirstLookService.WaitInfo overdue = OwnerFirstLookService.estimateSnapshot(
                NOW, NOW.minus(Duration.ofSeconds(661)));
        assertTrue(overdue.active());
        assertNull(overdue.minutesMin());
        assertNull(overdue.minutesMax());
        assertNull(overdue.latestReadyAt());
    }

    @Test
    void readySalesHistoryIsNotGatedByAnUnstartedTrialOrTheEarlierHistoryBackfill() {
        OwnerFirstLookService.WaitInfo legacyLimited = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "limited", "salesCoverageDays", 30, "targetCoverageDays", 90));
        assertFalse(legacyLimited.active());

        OwnerFirstLookService.WaitInfo historyRunning = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "FULL_HISTORY", "initialSalesDone", true,
                "historyStartedAt", NOW, "salesCoverageDays", 90, "targetCoverageDays", 90));
        assertFalse(historyRunning.active());

        OwnerFirstLookService.WaitInfo capabilityReady = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "limited", "salesCoverageDays", 1, "targetCoverageDays", 90,
                "stages", List.of(Map.of("key", "sales90d", "state", "ready"),
                        Map.of("key", "fullHistory", "state", "running"))));
        assertFalse(capabilityReady.active());
    }

    @Test
    void previewQuestionIsNotBlockedOnceTheNinetyDayImportIsReady() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ConnectorReadinessService readiness = mock(ConnectorReadinessService.class);
        ReportQueryService reports = mock(ReportQueryService.class);
        AiTrialService trials = mock(AiTrialService.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        OwnerFirstLookService service = new OwnerFirstLookService(jdbc, readiness, reports, trials, clock);
        when(trials.describe(12L, 9L)).thenReturn(new AiTrialService.TrialView(
                "NOT_STARTED", null, null, null, null, true, true, true, "PREVIEW"));
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(12L), eq(9L))).thenReturn(List.of(4L));
        Map<String, Object> ready = new LinkedHashMap<>();
        ready.put("lastBusinessDate", LocalDate.of(2026, 12, 26));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sales", ready);
        view.put("sync", Map.of("stage", "backfilling", "pendingKind", "FULL_HISTORY",
                "initialSalesDone", true, "salesCoverageDays", 90, "targetCoverageDays", 90));
        when(readiness.readiness(4L, 9L, 12L)).thenReturn(view);

        OwnerFirstLookService.WaitInfo wait = service.waitFor(9L, 12L);
        assertFalse(wait.active());
    }

    @Test
    void queuedBackfillUsesTheObservedSnapshotToFullWindowInsteadOfCountingDownToZero() {
        // Snapshot imported but scheduler has not created INITIAL_SALES yet.
        OwnerFirstLookService.WaitInfo queued = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "", "backfillStartedAt", NOW,
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertEquals(6, queued.minutesMin());
        assertEquals(9, queued.minutesMax());
        assertEquals(NOW.plusSeconds(330), queued.earliestReadyAt());
        assertEquals(NOW.plusSeconds(540), queued.latestReadyAt());

        // After six minutes of queueing it still leaves a realistic window.
        OwnerFirstLookService.WaitInfo waitingLonger = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "", "backfillStartedAt", NOW.minus(Duration.ofMinutes(6)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertEquals(1, waitingLonger.minutesMin());
        assertEquals(3, waitingLonger.minutesMax());

        // Once the managed run exists, use its actual start and measured duration.
        OwnerFirstLookService.WaitInfo running = OwnerFirstLookService.estimateWait(NOW, Map.of(
                "stage", "backfilling", "pendingKind", "INITIAL_SALES",
                "backfillStartedAt", NOW.minus(Duration.ofMinutes(1)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        assertEquals(5, running.minutesMin());
        assertEquals(7, running.minutesMax());
    }

    @Test
    void waitingMessageIsAnHonestAnswerForBothLanguages() {
        OwnerFirstLookService.WaitInfo wait = new OwnerFirstLookService.WaitInfo(
                true, "backfilling", 5, 8, null, null, 1, 90);
        String english = OwnerFirstLookService.waitingMessage(wait, "en", "What should I reorder?");
        assertTrue(english.contains("first snapshot report"));
        assertTrue(english.contains("about 5-8 more minutes"));
        assertTrue(english.contains("will not guess from a single day"));
        assertTrue(english.contains("detailed report"));

        String chinese = OwnerFirstLookService.waitingMessage(wait, "auto", "哪些商品要补货？");
        assertTrue(chinese.contains("第一份门店快照报告"));
        assertTrue(chinese.contains("5-8 分钟"));
        assertTrue(chinese.contains("详细报告"));
        assertTrue(chinese.contains("不会只凭一天的数据猜测"));

        OwnerFirstLookService.WaitInfo unknown = new OwnerFirstLookService.WaitInfo(
                true, "limited", null, null, null, null, 1, 90);
        String noEstimate = OwnerFirstLookService.waitingMessage(unknown, "en", "Who were my top sellers?");
        assertTrue(noEstimate.contains("cannot give a reliable minute estimate"));
        assertFalse(noEstimate.matches("(?s).*about \\d+(-\\d+)? more minutes.*"));

        OwnerFirstLookService.WaitInfo paused = new OwnerFirstLookService.WaitInfo(
                true, "retrying", null, null, null, null, 1, 90, NOW.plus(Duration.ofMinutes(2)));
        String pausedEnglish = OwnerFirstLookService.waitingMessage(paused, "en", "Who were my top sellers?");
        assertTrue(pausedEnglish.contains("will retry automatically"));
        assertTrue(pausedEnglish.contains("snapshot"));
        assertFalse(pausedEnglish.contains("more minutes"));
        String pausedChinese = OwnerFirstLookService.waitingMessage(paused, "auto", "哪些商品要补货？");
        assertTrue(pausedChinese.contains("自动重试"));
        assertTrue(pausedChinese.contains("快照"));
        assertFalse(pausedChinese.contains("分钟"));
    }

    @Test
    void firstLookMapsOnlyRealSnapshotFactsAndCarriesTheWait() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ConnectorReadinessService readiness = mock(ConnectorReadinessService.class);
        ReportQueryService reports = mock(ReportQueryService.class);
        AiTrialService trials = mock(AiTrialService.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        OwnerFirstLookService service = new OwnerFirstLookService(jdbc, readiness, reports, trials, clock);

        LocalDate day = LocalDate.of(2026, 12, 26);
        AiTrialService.TrialView preview = new AiTrialService.TrialView(
                "NOT_STARTED", null, null, null, null, true, true, true, "PREVIEW");
        when(trials.describe(12L, 9L)).thenReturn(preview);
        Map<String, Object> readinessView = new LinkedHashMap<>();
        readinessView.put("sales", Map.of("lastBusinessDate", day, "coverageDays", 1));
        readinessView.put("pricingCoverage", Map.of("mapped", 10, "costed", 0));
        readinessView.put("sync", Map.of("stage", "backfilling", "pendingKind", "INITIAL_SALES",
                "backfillStartedAt", NOW.minus(Duration.ofMinutes(1)),
                "salesCoverageDays", 1, "targetCoverageDays", 90));
        when(readiness.readiness(4L, 9L, 12L)).thenReturn(readinessView);
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(12L), eq(9L))).thenReturn(List.of(4L));
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("timeZone", "Australia/Melbourne");
        overview.put("revenue", new BigDecimal("3201.71"));
        overview.put("transactions", 62L);
        overview.put("averageSale", new BigDecimal("51.64"));
        overview.put("topProducts", List.of(Map.of(
                "name", "C/DRY 330ML", "revenue", new BigDecimal("1000.00"), "quantity", 120)));
        overview.put("inventoryUnits", 30611L);
        overview.put("inventorySkuCount", 4539L);
        overview.put("inventoryPositiveSkuCount", 811L);
        overview.put("negativeStockProducts", 1172L);
        overview.put("inventoryAvailable", true);
        overview.put("inventoryStatus", "negative_stock");
        overview.put("reportDataStatus", "incomplete");
        overview.put("dataAsOf", "2026-12-26T21:00:00+11:00");
        when(reports.nativeOverview(9L, 12L, day, day)).thenReturn(overview);

        Map<String, Object> result = service.firstLook(9L, 12L);
        assertEquals(true, result.get("available"));
        assertEquals("PREVIEW", result.get("accessLevel"));
        Map<?, ?> report = (Map<?, ?>) result.get("report");
        assertEquals("2026-12-26", report.get("businessDate"));
        assertEquals(new BigDecimal("3201.71"), report.get("revenue"));
        assertEquals("AUD", report.get("currency"));
        List<?> top = (List<?>) report.get("topProducts");
        assertEquals(1, top.size());
        assertEquals("C/DRY 330ML", ((Map<?, ?>) top.getFirst()).get("name"));
        Map<?, ?> inventory = (Map<?, ?>) report.get("inventory");
        assertEquals(4539L, inventory.get("activeSkus"));
        assertEquals(2556L, inventory.get("zeroStockSkus"));
        assertEquals(0, ((Map<?, ?>) report.get("costCoverage")).get("costedSkus"));
        OwnerFirstLookService.WaitInfo wait = (OwnerFirstLookService.WaitInfo) result.get("wait");
        assertTrue(wait.active());
        assertEquals(5, wait.minutesMin());
        assertEquals(7, wait.minutesMax());

        when(trials.describe(12L, 9L)).thenReturn(new AiTrialService.TrialView(
                "TRIAL", null, null, null, 14L, true, false, true, "FULL"));
        Map<String, Object> full = service.firstLook(9L, 12L);
        assertEquals("FULL", full.get("accessLevel"));
        assertFalse(((OwnerFirstLookService.WaitInfo) full.get("wait")).active());
    }
}
