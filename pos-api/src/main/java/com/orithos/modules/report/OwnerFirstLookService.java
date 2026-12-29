package com.orithos.modules.report;

import com.orithos.modules.integration.connector.ConnectorReadinessService;
import com.orithos.modules.workspace.AiTrialService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The first thing an AI-only owner should see after the quick Shopfront
 * snapshot arrives: a deterministic, owner-readable report from facts already
 * imported, plus the wait for the full history and follow-up answers.
 *
 * <p>This deliberately does not call an LLM. It reads the same ledger that
 * already holds the imported products, stock and sales, so it works without
 * consuming the trial or asking a weak question of a one-day sample.</p>
 */
@Service
public class OwnerFirstLookService {
    /*
     * Two real SCA initial backfills took 317s and 341s (2026-12-26), so once
     * the INITIAL_SALES managed run exists its measured window is 330-480s.
     * Before that run is created, the shared Spring scheduler queues the work.
     * After the first-snapshot speedups, two observed live runs took 354.6s and
     * 373.2s from snapshot completion to the full trial starting (about 5m55s
     * and 6m13s), including 30-33s of queueing. The pre-optimization 12-16
     * minute window included a database outage and is no longer representative.
     * Both windows are deliberately labelled estimates.
     */
    static final long EXPECTED_BACKFILL_SECONDS = 330L;
    static final long UPPER_BACKFILL_SECONDS = 480L;
    static final long EXPECTED_SNAPSHOT_TO_FULL_SECONDS = 330L;
    static final long UPPER_SNAPSHOT_TO_FULL_SECONDS = 540L;
    /*
     * Eight real first snapshots of the live catalogue completed in 391-662s
     * (2026-12-26 to 2026-12-29; median about 8.1 minutes). This is deliberately
     * a measured estimate rather than an SLA. Like the backfill window below,
     * it stops publishing minutes once the upper bound has passed.
     */
    static final long EXPECTED_SNAPSHOT_SECONDS = 390L;
    static final long UPPER_SNAPSHOT_SECONDS = 660L;

    private final JdbcTemplate jdbc;
    private final ConnectorReadinessService readiness;
    private final ReportQueryService reports;
    private final AiTrialService trials;
    private final Clock clock;

    @Autowired
    public OwnerFirstLookService(JdbcTemplate jdbc, ConnectorReadinessService readiness,
                                 ReportQueryService reports, AiTrialService trials) {
        this(jdbc, readiness, reports, trials, Clock.systemUTC());
    }

    OwnerFirstLookService(JdbcTemplate jdbc, ConnectorReadinessService readiness,
                          ReportQueryService reports, AiTrialService trials, Clock clock) {
        this.jdbc = jdbc;
        this.readiness = readiness;
        this.reports = reports;
        this.trials = trials;
        this.clock = clock;
    }

    /** A small owner-facing snapshot; never a substitute for the full 30-day report. */
    public Map<String, Object> firstLook(long vendorId, long outletId) {
        AiTrialService.TrialView trial = trials.describe(outletId, vendorId);
        Instant now = clock.instant();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", now);
        if (!trial.canUseAi()) {
            result.put("available", false);
            result.put("accessLevel", trial.accessLevel());
            result.put("wait", WaitInfo.inactive());
            return result;
        }

        Map<String, Object> view = firstReadiness(vendorId, outletId);
        LocalDate day = view == null ? null : lastBusinessDate(view);
        if (day == null) {
            result.put("available", false);
            result.put("accessLevel", trial.accessLevel());
            result.put("wait", trial.previewActive()
                    ? estimateWait(now, map(view == null ? null : view.get("sync"))) : WaitInfo.inactive());
            return result;
        }

        Map<String, Object> overview = reports.nativeOverview(vendorId, outletId, day, day);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("businessDate", day.toString());
        report.put("timeZone", overview.get("timeZone"));
        report.put("currency", "AUD");
        report.put("revenue", overview.get("revenue"));
        report.put("grossSales", overview.get("grossSales"));
        report.put("refunds", overview.get("refunds"));
        report.put("refundTransactions", overview.get("refundTransactions"));
        report.put("transactions", overview.get("transactions"));
        report.put("averageSale", overview.get("averageSale"));
        report.put("topProducts", topProducts(overview.get("topProducts")));
        report.put("inventory", inventory(overview));
        report.put("costCoverage", costCoverage(view));
        report.put("dataStatus", overview.get("reportDataStatus"));
        report.put("dataAsOf", overview.get("dataAsOf"));

        result.put("available", true);
        result.put("accessLevel", trial.accessLevel());
        result.put("report", report);
        result.put("wait", trial.previewActive()
                ? estimateWait(now, map(view.get("sync"))) : WaitInfo.inactive());
        return result;
    }

    /**
     * Wait state for a data question received during preview. A full-store
     * trial is never blocked here; only the period before the 90-day history
     * is ready produces the honest "ask again later" answer.
     */
    public WaitInfo waitFor(long vendorId, long outletId) {
        AiTrialService.TrialView trial = trials.describe(outletId, vendorId);
        if (!trial.previewActive()) return WaitInfo.inactive();
        Map<String, Object> view = firstReadiness(vendorId, outletId);
        return estimateWait(clock.instant(), map(view == null ? null : view.get("sync")));
    }

    /**
     * Converts a quick-snapshot sync state into a short, explicit wait. We
     * only publish a minute range while the managed backfill is inside the
     * measured window; a stalled or unknown stage gets no invented countdown.
     */
    public static WaitInfo estimateWait(Instant now, Map<String, Object> sync) {
        String stage = sync == null ? "starting" : String.valueOf(sync.getOrDefault("stage", "starting"));
        long coverage = number(sync == null ? null : sync.get("salesCoverageDays"));
        long target = number(sync == null ? null : sync.get("targetCoverageDays"));
        if (target <= 0) target = 90;
        // The sales-history capability is authority, not the trial state or
        // the older aggregate stage label. Once the 90-day import is ready,
        // the open-ended earlier-history backfill must not gate questions.
        if (sync != null && (Boolean.TRUE.equals(sync.get("initialSalesDone"))
                || "ready".equals(stage) || "limited".equals(stage))
                || salesHistoryStageReady(sync)) {
            return WaitInfo.inactive();
        }
        if ("backfilling".equals(stage)) {
            Instant started = instant(sync.get("backfillStartedAt"));
            if (started == null) started = now;
            if ("INITIAL_SALES".equals(String.valueOf(sync.getOrDefault("pendingKind", "")))) {
                // The managed backfill really exists. Use its own start and the
                // measured 5.5-8 minute duration.
                return estimateWindow(now, stage, started, coverage, target,
                        EXPECTED_BACKFILL_SECONDS, UPPER_BACKFILL_SECONDS);
            }
            // Snapshot is imported but the INITIAL_SALES run is only scheduled.
            // Do not count down to zero and then reset when the shared scheduler
            // picks the work up. Use the observed first-snapshot-to-full window.
            return estimateWindow(now, stage, started, coverage, target,
                    EXPECTED_SNAPSHOT_TO_FULL_SECONDS, UPPER_SNAPSHOT_TO_FULL_SECONDS);
        }
        if ("retrying".equals(stage)) {
            // A paused import has a real retry time, not a countdown. Publish
            // that time separately so the owner does not see a minute estimate
            // that disappears and then restarts after every failed attempt.
            return new WaitInfo(true, stage, null, null, null, null, coverage, target,
                    instant(sync.get("nextRunAt")));
        }
        return new WaitInfo(true, stage, null, null, null, null, coverage, target);
    }

    /**
     * Time a first store snapshot from the start of its managed run. Only a
     * real start time gets a range; a queued or started-at-unknown snapshot
     * gets no invented countdown. Past the measured window the stage remains
     * active but its minute range becomes null, just like sales history.
     */
    public static WaitInfo estimateSnapshot(Instant now, Instant startedAt) {
        if (startedAt == null) {
            return new WaitInfo(true, "snapshot", null, null, null, null, 0, 90);
        }
        return estimateWindow(now, "snapshot", startedAt, 0, 90,
                EXPECTED_SNAPSHOT_SECONDS, UPPER_SNAPSHOT_SECONDS);
    }

    private static boolean salesHistoryStageReady(Map<String, Object> sync) {
        if (sync == null || !(sync.get("stages") instanceof List<?> stages)) return false;
        for (Object raw : stages) {
            if (!(raw instanceof Map<?, ?> item)) continue;
            if ("sales90d".equals(item.get("key")) && "ready".equals(item.get("state"))) return true;
        }
        return false;
    }

    private static WaitInfo estimateWindow(Instant now, String stage, Instant startedAt,
                                           long coverage, long target,
                                           long expectedSeconds, long upperSeconds) {
        Instant earliest = startedAt.plusSeconds(expectedSeconds);
        Instant latest = startedAt.plusSeconds(upperSeconds);
        if (!latest.isAfter(now)) {
            // Past the measured duration and still running: do not keep telling
            // the owner "one more minute" indefinitely.
            return new WaitInfo(true, stage, null, null, null, null, coverage, target);
        }
        int max = Math.max(1, ceilMinutes(Duration.between(now, latest).getSeconds()));
        int min = earliest.isAfter(now)
                ? Math.max(1, ceilMinutes(Duration.between(now, earliest).getSeconds()))
                : 1;
        if (min > max) min = max;
        return new WaitInfo(true, stage, min, max,
                earliest.isAfter(now) ? earliest : null, latest, coverage, target);
    }

    private static int ceilMinutes(long seconds) {
        return (int) Math.max(0, (seconds + 59L) / 60L);
    }

    /**
     * The only reply a question receives before the full history is ready.
     * It contains the current estimate and deliberately promises no answer,
     * report, or guess from a one-day snapshot.
     */
    public static String waitingMessage(WaitInfo wait, String requestedLanguage, String question) {
        boolean chinese = chinese(requestedLanguage, question);
        if ("retrying".equals(wait.stage())) {
            if (chinese) {
                return "第一份门店快照报告已经可以看了。销售历史导入暂时中断，系统会自动重试；"
                        + "已有快照和报告不受影响。在销售历史就绪前，我不会只凭一天的数据猜测答案。";
            }
            return "Your first snapshot report is ready to read now. The sales-history import is paused "
                    + "and the system will retry automatically; your snapshot and reports stay available. "
                    + "I will not guess an answer from a single day before the sales history is ready.";
        }
        if (wait.minutesMin() != null && wait.minutesMax() != null) {
            String range = wait.minutesMin().equals(wait.minutesMax())
                    ? String.valueOf(wait.minutesMin())
                    : wait.minutesMin() + "-" + wait.minutesMax();
            if (chinese) {
                return "第一份门店快照报告已经可以看了。要准确回答这个问题并生成详细报告，还需要等待约 "
                        + range + " 分钟，让销售历史导入完成。我不会只凭一天的数据猜测。完整报告就绪后，请再问一次，我会回答这个问题。";
            }
            return "Your first snapshot report is ready to read now. To answer this question accurately and produce your detailed report, I need about "
                    + range + " more minutes to finish importing your sales history. I will not guess from a single day. "
                    + "When the full report is ready, ask again and I will answer this question.";
        }
        if (chinese) {
            return "第一份门店快照报告已经可以看了。要准确回答这个问题并生成详细报告，还需要等销售历史导入完成。"
                    + "这一步比平常久，所以我现在不能给出可靠的分钟估算，也不会只凭一天的数据猜测。完整报告就绪后，请再问一次，我会回答这个问题。";
        }
        return "Your first snapshot report is ready to read now. To answer this question accurately and produce your detailed report, "
                + "Orithos still needs to finish importing your sales history. This step is taking longer than usual, so I cannot give "
                + "a reliable minute estimate right now. I will not guess from a single day. When the full report is ready, ask again "
                + "and I will answer this question.";
    }

    private static boolean chinese(String requestedLanguage, String question) {
        if ("zh".equalsIgnoreCase(requestedLanguage)) return true;
        if ("en".equalsIgnoreCase(requestedLanguage)) return false;
        return question != null && question.codePoints()
                .anyMatch(point -> Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN);
    }

    private Map<String, Object> firstReadiness(long vendorId, long outletId) {
        List<Long> sourceIds = jdbc.queryForList(
                "SELECT id FROM connector_source WHERE outlet_id = ? AND vendor_id = ? ORDER BY id DESC",
                Long.class, outletId, vendorId);
        for (Long sourceId : sourceIds) {
            try {
                Map<String, Object> view = readiness.readiness(sourceId, vendorId, outletId);
                if (lastBusinessDate(view) != null) return view;
            } catch (RuntimeException ignored) {
                // One incomplete source must not hide another usable one.
            }
        }
        return null;
    }

    private static LocalDate lastBusinessDate(Map<String, Object> view) {
        Object raw = map(view.get("sales")).get("lastBusinessDate");
        if (raw instanceof LocalDate date) return date;
        if (raw instanceof java.sql.Date date) return date.toLocalDate();
        if (raw != null) {
            try {
                return LocalDate.parse(String.valueOf(raw));
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<Map<String, Object>> topProducts(Object raw) {
        if (!(raw instanceof List<?> rows)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> row)) continue;
            String name = row.get("name") == null ? "" : String.valueOf(row.get("name"));
            if (name.isBlank()) continue;
            Map<String, Object> product = new LinkedHashMap<>();
            product.put("name", name);
            product.put("revenue", row.get("revenue"));
            product.put("quantity", row.get("quantity"));
            result.add(product);
            if (result.size() == 5) break;
        }
        return result;
    }

    private static Map<String, Object> inventory(Map<String, Object> overview) {
        long active = number(overview.get("inventorySkuCount"));
        long inStock = number(overview.get("inventoryPositiveSkuCount"));
        long negative = number(overview.get("negativeStockProducts"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("unitsOnHand", overview.get("inventoryUnits"));
        result.put("activeSkus", overview.get("inventorySkuCount"));
        result.put("inStockSkus", overview.get("inventoryPositiveSkuCount"));
        result.put("negativeStockSkus", overview.get("negativeStockProducts"));
        result.put("zeroStockSkus", Math.max(0L, active - inStock - negative));
        result.put("available", overview.get("inventoryAvailable"));
        result.put("status", overview.get("inventoryStatus"));
        return result;
    }

    private static Map<String, Object> costCoverage(Map<String, Object> view) {
        Map<String, Object> coverage = map(view.get("pricingCoverage"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mappedSkus", coverage.get("mapped"));
        result.put("costedSkus", coverage.get("costed"));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> source ? (Map<String, Object>) source : Map.of();
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Instant.parse(text);
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static long number(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value == null) return 0L;
        try {
            return new BigDecimal(String.valueOf(value)).longValue();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    /**
     * A null range is intentional. It means the measured window has elapsed
     * or there is no managed backfill to time, so the UI says "still working"
     * instead of inventing a countdown.
     */
    public record WaitInfo(boolean active, String stage, Integer minutesMin, Integer minutesMax,
                           Instant earliestReadyAt, Instant latestReadyAt,
                           long coverageDays, long targetCoverageDays, Instant nextRetryAt) {
        public WaitInfo(boolean active, String stage, Integer minutesMin, Integer minutesMax,
                        Instant earliestReadyAt, Instant latestReadyAt,
                        long coverageDays, long targetCoverageDays) {
            this(active, stage, minutesMin, minutesMax, earliestReadyAt, latestReadyAt,
                    coverageDays, targetCoverageDays, null);
        }

        public static WaitInfo inactive() {
            return new WaitInfo(false, "ready", null, null, null, null, 0L, 90L, null);
        }
    }
}
