package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.integration.connector.ConnectorService;
import com.orithos.modules.integration.connector.ConnectorReadinessService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reuses the existing Shopfront crawler for the AI-only funnel.
 *
 * <p>The crawler owns sign-in, sessions and scheduling. This service only
 * keeps the outlet-to-crawler-store link, calls the existing crawler API, and
 * maps its read-only export into the connector staging already used by AI
 * facts. SCA credentials never enter a connector_credential row.</p>
 */
@Service
public class ShopfrontAiConnectionService {
    private static final String ADAPTER = ConnectorService.SHOPFRONT_AI_ADAPTER;
    private final JdbcTemplate jdbc;
    private final ShopfrontCrawlerGateway crawler;
    private final BusinessTimezoneService timezones;
    private final ConnectorReadinessService readiness;

    public ShopfrontAiConnectionService(JdbcTemplate jdbc, ShopfrontCrawlerGateway crawler,
                                        BusinessTimezoneService timezones, ConnectorReadinessService readiness) {
        this.jdbc = jdbc;
        this.crawler = crawler;
        this.timezones = timezones;
        this.readiness = readiness;
    }

    public Map<String, Object> view(long vendorId, long outletId) {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT s.id AS source_id, s.name, s.status, s.test_passed_at, s.next_run_at,
                       s.last_success_at, s.last_status, s.last_error_code, s.interval_minutes,
                       c.crawler_store_key, c.shopfront_vendor, c.pending_job_id, c.pending_kind, c.pending_run_id,
                       c.pending_from_date, c.pending_to_date, c.initial_sales_done,
                       c.last_full_snapshot_at, c.last_completed_at, c.last_error_code AS bridge_error_code,
                       c.last_error_message AS bridge_error_message
                  FROM shopfront_ai_connection c
                  JOIN connector_source s ON s.id = c.source_id
                 WHERE c.vendor_id = ? AND c.outlet_id = ? AND s.adapter_key = ?
                """, (rs, rowNum) -> {
            Map<String, Object> view = new LinkedHashMap<>();
            boolean connected = "ACTIVE".equals(rs.getString("status")) && rs.getTimestamp("test_passed_at") != null;
            view.put("exists", true);
            view.put("connected", connected);
            view.put("sourceId", rs.getLong("source_id"));
            view.put("name", rs.getString("name"));
            view.put("crawlerStoreKey", rs.getString("crawler_store_key"));
            view.put("shopfrontVendor", rs.getString("shopfront_vendor"));
            view.put("status", rs.getString("status"));
            view.put("intervalMinutes", rs.getInt("interval_minutes"));
            view.put("lastSuccessAt", instant(rs.getTimestamp("last_success_at")));
            view.put("nextRunAt", instant(rs.getTimestamp("next_run_at")));
            view.put("lastStatus", rs.getString("last_status"));
            view.put("lastErrorCode", rs.getString("bridge_error_code") != null
                    ? rs.getString("bridge_error_code") : rs.getString("last_error_code"));
            view.put("lastError", SyncErrorMessage.friendly(rs.getString("bridge_error_message")));
            view.put("pending", rs.getObject("pending_job_id") != null);
            Object jobId = rs.getObject("pending_job_id");
            view.put("pendingJobId", jobId == null ? null : rs.getLong("pending_job_id"));
            view.put("pendingKind", rs.getString("pending_kind"));
            view.put("pendingFromDate", rs.getObject("pending_from_date") == null
                    ? null : rs.getDate("pending_from_date").toLocalDate());
            view.put("pendingToDate", rs.getObject("pending_to_date") == null
                    ? null : rs.getDate("pending_to_date").toLocalDate());
            view.put("initialSalesDone", rs.getBoolean("initial_sales_done"));
            view.put("lastFullSnapshotAt", instant(rs.getTimestamp("last_full_snapshot_at")));
            view.put("lastCompletedAt", instant(rs.getTimestamp("last_completed_at")));
            return view;
        }, vendorId, outletId, ADAPTER);
        if (!rows.isEmpty()) {
            Map<String, Object> view = rows.getFirst();
            Object sourceId = view.get("sourceId");
            if (sourceId instanceof Number id) {
                view.put("sync", readiness.shopfrontSyncStatus(id.longValue()));
            }
            if (Boolean.TRUE.equals(view.get("pending"))) {
                attachSyncProgress(view);
            }
            return view;
        }
        Map<String, Object> empty = new LinkedHashMap<>();
        empty.put("connected", false);
        empty.put("exists", false);
        return empty;
    }

    /**
     * Progress is supplementary: a slow or restarted crawler must never make
     * the connection page itself unavailable. The frontend keeps its generic
     * running notice when this lookup has no usable result.
     */
    private void attachSyncProgress(Map<String, Object> view) {
        Object rawJobId = view.get("pendingJobId");
        Object rawStoreKey = view.get("crawlerStoreKey");
        if (!(rawJobId instanceof Number jobId) || !(rawStoreKey instanceof String storeKey)
                || storeKey.isBlank()) return;
        try {
            JsonNode root = crawler.syncStatus(storeKey);
            JsonNode jobs = root == null ? null : root.get("data");
            if (jobs == null || !jobs.isArray()) return;
            for (JsonNode job : jobs) {
                if (!job.path("id").canConvertToLong() || job.path("id").asLong() != jobId.longValue()) continue;
                Map<String, Object> progress = ShopfrontAiSyncProgress.fromJob(job);
                if (progress != null) view.put("progress", progress);
                return;
            }
        } catch (RuntimeException ignored) {
            // Connection state is still valid even when live progress is not.
        }
    }

    /**
     * Saves the SCA account only in the crawler's encrypted web-session store,
     * then probes read access. The POS never receives or persists the password.
     */
    public Map<String, Object> saveAndConnect(long vendorId, long outletId, long userId,
                                              String username, String password, String shopfrontVendor) {
        String user = username == null ? "" : username.trim();
        String pass = password == null ? "" : password;
        if (user.isBlank() || pass.isBlank()) {
            throw new BusinessException(40000, "Enter the Shopfront username and password.");
        }
        if (user.length() > 200 || pass.length() > 1024) {
            throw new BusinessException(40000, "The Shopfront username or password is too long.");
        }
        String vendor = normalizeShopfrontVendor(shopfrontVendor);
        SourceBinding binding = ensureSource(vendorId, outletId, userId);
        if (binding.pending()) {
            throw new BusinessException(40900, "A Shopfront sync is running. Wait for it to finish before changing sign-in details.");
        }
        String zone = timezones.zoneForVendor(vendorId).getId();
        JsonNode probe;
        try {
            crawler.ensureAiStore(binding.crawlerStoreKey(), zone, vendor);
            crawler.saveWebSession(binding.crawlerStoreKey(), user, pass);
            probe = crawler.probeWebSession(binding.crawlerStoreKey());
        } catch (ShopfrontCrawlerException error) {
            markFailed(binding.sourceId(), error.status() == 401 || error.status() == 403
                    ? "AUTH_FAILED" : "CONNECTION_FAILED", error.getMessage());
            throw new BusinessException(error.unauthorized() ? 40100 : 50200,
                    error.unauthorized()
                            ? "Shopfront did not accept these sign-in details. Check the account and try again."
                            : error.getMessage());
        } catch (RuntimeException error) {
            markFailed(binding.sourceId(), "CONNECTION_FAILED",
                    HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE);
            throw new BusinessException(50200, HttpShopfrontCrawlerGateway.SERVICE_UPDATING_MESSAGE);
        }
        requireSingleOutlet(binding.sourceId(), probe);
        Instant now = Instant.now();
        jdbc.update("UPDATE shopfront_ai_connection SET shopfront_vendor = ?, updated_at = ? WHERE source_id = ?",
                vendor, Timestamp.from(now), binding.sourceId());
        markConnected(binding.sourceId());
        return view(vendorId, outletId);
    }

    public Map<String, Object> testConnection(long vendorId, long outletId) {
        requireAiOnly(vendorId, outletId);
        SourceBinding binding = existing(vendorId, outletId);
        if (binding == null) throw new BusinessException(40400, "Connect Shopfront first.");
        JsonNode probe;
        try {
            probe = crawler.probeWebSession(binding.crawlerStoreKey());
        } catch (ShopfrontCrawlerException error) {
            markFailed(binding.sourceId(), error.unauthorized() ? "AUTH_FAILED" : "CONNECTION_FAILED",
                    error.getMessage());
            throw new BusinessException(error.unauthorized() ? 40100 : 50200, error.getMessage());
        }
        requireSingleOutlet(binding.sourceId(), probe);
        markConnected(binding.sourceId());
        return view(vendorId, outletId);
    }

    /**
     * One crawler store is bound to one POS outlet. A Shopfront sign-in that
     * exposes several outlets would otherwise mix their sales and stock into a
     * single AI store, so reject it before marking the connection active.
     */
    private void requireSingleOutlet(long sourceId, JsonNode probe) {
        int outlets = probe == null ? -1 : probe.path("outlet_count").asInt(-1);
        if (outlets == 1) return;
        String message = outlets > 1
                ? "This Shopfront sign-in has " + outlets + " outlets. Connect one outlet per Orithos store."
                : "Shopfront did not report an outlet for this sign-in. Check the account and try again.";
        markFailed(sourceId, "MULTI_OUTLET_UNSUPPORTED", message);
        throw new BusinessException(40900, message);
    }

    public Map<String, Object> syncNow(long vendorId, long outletId) {
        requireAiOnly(vendorId, outletId);
        SourceBinding binding = existing(vendorId, outletId);
        if (binding == null) throw new BusinessException(40400, "Connect Shopfront first.");
        if (binding.pending()) throw new BusinessException(40900, "A Shopfront sync is already running.");
        Integer active = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_source
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                   AND status = 'ACTIVE' AND test_passed_at IS NOT NULL
                """, Integer.class, binding.sourceId(), vendorId, outletId);
        if (active == null || active == 0) {
            throw new BusinessException(40900, "Test the Shopfront connection successfully before syncing.");
        }
        Instant now = Instant.now();
        jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                Timestamp.from(now), Timestamp.from(now), binding.sourceId());
        return view(vendorId, outletId);
    }

    SourceBinding ensureSource(long vendorId, long outletId, long userId) {
        requireAiOnly(vendorId, outletId);
        SourceBinding existing = existing(vendorId, outletId);
        if (existing != null) return existing;
        String key = "ai-" + vendorId + "-" + outletId;
        if (key.length() > 64) throw new BusinessException(40000, "The outlet identifier is too long for Shopfront.");
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);
        Long sourceId = jdbc.queryForObject("""
                INSERT INTO connector_source (vendor_id, outlet_id, name, adapter_key, adapter_version,
                    strategy, base_url, datasets, interval_minutes, timezone, status, created_by,
                    created_at, updated_at)
                VALUES (?, ?, 'Shopfront SCA', ?, 1, 'web-session', 'https://sca.onshopfront.com.au',
                    '["products","inventory","sales"]'::jsonb, 60, ?, 'DRAFT', ?, ?, ?)
                RETURNING id
                """, Long.class, vendorId, outletId, ADAPTER, timezones.zoneForVendor(vendorId).getId(),
                userId, ts, ts);
        jdbc.update("""
                INSERT INTO shopfront_ai_connection (source_id, vendor_id, outlet_id, crawler_store_key,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sourceId, vendorId, outletId, key, ts, ts);
        return new SourceBinding(sourceId, key, false);
    }

    private void requireAiOnly(long vendorId, long outletId) {
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        if (!"AI_ONLY".equals(mode)) {
            throw new BusinessException(40900,
                    "The Shopfront AI connection is only available while this outlet is AI-only.");
        }
    }

    SourceBinding existing(long vendorId, long outletId) {
        List<SourceBinding> rows = jdbc.query("""
                SELECT c.source_id, c.crawler_store_key, c.pending_job_id
                  FROM shopfront_ai_connection c
                  JOIN connector_source s ON s.id = c.source_id
                 WHERE c.vendor_id = ? AND c.outlet_id = ? AND s.adapter_key = ?
                """, (rs, rowNum) -> new SourceBinding(rs.getLong("source_id"),
                        rs.getString("crawler_store_key"), rs.getObject("pending_job_id") != null),
                vendorId, outletId, ADAPTER);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static String normalizeShopfrontVendor(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase();
        if (value.startsWith("https://")) value = value.substring("https://".length());
        value = value.replaceFirst("/+$", "");
        if (value.endsWith(".onshopfront.com.au")) value = value.substring(0, value.length() - ".onshopfront.com.au".length());
        else if (value.endsWith(".onshopfront.com")) value = value.substring(0, value.length() - ".onshopfront.com".length());
        if (!value.matches("[a-z0-9][a-z0-9-]{0,62}")) {
            throw new BusinessException(40000, "Enter the Shopfront store subdomain, for example sca.");
        }
        return value;
    }

    private void markConnected(long sourceId) {
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);
        jdbc.update("""
                UPDATE connector_source
                   SET status = 'ACTIVE', test_passed_at = ?, last_test_status = 'PASSED',
                       last_error_code = NULL, next_run_at = ?, updated_at = ?
                 WHERE id = ?
                """, ts, ts, ts, sourceId);
        jdbc.update("""
                UPDATE shopfront_ai_connection
                   SET last_error_code = NULL, last_error_message = NULL, updated_at = ?
                 WHERE source_id = ?
                """, ts, sourceId);
    }

    private void markFailed(long sourceId, String code, String message) {
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);
        String safe = message == null ? "Shopfront connection failed." : message;
        safe = SyncErrorMessage.friendly(safe);
        if (safe.length() > 500) safe = safe.substring(0, 500);
        jdbc.update("""
                UPDATE connector_source
                   SET status = 'PAUSED', test_passed_at = NULL, last_test_status = 'FAILED',
                       last_error_code = ?, next_run_at = NULL, updated_at = ?
                 WHERE id = ?
                """, code, ts, sourceId);
        jdbc.update("""
                UPDATE shopfront_ai_connection
                   SET last_error_code = ?, last_error_message = ?, updated_at = ?
                 WHERE source_id = ?
                """, code, safe, ts, sourceId);
    }

    record SourceBinding(long sourceId, String crawlerStoreKey, boolean pending) {}

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
