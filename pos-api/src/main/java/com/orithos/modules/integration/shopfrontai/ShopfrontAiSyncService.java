package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.integration.connector.ConnectorCatalogImportService;
import com.orithos.modules.integration.connector.ConnectorSalesImportService;
import com.orithos.modules.integration.connector.ConnectorService;
import com.orithos.modules.workspace.AiTrialService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Drives the reused Shopfront crawler for AI-only connections.
 *
 * <p>The crawler keeps its scheduler and sign-in logic. This POS-side
 * coordinator only asks the crawler for a read-only source sync, follows the
 * existing crawler job, pulls its normalized export, stages it in the same
 * connector tables used by the AI funnel, and promotes it to AI facts.</p>
 */
@Service
public class ShopfrontAiSyncService {
    private static final Logger log = LoggerFactory.getLogger(ShopfrontAiSyncService.class);
    private static final int PRODUCT_PAGE = 500;
    private static final int SALES_PAGE = 100;
    public static final int INITIAL_SALES_DAYS = 90;
    public static final int HISTORY_CHUNK_DAYS = 90;
    public static final LocalDate HISTORY_TARGET_START = LocalDate.of(2010, 1, 1);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ConnectorService connectors;
    private final ConnectorCatalogImportService catalogImport;
    private final ConnectorSalesImportService salesImport;
    private final AiTrialService aiTrial;
    private final BusinessTimezoneService timezones;
    private final ShopfrontCrawlerGateway crawler;

    public ShopfrontAiSyncService(JdbcTemplate jdbc, ObjectMapper objectMapper,
                                  ConnectorService connectors,
                                  ConnectorCatalogImportService catalogImport,
                                  ConnectorSalesImportService salesImport,
                                  AiTrialService aiTrial, BusinessTimezoneService timezones,
                                  ShopfrontCrawlerGateway crawler) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.connectors = connectors;
        this.catalogImport = catalogImport;
        this.salesImport = salesImport;
        this.aiTrial = aiTrial;
        this.timezones = timezones;
        this.crawler = crawler;
    }

    /** Process due connections and running crawler jobs for one vendor shard. */
    public void tickForVendor(Long vendorId) {
        Instant now = Instant.now();
        List<ConnectionRow> rows = jdbc.query("""
                SELECT c.source_id, c.vendor_id, c.outlet_id, c.crawler_store_key,
                       c.pending_job_id, c.pending_kind, c.pending_run_id,
                       c.pending_from_date, c.pending_to_date, c.initial_sales_done,
                       c.last_full_snapshot_at, c.last_completed_at,
                       c.history_started_at, c.history_completed_at,
                       c.history_cursor_date, c.history_earliest_date,
                       s.interval_minutes, s.timezone, s.next_run_at
                  FROM shopfront_ai_connection c
                  JOIN connector_source s ON s.id = c.source_id
                  JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = c.vendor_id
                 WHERE s.adapter_key = ? AND s.status = 'ACTIVE' AND s.test_passed_at IS NOT NULL
                   AND o.workspace_mode = 'AI_ONLY' AND o.deleted_at IS NULL
                   AND NOT EXISTS (
                       SELECT 1 FROM outlet_ai_entitlement e
                        WHERE e.outlet_id = c.outlet_id AND e.vendor_id = c.vendor_id
                          AND (e.status = 'EXPIRED'
                               OR (e.status = 'TRIAL' AND e.trial_ends_at IS NOT NULL
                                   AND e.trial_ends_at <= ?))
                   )
                   """ + (vendorId != null ? " AND c.vendor_id = ?" : "")
                        + " ORDER BY c.source_id",
                (rs, rowNum) -> new ConnectionRow(
                        rs.getLong("source_id"), rs.getLong("vendor_id"), rs.getLong("outlet_id"),
                        rs.getString("crawler_store_key"), nullableLong(rs.getObject("pending_job_id")),
                        rs.getString("pending_kind"), nullableLong(rs.getObject("pending_run_id")),
                        rs.getObject("pending_from_date") == null ? null : rs.getDate("pending_from_date").toLocalDate(),
                        rs.getObject("pending_to_date") == null ? null : rs.getDate("pending_to_date").toLocalDate(),
                        rs.getBoolean("initial_sales_done"), instant(rs.getTimestamp("last_full_snapshot_at")),
                        instant(rs.getTimestamp("last_completed_at")),
                        instant(rs.getTimestamp("history_started_at")),
                        instant(rs.getTimestamp("history_completed_at")),
                        rs.getObject("history_cursor_date") == null ? null : rs.getDate("history_cursor_date").toLocalDate(),
                        rs.getObject("history_earliest_date") == null ? null : rs.getDate("history_earliest_date").toLocalDate(),
                        rs.getInt("interval_minutes"), rs.getString("timezone"),
                        instant(rs.getTimestamp("next_run_at"))),
                vendorId != null
                        ? new Object[]{ConnectorService.SHOPFRONT_AI_ADAPTER, Timestamp.from(now), vendorId}
                        : new Object[]{ConnectorService.SHOPFRONT_AI_ADAPTER, Timestamp.from(now)});
        for (ConnectionRow row : rows) {
            try {
                if (row.pendingJobId() != null) {
                    followPending(row);
                } else if (row.nextRunAt() == null || !row.nextRunAt().isAfter(now)) {
                    startNext(row, now);
                }
            } catch (RuntimeException error) {
                log.warn("Shopfront AI connection tick failed sourceId={} exceptionType={}",
                        row.sourceId(), error.getClass().getSimpleName());
            }
        }
    }

    private void startNext(ConnectionRow row, Instant now) {
        // A process crash between creating a managed run and persisting its
        // crawler job id must not block this source forever.
        Timestamp staleBefore = Timestamp.from(now.minus(Duration.ofMinutes(5)));
        jdbc.update("""
                UPDATE connector_run
                   SET status = 'FAILED', error_code = 'ABANDONED', error_message = ?,
                       finished_at = ?, updated_at = ?
                 WHERE source_id = ? AND status = 'RUNNING' AND started_at < ?
                """, "The bridge restarted before recording a crawler job; scheduling a new sync.",
                Timestamp.from(now), Timestamp.from(now), row.sourceId(), staleBefore);
        ZoneId zone = ZoneId.of(row.timezone() == null || row.timezone().isBlank()
                ? timezones.zoneForVendor(row.vendorId()).getId() : row.timezone());
        LocalDate today = LocalDate.now(zone);
        LocalDate from;
        LocalDate to;
        boolean fullSnapshot;
        String kind;
        boolean historyJob = false;
        if (!row.initialSalesDone()) {
            if (row.lastFullSnapshotAt() == null) {
                // The crawler's full inventory snapshot must target one
                // business date. Use the last completed business day rather
                // than the calendar day currently in progress: just after
                // midnight "today" has no sales yet, which left the preview
                // empty and forced the owner to wait for the entire history
                // backfill before seeing any value. Yesterday's sales plus
                // current stock are a usable basic snapshot immediately.
                from = initialSnapshotBusinessDate(today);
                to = from;
                fullSnapshot = true;
                kind = "INITIAL_SNAPSHOT";
            } else {
                from = today.minusDays(INITIAL_SALES_DAYS - 1L);
                to = today;
                fullSnapshot = false;
                kind = "INITIAL_SALES";
            }
        } else {
            boolean snapshotDue = row.lastFullSnapshotAt() == null
                    || !row.lastFullSnapshotAt().plus(Duration.ofHours(24)).isAfter(now);
            boolean incrementalDue = row.lastCompletedAt() == null
                    || !row.lastCompletedAt().plus(Duration.ofMinutes(Math.max(1, row.intervalMinutes()))).isAfter(now);
            if (snapshotDue || incrementalDue) {
                if (snapshotDue) {
                    from = today;
                    to = today;
                    fullSnapshot = true;
                    kind = "FULL_SNAPSHOT";
                } else {
                    from = today.minusDays(2);
                    to = today;
                    fullSnapshot = false;
                    kind = "INCREMENTAL";
                }
            } else if (row.historyCompletedAt() == null) {
                // Older stores already finished their 90-day initial stage
                // before this column existed. Start at the day before that
                // window rather than re-importing the same 90 days.
                LocalDate cursor = row.historyCursorDate() != null
                        ? row.historyCursorDate() : today.minusDays(INITIAL_SALES_DAYS);
                if (cursor.isBefore(HISTORY_TARGET_START)) {
                    finishEmptyHistory(row, now);
                    return;
                }
                from = cursor.minusDays(HISTORY_CHUNK_DAYS - 1L);
                if (from.isBefore(HISTORY_TARGET_START)) from = HISTORY_TARGET_START;
                to = cursor;
                fullSnapshot = false;
                kind = "HISTORY_SALES";
                historyJob = true;
            } else {
                return;
            }
        }

        Map<String, Object> run = connectors.beginManagedRun(row.sourceId(), row.vendorId(), row.outletId(), "SCHEDULED");
        long runId = ((Number) run.get("id")).longValue();
        long jobId;
        try {
            jobId = "HISTORY_SALES".equals(kind)
                    ? crawler.triggerSalesOnlySync(row.crawlerStoreKey(), from, to)
                    : "INITIAL_SNAPSHOT".equals(kind)
                    ? crawler.triggerFastInitialSnapshot(row.crawlerStoreKey(), from, to)
                    : crawler.triggerSourceOnlySync(row.crawlerStoreKey(), from, to, fullSnapshot);
        } catch (RuntimeException error) {
            String message = safeMessage(error.getMessage());
            try {
                connectors.finishManagedRun(runId, row.vendorId(),
                        new ConnectorService.FinishRequest("FAILED", "CRAWLER_TRIGGER_FAILED",
                                message, false, null));
            } catch (RuntimeException finishError) {
                log.warn("Shopfront AI trigger failure could not be recorded runId={}", runId);
            }
            recordFailure(row, "CRAWLER_TRIGGER_FAILED", message, now);
            return;
        }
        Instant ts = Instant.now();
        if (historyJob) {
            jdbc.update("""
                    UPDATE shopfront_ai_connection
                       SET pending_job_id = ?, pending_kind = ?, pending_run_id = ?,
                           pending_from_date = ?, pending_to_date = ?,
                           history_started_at = COALESCE(history_started_at, ?), updated_at = ?
                     WHERE source_id = ?
                    """, jobId, kind, runId, Date.valueOf(from), Date.valueOf(to),
                    Timestamp.from(ts), Timestamp.from(ts), row.sourceId());
        } else {
            jdbc.update("""
                    UPDATE shopfront_ai_connection
                       SET pending_job_id = ?, pending_kind = ?, pending_run_id = ?,
                           pending_from_date = ?, pending_to_date = ?, updated_at = ?
                     WHERE source_id = ?
                    """, jobId, kind, runId, Date.valueOf(from), Date.valueOf(to),
                    Timestamp.from(ts), row.sourceId());
        }
    }

    private void finishEmptyHistory(ConnectionRow row, Instant now) {
        Timestamp ts = Timestamp.from(now);
        jdbc.update("""
                UPDATE shopfront_ai_connection
                   SET history_completed_at = COALESCE(history_completed_at, ?), updated_at = ?
                 WHERE source_id = ?
                """, ts, ts, row.sourceId());
        jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                Timestamp.from(now.plus(Duration.ofMinutes(Math.max(1, row.intervalMinutes())))), ts, row.sourceId());
    }

    private void followPending(ConnectionRow row) {
        JsonNode status = crawler.syncStatus(row.crawlerStoreKey());
        JsonNode job = findJob(status, row.pendingJobId());
        if (job == null) {
            fail(row, "CRAWLER_JOB_UNKNOWN", "The Shopfront crawler job could not be found.");
            return;
        }
        String state = job.path("status").asText("").toLowerCase();
        if ("queued".equals(state) || "running".equals(state)) return;
        if (!"completed".equals(state)) {
            String error = job.path("error").asText("");
            fail(row, "CRAWLER_" + state.toUpperCase(), error.isBlank()
                    ? "Shopfront sync ended with status " + state + "." : error);
            return;
        }
        complete(row, job);
    }

    private void complete(ConnectionRow row, JsonNode job) {
        if (row.pendingRunId() == null || row.pendingFromDate() == null || row.pendingToDate() == null) {
            fail(row, "BRIDGE_STATE_INVALID", "The Shopfront bridge is missing its pending sync state.");
            return;
        }
        long runId = row.pendingRunId();
        Instant now = Instant.now();
        boolean historyJob = "HISTORY_SALES".equals(row.pendingKind());
        int productCount = 0;
        int salesCount;
        int inventoryCount = 0;
        boolean inventoryComplete = false;
        try {
            if (!historyJob) {
                productCount = ingestProducts(row, runId);
                if ("INITIAL_SNAPSHOT".equals(row.pendingKind()) || "FULL_SNAPSHOT".equals(row.pendingKind())) {
                    JsonNode inventory = crawler.exportInventory(row.crawlerStoreKey());
                    List<Map<String, Object>> records = convertRecords(inventory.get("data"));
                    Set<String> outletIds = new HashSet<>();
                    for (Map<String, Object> record : records) {
                        Object outletId = record.get("outletExternalId");
                        if (outletId != null && !String.valueOf(outletId).isBlank()) {
                            outletIds.add(String.valueOf(outletId));
                        }
                    }
                    if (outletIds.size() > 1) {
                        fail(row, "MULTI_OUTLET_UNSUPPORTED",
                                "This Shopfront sign-in has " + outletIds.size()
                                        + " outlets. Connect one outlet per Orithos store.");
                        return;
                    }
                    inventoryCount = records.size();
                    inventoryComplete = inventory.path("complete").asBoolean(false);
                    ingestInBatches(row, runId, "inventory", records);
                }
            }
            salesCount = ingestSales(row, runId, row.pendingFromDate(), row.pendingToDate());
        } catch (RuntimeException error) {
            fail(row, "EXPORT_FAILED", safeMessage(error.getMessage()));
            return;
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        if (!historyJob) {
            summary.put("products", Map.of("complete", true, "records", productCount));
        }
        summary.put("sales", Map.of("complete", true, "records", salesCount));
        if (historyJob) {
            summary.put("history", Map.of("complete", true,
                    "from", row.pendingFromDate().toString(), "to", row.pendingToDate().toString()));
        }
        if ("INITIAL_SNAPSHOT".equals(row.pendingKind()) || "FULL_SNAPSHOT".equals(row.pendingKind())) {
            summary.put("inventory", Map.of("complete", inventoryComplete, "records", inventoryCount));
        }
        if (("INITIAL_SNAPSHOT".equals(row.pendingKind()) || "FULL_SNAPSHOT".equals(row.pendingKind()))
                && !inventoryComplete) {
            // Never advance past the snapshot stage without a verified complete
            // stock manifest: otherwise the store can look connected while AI
            // inventory answers run on an empty or stale snapshot.
            try {
                connectors.finishManagedRun(runId, row.vendorId(),
                        new ConnectorService.FinishRequest("FAILED", "INVENTORY_INCOMPLETE",
                                "The stock snapshot was incomplete. It will be retried.", false, summary));
            } catch (RuntimeException error) {
                log.warn("Shopfront AI could not record incomplete inventory runId={} exceptionType={}",
                        runId, error.getClass().getSimpleName());
            }
            recordFailure(row, "INVENTORY_INCOMPLETE",
                    "The stock snapshot was incomplete. It will be retried.", now);
            return;
        }
        try {
            connectors.finishManagedRun(runId, row.vendorId(),
                    new ConnectorService.FinishRequest("SUCCEEDED", null, null, false, summary));
        } catch (RuntimeException error) {
            log.warn("Shopfront AI could not finish managed run runId={} exceptionType={}",
                    runId, error.getClass().getSimpleName());
            recordFailure(row, "RUN_FINISH_FAILED", "The synced data could not be recorded. It will be retried.", now);
            return;
        }
        if (historyJob) {
            if (!promoteHistory(row)) {
                recordFailure(row, "SALES_IMPORT_FAILED",
                        "The historical sales export was recorded but could not be added to reporting. It will be retried.", now);
                return;
            }
        } else {
            if (!promote(row, inventoryComplete)) {
                recordFailure(row, "IMPORT_FAILED",
                        "The Shopfront data was downloaded but could not be fully applied. It will be retried.", now);
                return;
            }
        }
        Instant completedAt = Instant.now();
        String nextKind = row.pendingKind();
        boolean initialSalesDone = row.initialSalesDone() || "INITIAL_SALES".equals(nextKind);
        if (historyJob) {
            LocalDate nextCursor = row.pendingFromDate().minusDays(1);
            boolean historyComplete = !row.pendingFromDate().isAfter(HISTORY_TARGET_START);
            Instant nextRun = completedAt.plus(Duration.ofMinutes(Math.max(1, row.intervalMinutes())));
            jdbc.update("""
                    UPDATE shopfront_ai_connection
                       SET pending_job_id = NULL, pending_kind = NULL, pending_run_id = NULL,
                           pending_from_date = NULL, pending_to_date = NULL,
                           last_completed_at = ?,
                           history_cursor_date = ?, history_earliest_date = ?,
                           history_started_at = COALESCE(history_started_at, ?),
                           history_completed_at = ?,
                           last_error_code = NULL, last_error_message = NULL, updated_at = ?
                     WHERE source_id = ?
                    """, Timestamp.from(completedAt), Date.valueOf(nextCursor), Date.valueOf(row.pendingFromDate()),
                    Timestamp.from(completedAt), historyComplete ? Timestamp.from(completedAt) : null,
                    Timestamp.from(completedAt), row.sourceId());
            jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                    Timestamp.from(historyComplete ? nextRun : completedAt), Timestamp.from(completedAt), row.sourceId());
            return;
        }
        Instant lastFull = ("INITIAL_SNAPSHOT".equals(nextKind) || "FULL_SNAPSHOT".equals(nextKind))
                ? completedAt : row.lastFullSnapshotAt();
        boolean historyRemaining = row.historyCompletedAt() == null;
        Instant nextRun = (!initialSalesDone || historyRemaining)
                ? completedAt
                : completedAt.plus(Duration.ofMinutes(Math.max(1, row.intervalMinutes())));
        LocalDate historyCursor = "INITIAL_SALES".equals(nextKind)
                ? row.pendingFromDate().minusDays(1) : row.historyCursorDate();
        jdbc.update("""
                UPDATE shopfront_ai_connection
                   SET pending_job_id = NULL, pending_kind = NULL, pending_run_id = NULL,
                       pending_from_date = NULL, pending_to_date = NULL,
                       initial_sales_done = ?, last_full_snapshot_at = ?,
                       last_completed_at = ?, history_cursor_date = ?,
                       last_error_code = NULL, last_error_message = NULL,
                       updated_at = ?
                 WHERE source_id = ?
                """, initialSalesDone, Timestamp.from(lastFull), Timestamp.from(completedAt),
                historyCursor == null ? null : Date.valueOf(historyCursor),
                Timestamp.from(completedAt), row.sourceId());
        if ("INITIAL_SALES".equals(nextKind)) {
            jdbc.update("""
                    UPDATE shopfront_ai_connection
                       SET initial_sales_completed_at = COALESCE(initial_sales_completed_at, ?)
                     WHERE source_id = ?
                    """, Timestamp.from(completedAt), row.sourceId());
        }
        jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                Timestamp.from(nextRun), Timestamp.from(completedAt), row.sourceId());
    }

    private boolean promoteHistory(ConnectionRow row) {
        try {
            salesImport.importSales(row.sourceId(), row.vendorId(), row.outletId(), null);
            return true;
        } catch (RuntimeException error) {
            log.warn("Shopfront AI historical sales import failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
            return false;
        }
    }

    /** The latest completed local business day; never the day still in progress. */
    static LocalDate initialSnapshotBusinessDate(LocalDate localToday) {
        return localToday.minusDays(1);
    }

    private boolean promote(ConnectionRow row, boolean inventoryComplete) {
        boolean ok = true;
        try {
            connectors.matchProductsByBarcode(row.sourceId(), row.vendorId(), row.outletId(), null);
        } catch (RuntimeException error) {
            log.warn("Shopfront AI barcode match failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
            ok = false;
        }
        try {
            Map<String, Object> bootstrap = connectors.bootstrapProductsFromStaged(
                    row.sourceId(), row.vendorId(), row.outletId(), null);
            log.info("Shopfront AI catalog bootstrap sourceId={} candidates={} created={} failed={} elapsedMs={}",
                    row.sourceId(), bootstrap.get("candidates"), bootstrap.get("created"),
                    bootstrap.get("failed"), bootstrap.get("elapsedMs"));
        } catch (RuntimeException error) {
            log.warn("Shopfront AI product bootstrap failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
            ok = false;
        }
        try {
            catalogImport.importProducts(row.sourceId(), row.vendorId(), row.outletId(), null);
        } catch (RuntimeException error) {
            log.warn("Shopfront AI product import failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
            ok = false;
        }
        if (inventoryComplete) {
            try {
                connectors.importInventory(row.sourceId(), row.vendorId(), row.outletId(), null);
            } catch (RuntimeException error) {
                log.warn("Shopfront AI inventory import failed sourceId={} exceptionType={}",
                        row.sourceId(), error.getClass().getSimpleName());
                ok = false;
            }
        }
        try {
            salesImport.importSales(row.sourceId(), row.vendorId(), row.outletId(), null);
        } catch (RuntimeException error) {
            log.warn("Shopfront AI sales import failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
            ok = false;
        }
        if (!ok) return false;
        try {
            aiTrial.maybeStartTrial(row.outletId(), row.vendorId());
        } catch (RuntimeException error) {
            log.warn("Shopfront AI trial check failed sourceId={} exceptionType={}",
                    row.sourceId(), error.getClass().getSimpleName());
        }
        return true;
    }

    private int ingestProducts(ConnectionRow row, long runId) {
        int count = 0;
        int page = 1;
        long total = -1;
        while (true) {
            JsonNode response = crawler.exportProducts(row.crawlerStoreKey(), page, PRODUCT_PAGE);
            JsonNode data = response.get("data");
            List<Map<String, Object>> records = convertRecords(data);
            long declaredTotal = response.path("pagination").path("total").asLong(-1);
            if (total < 0) total = declaredTotal;
            if (records.isEmpty() && count < total) {
                throw new IllegalStateException("Shopfront product export ended before its declared total.");
            }
            ingestInBatches(row, runId, "products", records);
            count += records.size();
            if (records.isEmpty() || count >= Math.max(total, 0)) break;
            page++;
            if (page > 10_000) throw new IllegalStateException("Shopfront product export did not terminate.");
        }
        if (total >= 0 && count != total) {
            throw new IllegalStateException("Shopfront product export count did not match its declared total.");
        }
        return count;
    }

    private int ingestSales(ConnectionRow row, long runId, LocalDate from, LocalDate to) {
        int count = 0;
        int page = 1;
        long total = -1;
        while (true) {
            JsonNode response = crawler.exportSales(row.crawlerStoreKey(), from, to, page, SALES_PAGE);
            JsonNode data = response.get("data");
            List<Map<String, Object>> records = convertRecords(data);
            long declaredTotal = response.path("pagination").path("total").asLong(-1);
            if (total < 0) total = declaredTotal;
            if (records.isEmpty() && count < total) {
                throw new IllegalStateException("Shopfront sales export ended before its declared total.");
            }
            ingestInBatches(row, runId, "sales", records);
            count += records.size();
            if (records.isEmpty() || count >= Math.max(total, 0)) break;
            page++;
            if (page > 100_000) throw new IllegalStateException("Shopfront sales export did not terminate.");
        }
        if (total >= 0 && count != total) {
            throw new IllegalStateException("Shopfront sales export count did not match its declared total.");
        }
        return count;
    }

    private void ingestInBatches(ConnectionRow row, long runId, String dataset,
                                 List<Map<String, Object>> records) {
        int batch = 500;
        for (int offset = 0; offset < records.size(); offset += batch) {
            List<Map<String, Object>> chunk = new ArrayList<>(
                    records.subList(offset, Math.min(records.size(), offset + batch)));
            connectors.ingestManagedRecords(runId, row.vendorId(),
                    new ConnectorService.RecordsRequest(dataset, chunk));
        }
    }

    private List<Map<String, Object>> convertRecords(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        return objectMapper.convertValue(node, new TypeReference<List<Map<String, Object>>>() {});
    }

    private void fail(ConnectionRow row, String code, String message) {
        Instant now = Instant.now();
        if (row.pendingRunId() != null) {
            try {
                connectors.finishManagedRun(row.pendingRunId(), row.vendorId(),
                        new ConnectorService.FinishRequest("FAILED", code, safeMessage(message), false, null));
            } catch (RuntimeException error) {
                log.warn("Shopfront AI could not record failed run sourceId={} exceptionType={}",
                        row.sourceId(), error.getClass().getSimpleName());
            }
        }
        recordFailure(row, code, message, now);
    }

    private void recordFailure(ConnectionRow row, String code, String message, Instant now) {
        String safe = safeMessage(message);
        Timestamp ts = Timestamp.from(now);
        jdbc.update("""
                UPDATE shopfront_ai_connection
                   SET pending_job_id = NULL, pending_kind = NULL, pending_run_id = NULL,
                       pending_from_date = NULL, pending_to_date = NULL,
                       last_error_code = ?, last_error_message = ?, updated_at = ?
                 WHERE source_id = ?
                """, code, safe, ts, row.sourceId());
        jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                Timestamp.from(now.plus(Duration.ofMinutes(Math.min(5, Math.max(1, row.intervalMinutes()))))),
                ts, row.sourceId());
    }

    private static JsonNode findJob(JsonNode root, long jobId) {
        JsonNode rows = root == null ? null : root.get("data");
        if (rows != null && rows.isArray()) {
            for (JsonNode row : rows) {
                if (row.path("id").asLong(-1) == jobId) return row;
            }
        }
        return null;
    }

    private static String safeMessage(String value) {
        if (value == null || value.isBlank()) return "Shopfront sync failed.";
        String clean = value.replaceAll("[\\r\\n]+", " ").trim();
        clean = SyncErrorMessage.friendly(clean);
        return clean.length() > 500 ? clean.substring(0, 500) : clean;
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record ConnectionRow(long sourceId, long vendorId, long outletId,
                                 String crawlerStoreKey, Long pendingJobId, String pendingKind,
                                 Long pendingRunId, LocalDate pendingFromDate, LocalDate pendingToDate,
                                 boolean initialSalesDone, Instant lastFullSnapshotAt,
                                 Instant lastCompletedAt, Instant historyStartedAt,
                                 Instant historyCompletedAt, LocalDate historyCursorDate,
                                 LocalDate historyEarliestDate,
                                 int intervalMinutes, String timezone, Instant nextRunAt) {}
}
