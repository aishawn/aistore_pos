package com.orithos.modules.integration.connector;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import io.swagger.v3.oas.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Control plane for username/password data sources. Configuration, encrypted
 * credentials, schedules and run leases live here; scraping itself runs in the
 * separate connector-runner process. Records are only written to connector_*
 * staging tables and never directly into the retail ledger.
 */
@Service
public class ConnectorService {
    /** Adapter key for the Shopfront crawler's per-tenant AI-only bridge. */
    public static final String SHOPFRONT_AI_ADAPTER = "shopfront-sca";

    private static final Logger log = LoggerFactory.getLogger(ConnectorService.class);

    public record SourceRequest(
            @Schema(description = "Connector source display name.")
            String name,
            @Schema(description = "Adapter implementation key.", example = "shopfront")
            String adapterKey,
            @Schema(description = "Sync strategy key.", example = "incremental")
            String strategy,
            @Schema(description = "Source base URL.", example = "https://example.com")
            String baseUrl,
            @Schema(description = "Adapter configuration map.")
            Map<String, Object> config,
            @Schema(description = "Datasets this source should sync.")
            List<String> datasets,
            @Schema(description = "Sync interval in minutes.", example = "60")
            Integer intervalMinutes,
            @Schema(description = "IANA timezone used for sync schedules.", example = "Australia/Melbourne")
            String timezone,
            @Schema(description = "Credential map for the source.")
            Map<String, Object> credential,
            @Schema(description = "Import policy options.")
            Map<String, Object> importPolicy) {}

    public record RecordsRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Dataset name.")
            String dataset,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Records in the dataset.")
            List<Map<String, Object>> records) {}

    public record FinishRequest(
            @Schema(description = "Run finish status.", example = "COMPLETED")
            String status,
            @Schema(description = "Error code when the run failed.")
            String errorCode,
            @Schema(description = "Error message when the run failed.")
            String errorMessage,
            @Schema(description = "Whether the run can be retried.", example = "false")
            Boolean retryable,
            @Schema(description = "Summary counts for the run.")
            Map<String, Object> summary) {}

    private static final int LEASE_SECONDS = 180;
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_BATCH_RECORDS = 500;
    private static final int MAX_CONFIG_BYTES = 65536;
    private static final Pattern SECRET_KEY = Pattern.compile("(?i).*(password|passwd|secret|token|cookie).*");
    private static final Set<String> RUN_FINISH_STATUSES =
            Set.of("SUCCEEDED", "PARTIAL", "FAILED", "ACTION_REQUIRED");
    private static final Set<String> ACTION_CODES = Set.of(
            "AUTH_FAILED", "ACTION_REQUIRED", "SELECTOR_CHANGED", "INVALID_CONFIG",
            "INVALID_RECORD", "CREDENTIAL_MISSING");
    private static final Set<String> STAGED_DATASETS = Set.of("products", "inventory", "sales");
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String SOURCE_SELECT = """
            SELECT s.id, s.vendor_id, s.outlet_id, s.name, s.adapter_key, s.adapter_version, s.strategy,
                   s.base_url, s.config::text AS config_json, s.datasets::text AS datasets_json,
                   s.import_policy::text AS import_policy_json,
                   s.interval_minutes, s.timezone, s.status, s.test_passed_at, s.last_test_status,
                   s.next_run_at, s.last_success_at, s.last_status, s.last_error_code, s.created_by,
                   s.created_at, s.updated_at,
                   EXISTS (SELECT 1 FROM connector_credential c WHERE c.source_id = s.id) AS credential_configured
            FROM connector_source s
            """;

    private static final String RUN_SELECT = """
            SELECT r.id, r.source_id, r.vendor_id, r.outlet_id, r.run_trigger AS trigger, r.status, r.attempt,
                   r.available_at, r.started_at, r.finished_at, r.lease_expires_at,
                   r.callback_token_hash, r.error_code, r.error_message, r.summary::text AS summary_json,
                   r.created_at, r.updated_at
            FROM connector_run r
            """;

    private static final String IMPORT_SELECT = """
            SELECT id, source_id, vendor_id, outlet_id, dataset, source_run_id, status,
                   matched, applied, unmatched, skipped, error_code, error_message, created_by,
                   created_at, finished_at
            FROM connector_import_run
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ConnectorAdapterCatalog catalog;
    private final ConnectorSecretCipher cipher;
    private final PlatformTransactionManager transactionManager;

    public ConnectorService(JdbcTemplate jdbc, ObjectMapper objectMapper,
                            ConnectorAdapterCatalog catalog, ConnectorSecretCipher cipher,
                            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.catalog = catalog;
        this.cipher = cipher;
        this.transactionManager = transactionManager;
    }

    // ---------------------------------------------------------------- sources

    public List<Map<String, Object>> listSources(long vendorId, Long outletId) {
        Object[] args = outletId != null ? new Object[]{vendorId, outletId} : new Object[]{vendorId};
        List<SourceRow> rows = jdbc.query(SOURCE_SELECT + " WHERE s.vendor_id = ?"
                        + (outletId != null ? " AND s.outlet_id = ?" : "") + " ORDER BY s.id DESC",
                (rs, rowNum) -> mapSource(rs), args);
        List<Map<String, Object>> views = new ArrayList<>();
        for (SourceRow row : rows) views.add(sourceView(row));
        return views;
    }

    public Map<String, Object> getSource(long id, long vendorId, Long outletId) {
        return sourceView(requireSource(id, vendorId, outletId));
    }

    @Transactional
    public Map<String, Object> createSource(SourceRequest request, long vendorId, Long outletId, Long userId) {
        if (outletId == null) {
            throw new BusinessException(40000, "An outlet is required to add a data source.");
        }
        requireOutlet(outletId, vendorId);
        if (request == null) throw new BusinessException(40000, "Source details are required.");
        JsonNode adapter = adapterOrThrow(request.adapterKey());
        String adapterKey = request.adapterKey().trim();
        int adapterVersion = adapter.path("version").asInt(1);
        String name = cleanName(request.name());
        String strategy = requireStrategy(adapter, request.strategy());
        List<String> datasets = requireDatasets(adapter, request.datasets());
        String baseUrl = validateBaseUrl(request.baseUrl());
        int interval = validateInterval(request.intervalMinutes());
        String timezone = validateTimezone(request.timezone());
        String configJson = validateConfig(adapter, strategy, datasets, request.config());
        String importPolicyJson = validateImportPolicy(request.importPolicy(), datasets);
        String credentialJson = validateCredential(adapter, request.credential(), true);
        if (!cipher.configured()) {
            throw new BusinessException(50300,
                    "Credential encryption is not configured (CONNECTOR_SECRET_KEY or an existing webhook/TOKEN_ENCRYPTION_KEY/SHOPFRONT_INTEGRATION_TOKEN).");
        }
        Instant now = Instant.now();
        Long id = jdbc.queryForObject("""
                INSERT INTO connector_source (vendor_id, outlet_id, name, adapter_key, adapter_version, strategy,
                    base_url, config, datasets, import_policy, interval_minutes, timezone, status, created_by,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, 'DRAFT', ?, ?, ?)
                RETURNING id
                """, Long.class, vendorId, outletId, name, adapterKey, adapterVersion, strategy, baseUrl,
                configJson, datasetsJson(datasets), importPolicyJson, interval, timezone, userId,
                ts(now), ts(now));
        writeCredential(id, credentialJson, userId, now);
        return getSource(id, vendorId, outletId);
    }

    @Transactional
    public Map<String, Object> updateSource(long id, SourceRequest request, long vendorId,
                                            Long outletId, Long userId) {
        if (request == null) throw new BusinessException(40000, "Source details are required.");
        SourceRow existing = requireSource(id, vendorId, outletId);
        JsonNode adapter = adapterOrThrow(request.adapterKey() != null ? request.adapterKey() : existing.adapterKey);
        String adapterKey = request.adapterKey() != null ? request.adapterKey().trim() : existing.adapterKey;
        int adapterVersion = adapter.path("version").asInt(existing.adapterVersion);
        String name = cleanName(request.name() != null ? request.name() : existing.name);
        String strategy = requireStrategy(adapter, request.strategy() != null ? request.strategy() : existing.strategy);
        List<String> datasets = requireDatasets(adapter,
                request.datasets() != null ? request.datasets() : parseStringList(existing.datasetsJson));
        String baseUrl = validateBaseUrl(request.baseUrl() != null ? request.baseUrl() : existing.baseUrl);
        int interval = request.intervalMinutes() != null
                ? validateInterval(request.intervalMinutes()) : existing.intervalMinutes;
        String timezone = request.timezone() != null
                ? validateTimezone(request.timezone()) : existing.timezone;
        Map<String, Object> configMap = request.config() != null
                ? request.config() : parseMap(existing.configJson);
        String configJson = validateConfig(adapter, strategy, datasets, configMap);
        Map<String, Object> importPolicyMap = request.importPolicy() != null
                ? request.importPolicy() : parseMap(existing.importPolicyJson);
        String importPolicyJson = validateImportPolicy(importPolicyMap, datasets);
        String credentialJson = validateCredential(adapter, request.credential(), false);
        if (!existing.adapterKey.equals(adapterKey) && credentialJson == null) {
            throw new BusinessException(40000, "Re-enter the username and password when changing adapters.");
        }
        boolean connectionChanged = !existing.adapterKey.equals(adapterKey)
                || existing.adapterVersion != adapterVersion
                || !existing.strategy.equals(strategy)
                || !existing.baseUrl.equals(baseUrl)
                || !jsonEquals(existing.configJson, configJson)
                || credentialJson != null;
        Instant now = Instant.now();
        String sql = """
                UPDATE connector_source
                   SET name = ?, adapter_key = ?, adapter_version = ?, strategy = ?, base_url = ?,
                       config = ?::jsonb, datasets = ?::jsonb, import_policy = ?::jsonb,
                       interval_minutes = ?, timezone = ?,
                       updated_at = ?
                """ + (connectionChanged
                ? ", status = 'DRAFT', test_passed_at = NULL, last_test_status = NULL, next_run_at = NULL " : " ")
                + " WHERE id = ? AND vendor_id = ?";
        jdbc.update(sql, name, adapterKey, adapterVersion, strategy, baseUrl, configJson,
                datasetsJson(datasets), importPolicyJson, interval, timezone, ts(now), id, vendorId);
        if (credentialJson != null) {
            writeCredential(id, credentialJson, userId, now);
        }
        if (connectionChanged) {
            jdbc.update("""
                    UPDATE connector_run SET status = 'CANCELLED', finished_at = ?, updated_at = ?
                     WHERE source_id = ? AND status = 'QUEUED'
                    """, ts(now), ts(now), id);
        }
        return getSource(id, vendorId, outletId);
    }

    @Transactional
    public void deleteSource(long id, long vendorId, Long outletId) {
        requireSource(id, vendorId, outletId);
        jdbc.update("DELETE FROM connector_source WHERE id = ? AND vendor_id = ?", id, vendorId);
    }

    @Transactional
    public Map<String, Object> pauseSource(long id, long vendorId, Long outletId) {
        requireSource(id, vendorId, outletId);
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE connector_source SET status = 'PAUSED', next_run_at = NULL, updated_at = ?
                 WHERE id = ? AND vendor_id = ?
                """, ts(now), id, vendorId);
        jdbc.update("""
                UPDATE connector_run SET status = 'CANCELLED', finished_at = ?, updated_at = ?
                 WHERE source_id = ? AND status = 'QUEUED'
                """, ts(now), ts(now), id);
        return getSource(id, vendorId, outletId);
    }

    @Transactional
    public Map<String, Object> enableSource(long id, long vendorId, Long outletId) {
        SourceRow source = requireSource(id, vendorId, outletId);
        if (!source.credentialConfigured) {
            throw new BusinessException(40900, "Add credentials before enabling this source.");
        }
        if (!"ACTIVE".equals(source.status)) {
            if (source.testPassedAt == null) {
                throw new BusinessException(40900,
                        "Test the connection successfully before enabling this source.");
            }
            Instant now = Instant.now();
            jdbc.update("""
                    UPDATE connector_source SET status = 'ACTIVE', next_run_at = ?, updated_at = ?
                     WHERE id = ? AND vendor_id = ?
                    """, ts(now), ts(now), id, vendorId);
        }
        return getSource(id, vendorId, outletId);
    }

    @Transactional
    public Map<String, Object> queueRun(long sourceId, String requestedTrigger,
                                        long vendorId, Long outletId) {
        String trigger = requestedTrigger == null ? "" : requestedTrigger.trim().toUpperCase(Locale.ROOT);
        if (!"TEST".equals(trigger) && !"MANUAL".equals(trigger)) {
            throw new BusinessException(40000, "Unsupported run trigger.");
        }
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        if (!source.credentialConfigured) {
            throw new BusinessException(40900, "Add credentials before running a sync.");
        }
        if ("MANUAL".equals(trigger)) {
            if (!"ACTIVE".equals(source.status)) {
                throw new BusinessException(40900, "Enable the source before syncing.");
            }
            if (source.testPassedAt == null) {
                throw new BusinessException(40900, "Test the connection successfully before syncing.");
            }
        }
        Integer active = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_run
                 WHERE source_id = ? AND status IN ('QUEUED', 'RUNNING')
                """, Integer.class, source.id);
        if (active != null && active > 0) {
            throw new BusinessException(40900, "A sync is already queued or running for this source.");
        }
        Instant now = Instant.now();
        Long runId = jdbc.queryForObject("""
                INSERT INTO connector_run (source_id, vendor_id, outlet_id, run_trigger, status, attempt,
                    available_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'QUEUED', 0, ?, ?, ?)
                RETURNING id
                """, Long.class, source.id, source.vendorId, source.outletId, trigger,
                ts(now), ts(now), ts(now));
        return runView(loadRunForVendor(runId, source.vendorId));
    }

    public List<Map<String, Object>> listRuns(long sourceId, long vendorId, Long outletId, int requestedLimit) {
        requireSource(sourceId, vendorId, outletId);
        int limit = Math.max(1, Math.min(requestedLimit <= 0 ? 20 : requestedLimit, 50));
        List<RunRow> rows = jdbc.query(RUN_SELECT
                        + " WHERE r.source_id = ? AND r.vendor_id = ? ORDER BY r.id DESC LIMIT ?",
                (rs, rowNum) -> mapRun(rs), sourceId, vendorId, limit);
        List<Map<String, Object>> views = new ArrayList<>();
        for (RunRow row : rows) views.add(runView(row));
        return views;
    }

    public Map<String, Object> getRun(long runId, long vendorId, Long outletId) {
        List<RunRow> rows = jdbc.query(RUN_SELECT + " JOIN connector_source s ON s.id = r.source_id"
                        + " WHERE r.id = ? AND r.vendor_id = ?"
                        + (outletId != null ? " AND s.outlet_id = ?" : ""),
                (rs, rowNum) -> mapRun(rs),
                outletId != null ? new Object[]{runId, vendorId, outletId} : new Object[]{runId, vendorId});
        if (rows.isEmpty()) throw new BusinessException(40400, "Sync run not found.");
        return runView(rows.getFirst());
    }

    // ------------------------------------------------------- mapping / import

    public Map<String, Object> listStagedProducts(long sourceId, long vendorId, Long outletId,
                                                  String query, Boolean mapped,
                                                  int requestedLimit, int requestedOffset) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        int limit = Math.max(1, Math.min(requestedLimit <= 0 ? 50 : requestedLimit, 200));
        int offset = Math.max(requestedOffset, 0);
        String q = query == null ? "" : query.trim();
        List<Object> args = new ArrayList<>();
        args.add(source.outletId);
        args.add(source.id);
        StringBuilder where = new StringBuilder(" WHERE p.source_id = ?");
        if (mapped != null) {
            where.append(mapped ? " AND l.product_id IS NOT NULL" : " AND l.product_id IS NULL");
        }
        if (!q.isEmpty()) {
            String like = "%" + q + "%";
            where.append(" AND (COALESCE(p.name, '') ILIKE ? OR COALESCE(p.sku, '') ILIKE ?"
                    + " OR COALESCE(p.barcode, '') ILIKE ? OR p.external_id ILIKE ?)");
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        String from = """
                 FROM connector_product p
                 LEFT JOIN connector_product_link l
                   ON l.source_id = p.source_id AND l.external_product_id = p.external_id
                 LEFT JOIN product np
                   ON np.id = l.product_id AND np.outlet_id = ? AND np.deleted_at IS NULL
                """;
        Integer total = jdbc.queryForObject("SELECT COUNT(*) " + from + where, Integer.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(limit);
        pageArgs.add(offset);
        List<Map<String, Object>> items = jdbc.query(
                "SELECT p.external_id, p.sku, p.barcode, p.name, p.category, p.brand, p.price, p.cost,"
                        + " p.tax_rate, p.currency, p.fetched_at, l.product_id AS linked_product_id,"
                        + " l.confirmed_at AS linked_confirmed_at, l.confirmed_by AS linked_confirmed_by,"
                        + " np.name AS linked_product_name " + from + where
                        + " ORDER BY p.name NULLS LAST, p.external_id LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("externalId", rs.getString("external_id"));
                    item.put("sku", rs.getString("sku"));
                    item.put("barcode", rs.getString("barcode"));
                    item.put("name", rs.getString("name"));
                    item.put("category", rs.getString("category"));
                    item.put("brand", rs.getString("brand"));
                    item.put("price", rs.getBigDecimal("price"));
                    item.put("cost", rs.getBigDecimal("cost"));
                    item.put("taxRate", rs.getBigDecimal("tax_rate"));
                    item.put("currency", rs.getString("currency"));
                    item.put("fetchedAt", instant(rs, "fetched_at"));
                    long linkedProductId = rs.getLong("linked_product_id");
                    boolean linked = !rs.wasNull();
                    if (linked) {
                        Map<String, Object> mapping = new LinkedHashMap<>();
                        mapping.put("productId", linkedProductId);
                        mapping.put("productName", rs.getString("linked_product_name"));
                        mapping.put("confirmedAt", instant(rs, "linked_confirmed_at"));
                        mapping.put("confirmedBy", nullableLong(rs, "linked_confirmed_by"));
                        item.put("mapping", mapping);
                    } else {
                        item.put("mapping", null);
                    }
                    item.put("suggestions", List.of());
                    return item;
                },
                pageArgs.toArray());
        for (Map<String, Object> item : items) {
            if (item.get("mapping") == null) {
                item.put("suggestions", productSuggestions(source.outletId,
                        (String) item.get("barcode"), (String) item.get("name")));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", total == null ? 0 : total);
        result.put("limit", limit);
        result.put("offset", offset);
        return result;
    }

    private List<Map<String, Object>> productSuggestions(long outletId, String barcode, String name) {
        List<Map<String, Object>> suggestions = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (barcode != null && !barcode.isBlank()) {
            List<Map<String, Object>> rows = jdbc.query("""
                    SELECT p.id, p.name FROM product_barcode b
                     JOIN product p ON p.id = b.product_id AND p.outlet_id = b.outlet_id
                     WHERE b.outlet_id = ? AND b.code = ? AND p.deleted_at IS NULL
                       AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                           SELECT 1 FROM product sc WHERE sc.outlet_id = p.outlet_id
                             AND sc.deleted_at IS NULL AND sc.shopfront_catalog_confirmed IS TRUE))
                     ORDER BY p.id
                    """, (rs, rowNum) -> suggestion(rs.getLong("id"), rs.getString("name")),
                    outletId, barcode);
            for (Map<String, Object> row : rows) {
                Long productId = (Long) row.get("productId");
                if (seen.add(productId)) suggestions.add(row);
            }
        }
        if (name != null && !name.isBlank()) {
            List<Map<String, Object>> rows = jdbc.query("""
                    SELECT id, name FROM product
                     WHERE outlet_id = ? AND deleted_at IS NULL
                       AND lower(trim(name)) = lower(trim(?))
                       AND (shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                           SELECT 1 FROM product sc WHERE sc.outlet_id = product.outlet_id
                             AND sc.deleted_at IS NULL AND sc.shopfront_catalog_confirmed IS TRUE))
                     ORDER BY id LIMIT 5
                    """, (rs, rowNum) -> suggestion(rs.getLong("id"), rs.getString("name")),
                    outletId, name);
            for (Map<String, Object> row : rows) {
                Long productId = (Long) row.get("productId");
                if (seen.add(productId)) suggestions.add(row);
            }
        }
        return suggestions;
    }

    private static Map<String, Object> suggestion(long productId, String productName) {
        Map<String, Object> suggestion = new LinkedHashMap<>();
        suggestion.put("productId", productId);
        suggestion.put("productName", productName);
        return suggestion;
    }

    @Transactional
    public Map<String, Object> mapProduct(long sourceId, String externalProductId, long productId,
                                          long vendorId, Long outletId, Long userId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        String externalId = requireExternalId(externalProductId);
        requireStagedProduct(source.id, externalId);
        List<Map<String, Object>> targets = jdbc.query("""
                SELECT p.id, p.name FROM product p
                  JOIN outlet o ON o.id = p.outlet_id AND o.vendor_id = ?
                 WHERE p.id = ? AND p.outlet_id = ? AND p.deleted_at IS NULL
                   AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                       SELECT 1 FROM product sc WHERE sc.outlet_id = p.outlet_id
                         AND sc.deleted_at IS NULL AND sc.shopfront_catalog_confirmed IS TRUE))
                """, (rs, rowNum) -> suggestion(rs.getLong("id"), rs.getString("name")),
                vendorId, productId, source.outletId);
        if (targets.isEmpty()) {
            throw new BusinessException(40000, "That product is not available in this outlet.");
        }
        Integer used = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_product_link
                 WHERE source_id = ? AND product_id = ? AND external_product_id <> ?
                """, Integer.class, source.id, productId, externalId);
        if (used != null && used > 0) {
            throw new BusinessException(40900,
                    "That product is already mapped to another source product in this source.");
        }
        writeLink(source.id, externalId, productId, userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("externalProductId", externalId);
        result.put("productId", productId);
        result.put("productName", targets.getFirst().get("productName"));
        return result;
    }

    @Transactional
    public void unmapProduct(long sourceId, String externalProductId, long vendorId, Long outletId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        jdbc.update("DELETE FROM connector_product_link WHERE source_id = ? AND external_product_id = ?",
                source.id, requireExternalId(externalProductId));
    }

    @Transactional
    public Map<String, Object> createProductFromStaged(long sourceId, String externalProductId,
                                                       long vendorId, Long outletId, Long userId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        return createProductFromStagedInternal(source, externalProductId, userId);
    }

    /**
     * Bootstrap native products for every currently unmapped staged item in
     * one transaction. The old per-item call opened a transaction, searched
     * the catalog and committed for each of thousands of products; that made
     * the owner's first report wait minutes for catalog creation.
     *
     * <p>Expected duplicate/unsafe rows throw {@link BusinessException}
     * before any SQL error, so they are skipped without poisoning the outer
     * transaction. Insert conflicts use ON CONFLICT DO NOTHING for the same
     * reason.</p>
     */
    @Transactional
    public Map<String, Object> bootstrapProductsFromStaged(long sourceId, long vendorId,
                                                           Long outletId, Long userId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        List<String> candidates = jdbc.queryForList("""
                SELECT p.external_id
                  FROM connector_product p
                  LEFT JOIN connector_product_link l
                    ON l.source_id = p.source_id AND l.external_product_id = p.external_id
                 WHERE p.source_id = ? AND l.product_id IS NULL
                   AND p.name IS NOT NULL AND btrim(p.name) <> ''
                 ORDER BY p.external_id
                """, String.class, source.id);
        long startedAt = System.nanoTime();
        int created = 0;
        int failed = 0;
        for (String externalId : candidates) {
            try {
                createProductFromStagedInternal(source, externalId, userId);
                created++;
            } catch (BusinessException error) {
                failed++;
                log.debug("Shopfront AI product bootstrap skipped sourceId={} externalId={} errorType={}",
                        source.id, externalId, error.getClass().getSimpleName());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidates", candidates.size());
        result.put("created", created);
        result.put("failed", failed);
        result.put("elapsedMs", Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
        log.info("Shopfront AI staged product bootstrap sourceId={} candidates={} created={} failed={} elapsedMs={}",
                source.id, candidates.size(), created, failed, result.get("elapsedMs"));
        return result;
    }

    private Map<String, Object> createProductFromStagedInternal(SourceRow source, String externalProductId,
                                                                Long userId) {
        String externalId = requireExternalId(externalProductId);
        requireStagedProduct(source.id, externalId);
        Integer linked = jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_product_link WHERE source_id = ? AND external_product_id = ?",
                Integer.class, source.id, externalId);
        if (linked != null && linked > 0) {
            throw new BusinessException(40900, "This source product is already mapped.");
        }
        Map<String, Object> staged = jdbc.queryForMap(
                "SELECT name, barcode FROM connector_product WHERE source_id = ? AND external_id = ?",
                source.id, externalId);
        String name = staged.get("name") == null ? null : String.valueOf(staged.get("name")).trim();
        if (name == null || name.isBlank()) {
            throw new BusinessException(40900,
                    "A staged product without a source name cannot be created; resolve the source name before retrying.");
        }
        if (name.length() > 255) name = name.substring(0, 255);
        Integer sameName = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product
                 WHERE outlet_id = ? AND deleted_at IS NULL AND shopfront_managed IS NOT TRUE
                   AND lower(trim(name)) = lower(trim(?))
                """, Integer.class, source.outletId, name);
        if (sameName != null && sameName > 0) {
            throw new BusinessException(40900,
                    "A product with this name already exists; map it instead of creating a duplicate.");
        }
        List<Long> inserted = jdbc.query("""
                INSERT INTO product (name, type, status, case_quantity, track_inventory, outlet_id)
                VALUES (?, 'NORMAL', 'NOT_ACTIVE', 1, 1, ?)
                ON CONFLICT DO NOTHING
                RETURNING id
                """, (rs, rowNum) -> rs.getLong(1), name, source.outletId);
        if (inserted.isEmpty()) {
            throw new BusinessException(40900,
                    "A product with this name already exists; map it instead of creating a duplicate.");
        }
        long productId = inserted.getFirst();
        boolean barcodeLinked = false;
        String barcode = staged.get("barcode") == null ? null : String.valueOf(staged.get("barcode")).trim();
        if (barcode != null && !barcode.isBlank() && barcode.length() <= 128) {
            Integer used = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM product_barcode WHERE outlet_id = ? AND code = ?",
                    Integer.class, source.outletId, barcode);
            if (used != null && used == 0) {
                barcodeLinked = jdbc.update("""
                        INSERT INTO product_barcode (product_id, code, outlet_id) VALUES (?, ?, ?)
                        ON CONFLICT (outlet_id, code) DO NOTHING
                        """, productId, barcode, source.outletId) > 0;
                // If the barcode was claimed concurrently, the product is
                // still created; an administrator can attach it later.
            }
        }
        writeLink(source.id, externalId, productId, userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("externalProductId", externalId);
        result.put("productId", productId);
        result.put("productName", name);
        result.put("barcodeLinked", barcodeLinked);
        return result;
    }

    @Transactional
    public Map<String, Object> matchProductsByBarcode(long sourceId, long vendorId,
                                                      Long outletId, Long userId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT p.external_id, p.barcode FROM connector_product p
                  LEFT JOIN connector_product_link l
                    ON l.source_id = p.source_id AND l.external_product_id = p.external_id
                 WHERE p.source_id = ? AND l.product_id IS NULL
                   AND p.barcode IS NOT NULL AND btrim(p.barcode) <> ''
                 ORDER BY p.external_id
                """, (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("externalId", rs.getString("external_id"));
                    row.put("barcode", rs.getString("barcode"));
                    return row;
                }, source.id);
        int linked = 0;
        int unmatched = 0;
        int skipped = 0;
        for (Map<String, Object> row : rows) {
            String externalId = (String) row.get("externalId");
            String barcode = (String) row.get("barcode");
            List<Map<String, Object>> matches = jdbc.query("""
                    SELECT p.id, p.name FROM product_barcode b
                      JOIN product p ON p.id = b.product_id AND p.outlet_id = b.outlet_id
                     WHERE b.outlet_id = ? AND b.code = ? AND p.deleted_at IS NULL
                     LIMIT 2
                    """, (rs, rowNum) -> suggestion(rs.getLong("id"), rs.getString("name")),
                    source.outletId, barcode);
            if (matches.size() != 1) {
                unmatched++;
                continue;
            }
            long productId = (Long) matches.getFirst().get("productId");
            Integer used = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM connector_product_link
                     WHERE source_id = ? AND product_id = ?
                    """, Integer.class, source.id, productId);
            if (used != null && used > 0) {
                skipped++;
                continue;
            }
            writeLink(source.id, externalId, productId, userId);
            linked++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("linked", linked);
        result.put("unmatched", unmatched);
        result.put("skipped", skipped);
        return result;
    }

    @Transactional
    public Map<String, Object> importInventory(long sourceId, long vendorId, Long outletId, Long userId) {
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        if (!parseStringList(source.datasetsJson).contains("inventory")) {
            throw new BusinessException(40900, "Inventory is not selected for this source.");
        }
        List<RunRow> runs = jdbc.query(RUN_SELECT + """
                 WHERE r.source_id = ? AND r.status IN ('SUCCEEDED', 'PARTIAL')
                   AND r.summary IS NOT NULL
                   AND r.summary -> 'inventory' ->> 'complete' = 'true'
                 ORDER BY r.id DESC LIMIT 1
                """, (rs, rowNum) -> mapRun(rs), source.id);
        if (runs.isEmpty()) {
            throw new BusinessException(40900,
                    "No complete inventory snapshot is available for this source.");
        }
        return importInventoryInternal(source, runs.getFirst().id, userId, Instant.now(), false);
    }

    public List<Map<String, Object>> listImports(long sourceId, long vendorId, Long outletId, int limit) {
        requireSource(sourceId, vendorId, outletId);
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 20 : limit, 50));
        return jdbc.query(IMPORT_SELECT + " WHERE source_id = ? ORDER BY id DESC LIMIT ?",
                (rs, rowNum) -> importView(rs), sourceId, safeLimit);
    }

    private Map<String, Object> importInventoryInternal(SourceRow source, long runId, Long userId,
                                                        Instant now, boolean skipDuplicate) {
        if (skipDuplicate) {
            List<Map<String, Object>> existing = jdbc.query(IMPORT_SELECT + """
                     WHERE source_id = ? AND source_run_id = ? AND dataset = 'inventory'
                       AND status = 'COMPLETED'
                     ORDER BY id DESC LIMIT 1
                    """, (rs, rowNum) -> importView(rs), source.id, runId);
            if (!existing.isEmpty()) return existing.getFirst();
        }
        List<InventoryRow> rows = jdbc.query("""
                SELECT o.external_product_id, o.outlet_external_id, o.quantity, l.product_id,
                       p.outlet_id AS product_outlet_id, p.deleted_at AS product_deleted_at
                  FROM connector_inventory_observation o
                  LEFT JOIN connector_product_link l
                    ON l.source_id = o.source_id AND l.external_product_id = o.external_product_id
                  LEFT JOIN product p ON p.id = l.product_id
                 WHERE o.source_id = ? AND o.run_id = ?
                 ORDER BY o.external_product_id, o.outlet_external_id
                """, (rs, rowNum) -> {
                    long linkedProduct = rs.getLong("product_id");
                    boolean hasLink = !rs.wasNull();
                    long productOutlet = rs.getLong("product_outlet_id");
                    boolean hasOutlet = !rs.wasNull();
                    return new InventoryRow(
                            rs.getString("external_product_id"),
                            rs.getString("outlet_external_id"),
                            rs.getBigDecimal("quantity"),
                            hasLink ? Long.valueOf(linkedProduct) : null,
                            hasOutlet ? Long.valueOf(productOutlet) : null,
                            rs.getTimestamp("product_deleted_at") != null);
                }, source.id, runId);
        int matched = 0;
        int applied = 0;
        int unmatched = 0;
        int skipped = 0;
        Map<Long, List<InventoryRow>> byProduct = new LinkedHashMap<>();
        Set<Long> appliedProductIds = new HashSet<>();
        List<Object[]> inventoryRows = new ArrayList<>();
        List<Object[]> normalizationRows = new ArrayList<>();
        for (InventoryRow row : rows) {
            if (row.productId() == null || row.productOutletId() == null
                    || row.productOutletId() != source.outletId || row.productDeleted()) {
                unmatched++;
                continue;
            }
            byProduct.computeIfAbsent(row.productId(), ignored -> new ArrayList<>()).add(row);
        }
        for (Map.Entry<Long, List<InventoryRow>> entry : byProduct.entrySet()) {
            Set<String> outlets = new HashSet<>();
            for (InventoryRow row : entry.getValue()) {
                outlets.add(row.outletExternalId() == null ? "" : row.outletExternalId());
            }
            if (outlets.size() > 1) {
                skipped += entry.getValue().size();
                continue;
            }
            for (InventoryRow row : entry.getValue()) {
                matched++;
                // Match the Shopfront SCA/SKR import contract: a negative source balance is a
                // data-entry error meaning zero. Keep the raw value for audit, and only ever
                // store a non-negative quantity that the storefront and AI can use.
                BigDecimal sourceQuantity = row.quantity() == null ? BigDecimal.ZERO : row.quantity();
                boolean negative = sourceQuantity.signum() < 0;
                inventoryRows.add(new Object[]{
                        entry.getKey(), source.outletId,
                        negative ? BigDecimal.ZERO : sourceQuantity,
                        negative ? sourceQuantity : null,
                        negative ? ts(now) : null});
                if (negative) {
                    normalizationRows.add(new Object[]{
                            source.vendorId, source.outletId, entry.getKey(), sourceQuantity});
                }
                applied++;
            }
            appliedProductIds.add(entry.getKey());
        }
        if (!inventoryRows.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO product_inventory
                        (product_id, outlet_id, quantity, source_quantity, normalized_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (product_id, outlet_id) DO UPDATE SET
                        quantity = EXCLUDED.quantity,
                        source_quantity = EXCLUDED.source_quantity,
                        normalized_at = EXCLUDED.normalized_at
                    """, inventoryRows);
        }
        if (!normalizationRows.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO inventory_normalization_audit
                        (vendor_id, outlet_id, product_id, source_quantity, normalized_quantity,
                         first_seen_at, last_seen_at)
                    VALUES (?, ?, ?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    ON CONFLICT (outlet_id, product_id) DO UPDATE SET
                        source_quantity = EXCLUDED.source_quantity,
                        last_seen_at = EXCLUDED.last_seen_at,
                        sync_count = inventory_normalization_audit.sync_count + 1
                    """, normalizationRows);
        }
        // A complete snapshot is the whole on-hand truth for this source.
        // Products that disappeared from the source manifest must not keep
        // their previous quantity forever. Only prune when this outlet has a
        // single connector source, so one source can never zero another's rows.
        Integer runComplete = jdbc.queryForObject("""
                SELECT CASE WHEN r.summary -> 'inventory' ->> 'complete' = 'true' THEN 1 ELSE 0 END
                  FROM connector_run r WHERE r.id = ?
                """, Integer.class, runId);
        Integer outletSources = jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_source WHERE outlet_id = ?", Integer.class, source.outletId);
        int pruned = 0;
        if (runComplete != null && runComplete == 1 && outletSources != null && outletSources == 1) {
            StringBuilder prune = new StringBuilder("""
                    UPDATE product_inventory pi
                       SET quantity = 0, source_quantity = NULL, normalized_at = NULL
                     WHERE pi.outlet_id = ?
                       AND EXISTS (
                           SELECT 1 FROM connector_product_link l
                            WHERE l.source_id = ? AND l.product_id = pi.product_id)
                       AND pi.quantity <> 0
                    """);
            List<Object> args = new ArrayList<>();
            args.add(source.outletId);
            args.add(source.id);
            if (!appliedProductIds.isEmpty()) {
                prune.append(" AND pi.product_id NOT IN (");
                for (int i = 0; i < appliedProductIds.size(); i++) {
                    if (i > 0) prune.append(", ");
                    prune.append("?");
                }
                prune.append(")");
                args.addAll(appliedProductIds);
            }
            pruned = jdbc.update(prune.toString(), args.toArray());
            if (pruned > 0) {
                log.info("Pruned {} stale connector inventory rows for sourceId={} runId={}",
                        pruned, source.id, runId);
            }
        }
        Long importId = jdbc.queryForObject("""
                INSERT INTO connector_import_run (source_id, vendor_id, outlet_id, dataset,
                    source_run_id, status, matched, applied, unmatched, skipped, created_by,
                    created_at, finished_at)
                VALUES (?, ?, ?, 'inventory', ?, 'COMPLETED', ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, source.id, source.vendorId, source.outletId, runId,
                matched, applied, unmatched, skipped, userId, ts(now), ts(now));
        List<Map<String, Object>> saved = jdbc.query(IMPORT_SELECT + " WHERE id = ?",
                (rs, rowNum) -> importView(rs), importId);
        return saved.isEmpty() ? Map.of() : saved.getFirst();
    }

    private void requireStagedProduct(long sourceId, String externalId) {
        Integer staged = jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_product WHERE source_id = ? AND external_id = ?",
                Integer.class, sourceId, externalId);
        if (staged == null || staged == 0) {
            throw new BusinessException(40400, "Staged product not found.");
        }
    }

    private static String requireExternalId(String externalProductId) {
        if (externalProductId == null || externalProductId.trim().isEmpty()) {
            throw new BusinessException(40000, "A staged product id is required.");
        }
        String text = externalProductId.trim();
        if (text.length() > 255) throw new BusinessException(40000, "The staged product id is too long.");
        return text;
    }

    private void writeLink(long sourceId, String externalId, long productId, Long userId) {
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO connector_product_link (source_id, external_product_id, product_id,
                    confirmed_by, confirmed_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (source_id, external_product_id) DO UPDATE SET
                    product_id = EXCLUDED.product_id, confirmed_by = EXCLUDED.confirmed_by,
                    confirmed_at = EXCLUDED.confirmed_at
                """, sourceId, externalId, productId, userId, ts(now));
    }

    private Map<String, Object> importView(ResultSet rs) throws SQLException {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", rs.getLong("id"));
        view.put("sourceId", rs.getLong("source_id"));
        view.put("vendorId", rs.getLong("vendor_id"));
        view.put("outletId", rs.getLong("outlet_id"));
        view.put("dataset", rs.getString("dataset"));
        view.put("sourceRunId", nullableLong(rs, "source_run_id"));
        view.put("status", rs.getString("status"));
        view.put("matched", rs.getInt("matched"));
        view.put("applied", rs.getInt("applied"));
        view.put("unmatched", rs.getInt("unmatched"));
        view.put("skipped", rs.getInt("skipped"));
        view.put("errorCode", rs.getString("error_code"));
        view.put("errorMessage", rs.getString("error_message"));
        view.put("createdBy", nullableLong(rs, "created_by"));
        view.put("createdAt", instant(rs, "created_at"));
        view.put("finishedAt", instant(rs, "finished_at"));
        return view;
    }

    // -------------------------------------------------------------- scheduler

    /**
     * Recovers expired leases and queues one SCHEDULED run for every due source
     * in the current vendor context (or in the single database when sharding is
     * disabled).
     */
    @Transactional
    public int enqueueScheduledForVendor(Long vendorId) {
        Instant now = Instant.now();
        Timestamp nowTs = ts(now);
        String vendorClause = vendorId != null ? " AND r.vendor_id = ?" : "";
        Object[] staleArgs = vendorId != null ? new Object[]{nowTs, vendorId} : new Object[]{nowTs};
        List<StaleLease> stale = jdbc.query("""
                SELECT r.id, r.source_id, r.vendor_id, r.attempt, r.run_trigger AS trigger,
                       s.status AS source_status
                  FROM connector_run r
                  JOIN connector_source s ON s.id = r.source_id
                 WHERE r.status = 'RUNNING' AND r.lease_expires_at IS NOT NULL AND r.lease_expires_at < ?
                """ + vendorClause, (rs, rowNum) -> new StaleLease(
                        rs.getLong("id"), rs.getLong("source_id"), rs.getLong("vendor_id"),
                        rs.getInt("attempt"), rs.getString("source_status"), rs.getString("trigger")),
                staleArgs);
        for (StaleLease lease : stale) {
            boolean sourceStillWanted = "TEST".equals(lease.trigger) || "ACTIVE".equals(lease.sourceStatus);
            if (lease.attempt >= MAX_ATTEMPTS || !sourceStillWanted) {
                jdbc.update("""
                        UPDATE connector_run
                           SET status = 'FAILED', error_code = 'LEASE_EXPIRED', error_message = ?,
                               finished_at = ?, lease_expires_at = NULL, callback_token_hash = NULL, updated_at = ?
                         WHERE id = ?
                        """, "The runner stopped before finishing this run.", ts(now), ts(now), lease.id);
                jdbc.update("""
                        UPDATE connector_source SET last_status = 'FAILED', last_error_code = 'LEASE_EXPIRED',
                               updated_at = ? WHERE id = ?
                        """, ts(now), lease.sourceId);
            } else {
                jdbc.update("""
                        UPDATE connector_run
                           SET status = 'QUEUED', available_at = ?, lease_expires_at = NULL,
                               callback_token_hash = NULL, updated_at = ?
                         WHERE id = ?
                        """, ts(now), ts(now), lease.id);
            }
        }
        Object[] dueArgs = vendorId != null ? new Object[]{nowTs, nowTs, vendorId} : new Object[]{nowTs, nowTs};
        List<SourceRow> due = jdbc.query(SOURCE_SELECT + """
                 WHERE s.status = 'ACTIVE' AND s.test_passed_at IS NOT NULL
                   AND s.adapter_key <> 'shopfront-sca'
                   AND s.next_run_at IS NOT NULL AND s.next_run_at <= ?
                   AND NOT EXISTS (
                       SELECT 1 FROM outlet o
                         LEFT JOIN outlet_ai_entitlement e
                           ON e.outlet_id = o.id AND e.vendor_id = o.vendor_id
                        WHERE o.id = s.outlet_id AND o.workspace_mode = 'AI_ONLY'
                          AND (e.status = 'EXPIRED'
                               OR (e.status = 'TRIAL' AND e.trial_ends_at IS NOT NULL
                                   AND e.trial_ends_at <= ?))
                   )
                """ + (vendorId != null ? " AND s.vendor_id = ?" : "")
                        + " ORDER BY s.id FOR UPDATE OF s SKIP LOCKED",
                (rs, rowNum) -> mapSource(rs), dueArgs);
        int queued = 0;
        for (SourceRow source : due) {
            Integer active = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM connector_run
                     WHERE source_id = ? AND status IN ('QUEUED', 'RUNNING')
                    """, Integer.class, source.id);
            if (active == null || active == 0) {
                jdbc.update("""
                        INSERT INTO connector_run (source_id, vendor_id, outlet_id, run_trigger, status, attempt,
                            available_at, created_at, updated_at)
                        VALUES (?, ?, ?, 'SCHEDULED', 'QUEUED', 0, ?, ?, ?)
                        """, source.id, source.vendorId, source.outletId, ts(now), ts(now), ts(now));
                queued++;
            }
            Instant next = now.plus(Duration.ofMinutes(source.intervalMinutes));
            jdbc.update("UPDATE connector_source SET next_run_at = ?, updated_at = ? WHERE id = ?",
                    ts(next), ts(now), source.id);
        }
        return queued;
    }

    // ----------------------------------------------------------------- runner

    /**
     * Claims one queued run for the runner. The decrypted credentials are only
     * returned in this response and are never stored in the run row.
     */
    @Transactional
    public Map<String, Object> claimForVendor(Long vendorId) {
        Instant now = Instant.now();
        Object[] args = vendorId != null
                ? new Object[]{ts(now), MAX_ATTEMPTS, ts(now), vendorId}
                : new Object[]{ts(now), MAX_ATTEMPTS, ts(now)};
        List<ClaimRow> claims = jdbc.query("""
                SELECT r.id, r.source_id, r.vendor_id, r.run_trigger AS trigger, r.attempt
                  FROM connector_run r
                 JOIN connector_credential c ON c.source_id = r.source_id
                 JOIN connector_source s ON s.id = r.source_id
                 WHERE r.status = 'QUEUED' AND r.available_at <= ? AND r.attempt < ?
                   AND s.adapter_key <> 'shopfront-sca'
                   AND NOT EXISTS (
                       SELECT 1 FROM outlet o
                         LEFT JOIN outlet_ai_entitlement e
                           ON e.outlet_id = o.id AND e.vendor_id = o.vendor_id
                        WHERE o.id = s.outlet_id AND o.workspace_mode = 'AI_ONLY'
                          AND (e.status = 'EXPIRED'
                               OR (e.status = 'TRIAL' AND e.trial_ends_at IS NOT NULL
                                   AND e.trial_ends_at <= ?))
                   )
                """ + (vendorId != null ? " AND r.vendor_id = ?" : "")
                        + " ORDER BY r.id LIMIT 1 FOR UPDATE OF r SKIP LOCKED",
                (rs, rowNum) -> new ClaimRow(rs.getLong("id"), rs.getLong("source_id"),
                        rs.getLong("vendor_id"), rs.getString("trigger"), rs.getInt("attempt")), args);
        if (claims.isEmpty()) return null;
        ClaimRow claim = claims.getFirst();
        SourceRow source = requireSourceById(claim.sourceId, claim.vendorId);
        String ciphertext = jdbc.queryForObject(
                "SELECT ciphertext FROM connector_credential WHERE source_id = ?", String.class, source.id);
        Map<String, Object> credentials = parseCredentials(cipher.decrypt(ciphertext));
        String callbackToken = randomToken();
        String tokenHash = sha256(callbackToken);
        int attempt = claim.attempt + 1;
        Instant lease = now.plusSeconds(LEASE_SECONDS);
        jdbc.update("""
                UPDATE connector_run
                   SET status = 'RUNNING', attempt = ?, started_at = ?, finished_at = NULL,
                       lease_expires_at = ?, callback_token_hash = ?, error_code = NULL,
                       error_message = NULL, summary = NULL, updated_at = ?
                 WHERE id = ?
                """, attempt, ts(now), ts(lease), tokenHash, ts(now), claim.id);

        Map<String, Object> run = new LinkedHashMap<>();
        run.put("id", claim.id);
        run.put("trigger", claim.trigger);
        run.put("attempt", attempt);
        Map<String, Object> sourceView = new LinkedHashMap<>();
        sourceView.put("id", source.id);
        sourceView.put("name", source.name);
        sourceView.put("adapterKey", source.adapterKey);
        sourceView.put("adapterVersion", source.adapterVersion);
        sourceView.put("strategy", source.strategy);
        sourceView.put("baseUrl", source.baseUrl);
        sourceView.put("config", parseJson(source.configJson));
        sourceView.put("datasets", parseJson(source.datasetsJson));
        sourceView.put("timezone", source.timezone);
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("run", run);
        job.put("vendorId", source.vendorId);
        job.put("source", sourceView);
        job.put("credentials", credentials);
        job.put("callbackToken", callbackToken);
        return job;
    }

    @Transactional
    public Map<String, Object> heartbeat(long runId, long vendorId, String callbackToken) {
        RunRow run = requireRunnable(runId, vendorId, callbackToken);
        Instant now = Instant.now();
        Instant lease = now.plusSeconds(LEASE_SECONDS);
        jdbc.update("UPDATE connector_run SET lease_expires_at = ?, updated_at = ? WHERE id = ?",
                ts(lease), ts(now), run.id);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("runId", run.id);
        view.put("leaseExpiresAt", lease);
        return view;
    }

    @Transactional
    public Map<String, Object> ingestRecords(long runId, long vendorId, String callbackToken,
                                             RecordsRequest request) {
        RunRow run = requireRunnable(runId, vendorId, callbackToken);
        return ingestRecordsForRun(run, request);
    }

    /**
     * Starts a service-owned run for the Shopfront AI bridge. There is no
     * callback token because the trusted POS scheduler drives this run; the
     * regular connector runner never claims this adapter.
     */
    @Transactional
    public Map<String, Object> beginManagedRun(long sourceId, long vendorId, Long outletId,
                                               String requestedTrigger) {
        String trigger = requestedTrigger == null ? "SCHEDULED" : requestedTrigger.trim().toUpperCase(Locale.ROOT);
        if (!"SCHEDULED".equals(trigger) && !"MANUAL".equals(trigger)) {
            throw new BusinessException(40000, "Unsupported run trigger.");
        }
        SourceRow source = requireSource(sourceId, vendorId, outletId);
        if (!SHOPFRONT_AI_ADAPTER.equals(source.adapterKey)) {
            throw new BusinessException(40900, "Only the Shopfront AI bridge may start a managed run.");
        }
        Integer active = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_run
                 WHERE source_id = ? AND status IN ('QUEUED', 'RUNNING')
                """, Integer.class, source.id);
        if (active != null && active > 0) {
            throw new BusinessException(40900, "A sync is already queued or running for this source.");
        }
        Instant now = Instant.now();
        Long runId = jdbc.queryForObject("""
                INSERT INTO connector_run (source_id, vendor_id, outlet_id, run_trigger, status, attempt,
                    available_at, started_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'RUNNING', 1, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, source.id, source.vendorId, source.outletId, trigger,
                ts(now), ts(now), ts(now), ts(now));
        return runView(loadRunForVendor(runId, source.vendorId));
    }

    @Transactional
    public Map<String, Object> ingestManagedRecords(long runId, long vendorId, RecordsRequest request) {
        RunRow run = requireManagedRunning(runId, vendorId);
        return ingestRecordsForRun(run, request);
    }

    @Transactional
    public Map<String, Object> finishManagedRun(long runId, long vendorId, FinishRequest request) {
        RunRow run = requireManagedRunning(runId, vendorId);
        return finishRunForRun(run, request);
    }

    private RunRow requireManagedRunning(long runId, long vendorId) {
        RunRow run = loadRunForVendor(runId, vendorId);
        if (!"RUNNING".equals(run.status)) {
            throw new BusinessException(40900, "Sync run is not running.");
        }
        return run;
    }

    private Map<String, Object> ingestRecordsForRun(RunRow run, RecordsRequest request) {
        if (request == null || request.dataset() == null || request.dataset().isBlank()) {
            throw new BusinessException(40000, "dataset is required.");
        }
        String dataset = request.dataset().trim().toLowerCase(Locale.ROOT);
        if (!STAGED_DATASETS.contains(dataset)) {
            throw new BusinessException(40000, "Unsupported dataset.");
        }
        List<Map<String, Object>> records = request.records() == null ? List.of() : request.records();
        if (records.size() > MAX_BATCH_RECORDS) {
            throw new BusinessException(40000,
                    "A record batch may contain at most " + MAX_BATCH_RECORDS + " records.");
        }
        List<String> sourceDatasets = jdbc.queryForObject(
                "SELECT datasets::text FROM connector_source WHERE id = ? AND vendor_id = ?",
                (rs, rowNum) -> parseStringList(rs.getString(1)), run.sourceId, run.vendorId);
        if (sourceDatasets == null || !sourceDatasets.contains(dataset)) {
            throw new BusinessException(40900, "Dataset '" + dataset + "' is not selected for this source.");
        }
        Instant now = Instant.now();
        int index = 0;
        for (Map<String, Object> record : records) {
            if (record == null) {
                throw new BusinessException(40000, "Record " + index + " is empty.");
            }
            JsonNode node = objectMapper.valueToTree(record);
            if (!node.isObject()) {
                throw new BusinessException(40000, "Record " + index + " must be an object.");
            }
            String raw;
            try {
                raw = objectMapper.writeValueAsString(record);
            } catch (Exception error) {
                throw new BusinessException(40000, "Record " + index + " could not be serialized.");
            }
            if (raw.length() > 100000) {
                throw new BusinessException(40000, "Record " + index + " is too large.");
            }
            try {
                upsertRecord(run, dataset, node, raw, now);
            } catch (BusinessException error) {
                throw new BusinessException(error.getCode(), "Record " + index + ": " + error.getMessage());
            }
            index++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dataset", dataset);
        result.put("accepted", records.size());
        return result;
    }

    @Transactional
    public Map<String, Object> finishRun(long runId, long vendorId, String callbackToken, FinishRequest request) {
        RunRow run = requireRunnable(runId, vendorId, callbackToken);
        return finishRunForRun(run, request);
    }

    private Map<String, Object> finishRunForRun(RunRow run, FinishRequest request) {
        if (request == null || request.status() == null) {
            throw new BusinessException(40000, "A run status is required.");
        }
        String status = request.status().trim().toUpperCase(Locale.ROOT);
        if (!RUN_FINISH_STATUSES.contains(status)) {
            throw new BusinessException(40000, "Unsupported run status.");
        }
        String errorCode = sanitizeCode(request.errorCode());
        String errorMessage = sanitizeMessage(request.errorMessage());
        String summaryJson = request.summary() == null ? null : writeSummary(request.summary());
        boolean retryable = Boolean.TRUE.equals(request.retryable());
        boolean success = "SUCCEEDED".equals(status) || "PARTIAL".equals(status);
        boolean testRun = "TEST".equals(run.trigger);
        Instant now = Instant.now();
        SourceRow source = requireSourceById(run.sourceId, run.vendorId);

        if (!success && retryable && run.attempt < MAX_ATTEMPTS) {
            Instant retryAt = now.plusSeconds(30L * Math.max(1, run.attempt));
            jdbc.update("""
                    UPDATE connector_run
                       SET status = 'QUEUED', available_at = ?, finished_at = NULL, lease_expires_at = NULL,
                           callback_token_hash = NULL, error_code = ?, error_message = ?,
                           summary = ?::jsonb, updated_at = ?
                     WHERE id = ?
                    """, ts(retryAt), errorCode, errorMessage, summaryJson, ts(now), run.id);
            if (testRun) {
                jdbc.update("""
                        UPDATE connector_source SET last_test_status = ?, last_error_code = ?, updated_at = ?
                         WHERE id = ?
                        """, status, errorCode, ts(now), source.id);
            } else {
                jdbc.update("""
                        UPDATE connector_source SET last_status = ?, last_error_code = ?, updated_at = ?
                         WHERE id = ?
                        """, status, errorCode, ts(now), source.id);
            }
            return runView(loadRunForVendor(run.id, run.vendorId));
        }

        jdbc.update("""
                UPDATE connector_run
                   SET status = ?, finished_at = ?, lease_expires_at = NULL, callback_token_hash = NULL,
                       error_code = ?, error_message = ?, summary = ?::jsonb, updated_at = ?
                 WHERE id = ?
                """, status, ts(now), errorCode, errorMessage, summaryJson, ts(now), run.id);
        if (success) {
            if (testRun) {
                jdbc.update("""
                        UPDATE connector_source
                           SET test_passed_at = ?, last_test_status = 'PASSED', last_error_code = NULL, updated_at = ?
                         WHERE id = ?
                        """, ts(now), ts(now), source.id);
            } else {
                jdbc.update("""
                        UPDATE connector_source
                           SET last_success_at = ?, last_status = ?, last_error_code = NULL, updated_at = ?
                         WHERE id = ?
                        """, ts(now), status, ts(now), source.id);
            }
        } else {
            boolean actionNeeded = "ACTION_REQUIRED".equals(status)
                    || (errorCode != null && ACTION_CODES.contains(errorCode));
            if (testRun) {
                jdbc.update("""
                        UPDATE connector_source SET test_passed_at = NULL, last_test_status = ?,
                               last_error_code = ?, updated_at = ? WHERE id = ?
                        """, status, errorCode, ts(now), source.id);
            } else {
                jdbc.update("""
                        UPDATE connector_source SET last_status = ?, last_error_code = ?, updated_at = ?
                         WHERE id = ?
                        """, status, errorCode, ts(now), source.id);
            }
            if (actionNeeded) {
                String extra = testRun ? "" : ", last_test_status = NULL";
                jdbc.update("UPDATE connector_source SET status = CASE WHEN status = 'ACTIVE' THEN 'PAUSED' ELSE status END, "
                        + "next_run_at = NULL, test_passed_at = NULL" + extra + ", updated_at = ? WHERE id = ?",
                        ts(now), source.id);
                jdbc.update("""
                        UPDATE connector_run SET status = 'CANCELLED', finished_at = ?, updated_at = ?
                         WHERE source_id = ? AND status = 'QUEUED'
                        """, ts(now), ts(now), source.id);
            }
        }
        if (success && !testRun) {
            applyAutoInventoryImport(source, run, request.summary(), now);
        }
        return runView(loadRunForVendor(run.id, run.vendorId));
    }

    private void applyAutoInventoryImport(SourceRow source, RunRow run,
                                          Map<String, Object> summary, Instant now) {
        Object mode = parseMap(source.importPolicyJson).get("inventory");
        if (!"AUTO".equalsIgnoreCase(mode == null ? "" : String.valueOf(mode)) || summary == null) {
            return;
        }
        Object raw = summary.get("inventory");
        boolean complete = raw instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("complete"));
        if (!complete) return;
        try {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            template.executeWithoutResult(status -> importInventoryInternal(source, run.id, null, now, true));
        } catch (RuntimeException error) {
            // The run result and staged rows stay committed; manual import remains available.
            log.warn("Connector automatic inventory import failed runId={} errorType={}",
                    run.id, error.getClass().getSimpleName());
        }
    }

    // -------------------------------------------------------------- recording

    private void upsertRecord(RunRow run, String dataset, JsonNode node, String raw, Instant now) {
        switch (dataset) {
            case "products" -> upsertProduct(run, node, raw, now);
            case "inventory" -> upsertInventory(run, node, raw, now);
            case "sales" -> upsertSale(run, node, raw, now);
            default -> throw new BusinessException(40000, "Unsupported dataset.");
        }
    }

    private void upsertProduct(RunRow run, JsonNode node, String raw, Instant now) {
        String externalId = requiredExternalId(node);
        jdbc.update("""
                INSERT INTO connector_product (source_id, external_id, sku, barcode, name, category, brand,
                    price, cost, tax_rate, currency, source_updated_at_raw, raw_payload, run_id, fetched_at,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                ON CONFLICT (source_id, external_id) DO UPDATE SET
                    sku = EXCLUDED.sku, barcode = EXCLUDED.barcode, name = EXCLUDED.name,
                    category = EXCLUDED.category, brand = EXCLUDED.brand, price = EXCLUDED.price,
                    cost = EXCLUDED.cost, tax_rate = EXCLUDED.tax_rate, currency = EXCLUDED.currency,
                    source_updated_at_raw = EXCLUDED.source_updated_at_raw, raw_payload = EXCLUDED.raw_payload,
                    run_id = EXCLUDED.run_id, fetched_at = EXCLUDED.fetched_at, updated_at = EXCLUDED.updated_at
                """, run.sourceId, externalId, optionalText(node, "sku", 255), optionalText(node, "barcode", 255),
                optionalText(node, "name", 1024), optionalText(node, "category", 512),
                optionalText(node, "brand", 512), optionalDecimal(node, "price"),
                optionalDecimal(node, "cost"), optionalDecimal(node, "taxRate"),
                optionalText(node, "currency", 8), optionalText(node, "sourceUpdatedAt", 64),
                raw, run.id, ts(now), ts(now), ts(now));
    }

    private void upsertInventory(RunRow run, JsonNode node, String raw, Instant now) {
        String externalId = requiredExternalId(node);
        String outlet = optionalText(node, "outletExternalId", 255);
        if (outlet == null) outlet = "";
        jdbc.update("""
                INSERT INTO connector_inventory_observation (source_id, external_product_id,
                    outlet_external_id, quantity, observed_at_raw, raw_payload, run_id, fetched_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                ON CONFLICT (source_id, external_product_id, outlet_external_id) DO UPDATE SET
                    quantity = EXCLUDED.quantity, observed_at_raw = EXCLUDED.observed_at_raw,
                    raw_payload = EXCLUDED.raw_payload, run_id = EXCLUDED.run_id,
                    fetched_at = EXCLUDED.fetched_at, updated_at = EXCLUDED.updated_at
                """, run.sourceId, externalId, outlet, requiredDecimal(node, "quantity"),
                optionalText(node, "observedAt", 64), raw, run.id, ts(now), ts(now));
    }

    private void upsertSale(RunRow run, JsonNode node, String raw, Instant now) {
        String externalId = requiredExternalId(node);
        jdbc.update("""
                INSERT INTO connector_sale (source_id, external_id, occurred_at_raw, status, total, tax,
                    currency, raw_payload, run_id, fetched_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                ON CONFLICT (source_id, external_id) DO UPDATE SET
                    occurred_at_raw = EXCLUDED.occurred_at_raw, status = EXCLUDED.status,
                    total = EXCLUDED.total, tax = EXCLUDED.tax, currency = EXCLUDED.currency,
                    raw_payload = EXCLUDED.raw_payload, run_id = EXCLUDED.run_id,
                    fetched_at = EXCLUDED.fetched_at, updated_at = EXCLUDED.updated_at
                """, run.sourceId, externalId, optionalText(node, "occurredAt", 64),
                optionalText(node, "status", 64), optionalDecimal(node, "total"),
                optionalDecimal(node, "tax"), optionalText(node, "currency", 8),
                raw, run.id, ts(now), ts(now), ts(now));
        JsonNode lines = node.get("lines");
        if (lines != null && !lines.isNull()) {
            if (!lines.isArray()) {
                throw new BusinessException(40000, "lines must be an array.");
            }
            jdbc.update("DELETE FROM connector_sale_line WHERE source_id = ? AND sale_external_id = ?",
                    run.sourceId, externalId);
            int index = 0;
            for (JsonNode line : lines) {
                if (!line.isObject()) {
                    throw new BusinessException(40000, "Each sale line must be an object.");
                }
                String lineKey = optionalText(line, "lineKey", 128);
                lineKey = lineKey == null || lineKey.isBlank() ? String.valueOf(index) : lineKey.trim();
                String lineRaw;
                try {
                    lineRaw = objectMapper.writeValueAsString(line);
                } catch (Exception error) {
                    throw new BusinessException(40000, "A sale line could not be serialized.");
                }
                jdbc.update("""
                        INSERT INTO connector_sale_line (source_id, sale_external_id, line_key,
                            external_product_id, name, quantity, unit_price, line_total, tax,
                            raw_payload, run_id, fetched_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                        ON CONFLICT (source_id, sale_external_id, line_key) DO UPDATE SET
                            external_product_id = EXCLUDED.external_product_id, name = EXCLUDED.name,
                            quantity = EXCLUDED.quantity, unit_price = EXCLUDED.unit_price,
                            line_total = EXCLUDED.line_total, tax = EXCLUDED.tax,
                            raw_payload = EXCLUDED.raw_payload, run_id = EXCLUDED.run_id,
                            fetched_at = EXCLUDED.fetched_at
                        """, run.sourceId, externalId, lineKey,
                        optionalText(line, "externalProductId", 255), optionalText(line, "name", 1024),
                        optionalDecimal(line, "quantity"), optionalDecimal(line, "unitPrice"),
                        optionalDecimal(line, "lineTotal"), optionalDecimal(line, "tax"),
                        lineRaw, run.id, ts(now));
                index++;
            }
        } else if (lines != null && lines.isNull()) {
            // Explicit null means the source did not return a line collection.
        }
    }

    private static String requiredExternalId(JsonNode node) {
        JsonNode value = node.get("externalId");
        if (value == null || value.isNull()) {
            throw new BusinessException(40000, "externalId is required.");
        }
        if (!value.isTextual() && !value.isNumber()) {
            throw new BusinessException(40000, "externalId must be a string.");
        }
        String text = value.asText().trim();
        if (text.isEmpty()) throw new BusinessException(40000, "externalId is required.");
        if (text.length() > 255) throw new BusinessException(40000, "externalId is too long.");
        return text;
    }

    private static String optionalText(JsonNode node, String field, int maxLength) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        if (value.isObject() || value.isArray()) {
            throw new BusinessException(40000, field + " must be a scalar value.");
        }
        String text = value.asText();
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    private static BigDecimal optionalDecimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        if (value.isNumber()) return value.decimalValue();
        if (value.isTextual()) {
            String text = value.asText().trim();
            if (text.isEmpty()) return null;
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException error) {
                throw new BusinessException(40000, field + " must be a number.");
            }
        }
        throw new BusinessException(40000, field + " must be a number.");
    }

    private static BigDecimal requiredDecimal(JsonNode node, String field) {
        BigDecimal value = optionalDecimal(node, field);
        if (value == null) throw new BusinessException(40000, field + " is required.");
        return value;
    }

    private RunRow requireRunnable(long runId, long vendorId, String callbackToken) {
        List<RunRow> rows = jdbc.query(RUN_SELECT + " WHERE r.id = ? AND r.vendor_id = ?",
                (rs, rowNum) -> mapRun(rs), runId, vendorId);
        if (rows.isEmpty()) throw new BusinessException(40400, "Sync run not found.");
        RunRow run = rows.getFirst();
        if (run.callbackTokenHash == null || callbackToken == null || callbackToken.isBlank()
                || !MessageDigest.isEqual(run.callbackTokenHash.getBytes(StandardCharsets.UTF_8),
                sha256(callbackToken).getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(40100, "Invalid connector run callback token.");
        }
        if (!"RUNNING".equals(run.status)) {
            throw new BusinessException(40900, "Sync run is not running.");
        }
        return run;
    }

    // --------------------------------------------------------------- reads

    private SourceRow requireSource(long id, long vendorId, Long outletId) {
        SourceRow source = outletId != null
                ? querySource(id, vendorId, outletId)
                : null;
        if (source != null) return source;
        if (outletId == null) {
            List<SourceRow> rows = jdbc.query(SOURCE_SELECT + " WHERE s.id = ? AND s.vendor_id = ?",
                    (rs, rowNum) -> mapSource(rs), id, vendorId);
            if (!rows.isEmpty()) return rows.getFirst();
        }
        throw new BusinessException(40400, "Data source not found.");
    }

    private SourceRow querySource(long id, long vendorId, long outletId) {
        List<SourceRow> rows = jdbc.query(SOURCE_SELECT
                        + " WHERE s.id = ? AND s.vendor_id = ? AND s.outlet_id = ?",
                (rs, rowNum) -> mapSource(rs), id, vendorId, outletId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private SourceRow requireSourceById(long id, long vendorId) {
        List<SourceRow> rows = jdbc.query(SOURCE_SELECT + " WHERE s.id = ? AND s.vendor_id = ?",
                (rs, rowNum) -> mapSource(rs), id, vendorId);
        if (rows.isEmpty()) throw new BusinessException(40400, "Data source not found.");
        return rows.getFirst();
    }

    private RunRow loadRunForVendor(long runId, long vendorId) {
        List<RunRow> rows = jdbc.query(RUN_SELECT + " WHERE r.id = ? AND r.vendor_id = ?",
                (rs, rowNum) -> mapRun(rs), runId, vendorId);
        if (rows.isEmpty()) throw new BusinessException(40400, "Sync run not found.");
        return rows.getFirst();
    }

    private Map<String, Object> sourceView(SourceRow source) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", source.id);
        view.put("vendorId", source.vendorId);
        view.put("outletId", source.outletId);
        view.put("name", source.name);
        view.put("adapterKey", source.adapterKey);
        view.put("adapterVersion", source.adapterVersion);
        view.put("strategy", source.strategy);
        view.put("baseUrl", source.baseUrl);
        view.put("config", parseJson(source.configJson));
        view.put("datasets", parseJson(source.datasetsJson));
        view.put("importPolicy", parseJson(source.importPolicyJson));
        view.put("intervalMinutes", source.intervalMinutes);
        view.put("timezone", source.timezone);
        view.put("status", source.status);
        view.put("credentialConfigured", source.credentialConfigured);
        view.put("testPassedAt", source.testPassedAt);
        view.put("lastTestStatus", source.lastTestStatus);
        view.put("nextRunAt", source.nextRunAt);
        view.put("lastSuccessAt", source.lastSuccessAt);
        view.put("lastStatus", source.lastStatus);
        view.put("lastErrorCode", source.lastErrorCode);
        view.put("createdAt", source.createdAt);
        view.put("updatedAt", source.updatedAt);
        List<RunRow> runs = jdbc.query(RUN_SELECT + " WHERE r.source_id = ? ORDER BY r.id DESC LIMIT 1",
                (rs, rowNum) -> mapRun(rs), source.id);
        view.put("lastRun", runs.isEmpty() ? null : runView(runs.getFirst()));
        List<Map<String, Object>> imports = jdbc.query(
                IMPORT_SELECT + " WHERE source_id = ? ORDER BY id DESC LIMIT 1",
                (rs, rowNum) -> importView(rs), source.id);
        view.put("lastImport", imports.isEmpty() ? null : imports.getFirst());
        return view;
    }

    private Map<String, Object> runView(RunRow run) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", run.id);
        view.put("sourceId", run.sourceId);
        view.put("trigger", run.trigger);
        view.put("status", run.status);
        view.put("attempt", run.attempt);
        view.put("errorCode", run.errorCode);
        view.put("errorMessage", run.errorMessage);
        view.put("summary", parseJson(run.summaryJson));
        view.put("createdAt", run.createdAt);
        view.put("startedAt", run.startedAt);
        view.put("finishedAt", run.finishedAt);
        if ("QUEUED".equals(run.status)) view.put("nextAttemptAt", run.availableAt);
        return view;
    }

    // ------------------------------------------------------------ validation

    private void requireOutlet(long outletId, long vendorId) {
        Integer found = jdbc.queryForObject("""
                SELECT COUNT(*) FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL
                """, Integer.class, outletId, vendorId);
        if (found == null || found == 0) {
            throw new BusinessException(40000, "The outlet does not belong to this store.");
        }
    }

    private JsonNode adapterOrThrow(String key) {
        if (key == null || key.isBlank()) throw new BusinessException(40000, "Choose a connector adapter.");
        return catalog.find(key.trim()).orElseThrow(
                () -> new BusinessException(40000, "Unknown connector adapter."));
    }

    private String cleanName(String name) {
        if (name == null) throw new BusinessException(40000, "A source name is required.");
        String text = name.trim();
        if (text.isEmpty()) throw new BusinessException(40000, "A source name is required.");
        if (text.length() > 120) throw new BusinessException(40000, "The source name is too long.");
        return text;
    }

    private String requireStrategy(JsonNode adapter, String strategy) {
        if (strategy == null || !catalog.strategyKeys(adapter).contains(strategy.trim())) {
            throw new BusinessException(40000, "Choose a supported connection method.");
        }
        return strategy.trim();
    }

    private List<String> requireDatasets(JsonNode adapter, List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new BusinessException(40000, "Select at least one dataset.");
        }
        List<String> allowed = catalog.datasetKeys(adapter);
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (String item : requested) {
            if (item == null) continue;
            String key = item.trim().toLowerCase(Locale.ROOT);
            if (!allowed.contains(key)) {
                throw new BusinessException(40000, "Unsupported dataset: " + item + ".");
            }
            selected.add(key);
        }
        if (selected.isEmpty()) throw new BusinessException(40000, "Select at least one dataset.");
        return List.copyOf(selected);
    }

    private String validateBaseUrl(String raw) {
        if (raw == null) throw new BusinessException(40000, "A site URL is required.");
        String text = raw.trim();
        if (text.isEmpty() || text.length() > 1024) {
            throw new BusinessException(40000, "Enter a valid https site URL.");
        }
        try {
            URI uri = new URI(text);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null) {
                throw new BusinessException(40000, "The site URL must be an https URL without embedded credentials.");
            }
        } catch (URISyntaxException error) {
            throw new BusinessException(40000, "Enter a valid https site URL.");
        }
        return text;
    }

    private int validateInterval(Integer minutes) {
        int value = minutes == null ? 60 : minutes;
        if (value < 15 || value > 10080) {
            throw new BusinessException(40000, "The sync interval must be between 15 minutes and 7 days.");
        }
        return value;
    }

    private String validateTimezone(String timezone) {
        if (timezone == null || timezone.isBlank()) return null;
        String text = timezone.trim();
        if (text.length() > 64) throw new BusinessException(40000, "The timezone is too long.");
        try {
            ZoneId.of(text);
        } catch (Exception error) {
            throw new BusinessException(40000, "Enter a valid IANA timezone.");
        }
        return text;
    }

    private String validateConfig(JsonNode adapter, String strategy, List<String> datasets,
                                  Map<String, Object> config) {
        Map<String, Object> safe = config == null ? Map.of() : config;
        Set<String> declaredPaths = new HashSet<>();
        for (JsonNode field : adapter.path("configFields")) {
            declaredPaths.add(field.path("path").asText());
        }
        rejectSecretKeys(safe, "", declaredPaths);
        String json;
        try {
            json = objectMapper.writeValueAsString(safe);
        } catch (Exception error) {
            throw new BusinessException(40000, "The source settings could not be saved.");
        }
        if (json.length() > MAX_CONFIG_BYTES) {
            throw new BusinessException(40000, "The source settings are too large.");
        }
        for (JsonNode field : adapter.path("configFields")) {
            if (!fieldApplies(field, strategy, datasets)) continue;
            String path = field.path("path").asText();
            String label = field.path("label").asText(path);
            Object value = getPath(safe, path);
            boolean required = field.path("required").asBoolean(false);
            boolean missing = value == null || (value instanceof CharSequence text && text.toString().isBlank());
            if (required && missing) {
                throw new BusinessException(40000, "Missing required setting: " + label + ".");
            }
            if (!missing && "json".equals(field.path("type").asText())) {
                if (!(value instanceof Map<?, ?>) && !(value instanceof List<?>)) {
                    throw new BusinessException(40000, label + " must be a JSON object or array.");
                }
            }
        }
        return json;
    }

    private String validateImportPolicy(Map<String, Object> policy, List<String> datasets) {
        if (policy == null || policy.isEmpty()) return "{}";
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : policy.entrySet()) {
            String key = String.valueOf(entry.getKey()).trim().toLowerCase(Locale.ROOT);
            if (!datasets.contains(key)) {
                throw new BusinessException(40000,
                        "Import policy dataset is not selected: " + key + ".");
            }
            String mode = entry.getValue() == null
                    ? "" : String.valueOf(entry.getValue()).trim().toUpperCase(Locale.ROOT);
            if (!"STAGE".equals(mode) && !"AUTO".equals(mode)) {
                throw new BusinessException(40000, "Import policy must be STAGE or AUTO.");
            }
            if ("AUTO".equals(mode) && !"inventory".equals(key)) {
                throw new BusinessException(40000,
                        "Automatic import is not available for dataset '" + key + "' yet.");
            }
            normalized.put(key, mode);
        }
        try {
            return objectMapper.writeValueAsString(normalized);
        } catch (Exception error) {
            throw new BusinessException(40000, "Import policy could not be saved.");
        }
    }

    private String validateCredential(JsonNode adapter, Map<String, Object> credential, boolean required) {
        if (credential == null || credential.isEmpty()) {
            if (required) throw new BusinessException(40000, "Username and password are required.");
            return null;
        }
        Map<String, JsonNode> fields = new LinkedHashMap<>();
        for (JsonNode field : adapter.path("credentialFields")) {
            fields.put(field.path("key").asText(), field);
        }
        for (String key : credential.keySet()) {
            if (!fields.containsKey(key)) {
                throw new BusinessException(40000, "Unknown credential field: " + key + ".");
            }
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : fields.entrySet()) {
            Object raw = credential.get(entry.getKey());
            String text = credentialValue(raw);
            String label = entry.getValue().path("label").asText(entry.getKey());
            boolean requiredField = entry.getValue().path("required").asBoolean(false);
            if (text == null || text.isBlank()) {
                if (requiredField) throw new BusinessException(40000, label + " is required.");
                continue;
            }
            if (text.length() > 1024) throw new BusinessException(40000, label + " is too long.");
            normalized.put(entry.getKey(), text);
        }
        try {
            String json = objectMapper.writeValueAsString(normalized);
            if (json.length() > 8192) throw new BusinessException(40000, "Credentials are too large.");
            return json;
        } catch (BusinessException error) {
            throw error;
        } catch (Exception error) {
            throw new BusinessException(40000, "Credentials could not be saved.");
        }
    }

    private static String credentialValue(Object raw) {
        if (raw == null) return null;
        if (raw instanceof String || raw instanceof Number || raw instanceof Boolean) {
            return String.valueOf(raw);
        }
        throw new BusinessException(40000, "Credential values must be text.");
    }

    private static boolean fieldApplies(JsonNode field, String strategy, List<String> datasets) {
        if (field.has("strategies") && field.get("strategies").isArray()) {
            boolean matches = false;
            for (JsonNode item : field.get("strategies")) {
                if (strategy.equals(item.asText())) matches = true;
            }
            if (!matches) return false;
        }
        if (field.has("dataset") && !field.get("dataset").isNull()) {
            if (!datasets.contains(field.get("dataset").asText())) return false;
        }
        return true;
    }

    private static Object getPath(Map<String, Object> root, String path) {
        Object current = root;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map)) return null;
            current = map.get(part);
            if (current == null) return null;
        }
        return current;
    }

    static void rejectSecretKeys(Object value, String label, Set<String> declaredPaths) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                String path = label.isBlank() ? key : label + "." + key;
                if (!declaredPaths.contains(path) && SECRET_KEY.matcher(key).matches()) {
                    throw new BusinessException(40000,
                            "Connection secrets must be entered as credentials, not in source settings ("
                                    + path + ").");
                }
                rejectSecretKeys(entry.getValue(), path, declaredPaths);
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) rejectSecretKeys(item, label, declaredPaths);
        }
    }

    private String datasetsJson(List<String> datasets) {
        try {
            return objectMapper.writeValueAsString(datasets);
        } catch (Exception error) {
            throw new BusinessException(40000, "Datasets could not be saved.");
        }
    }

    private void writeCredential(long sourceId, String credentialJson, Long userId, Instant now) {
        jdbc.update("""
                INSERT INTO connector_credential (source_id, ciphertext, key_version, updated_by, updated_at)
                VALUES (?, ?, 1, ?, ?)
                ON CONFLICT (source_id) DO UPDATE SET
                    ciphertext = EXCLUDED.ciphertext, key_version = EXCLUDED.key_version,
                    updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at
                """, sourceId, cipher.encrypt(credentialJson), userId, ts(now));
    }

    private Map<String, Object> parseCredentials(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception error) {
            throw new BusinessException(50000, "Stored connector credential is invalid.");
        }
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception error) {
            return Map.of();
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception error) {
            return List.of();
        }
    }

    private Object parseJson(String json) {
        if (json == null) return null;
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception error) {
            return null;
        }
    }

    private boolean jsonEquals(String left, String right) {
        try {
            return objectMapper.readTree(left).equals(objectMapper.readTree(right));
        } catch (Exception error) {
            return false;
        }
    }

    private String writeSummary(Map<String, Object> summary) {
        try {
            String json = objectMapper.writeValueAsString(summary);
            if (json.length() > MAX_CONFIG_BYTES) {
                throw new BusinessException(40000, "Run summary is too large.");
            }
            return json;
        } catch (BusinessException error) {
            throw error;
        } catch (Exception error) {
            throw new BusinessException(40000, "Run summary is invalid.");
        }
    }

    private static String sanitizeCode(String value) {
        if (value == null) return null;
        String text = value.trim().toUpperCase(Locale.ROOT);
        if (text.isEmpty()) return null;
        return text.length() > 64 ? text.substring(0, 64) : text;
    }

    private static String sanitizeMessage(String value) {
        if (value == null) return null;
        String text = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        if (text.isEmpty()) return null;
        return text.length() > 512 ? text.substring(0, 512) : text;
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static SourceRow mapSource(ResultSet rs) throws SQLException {
        return new SourceRow(
                rs.getLong("id"), rs.getLong("vendor_id"), rs.getLong("outlet_id"),
                rs.getString("name"), rs.getString("adapter_key"), rs.getInt("adapter_version"),
                rs.getString("strategy"), rs.getString("base_url"), rs.getString("config_json"),
                rs.getString("datasets_json"), rs.getString("import_policy_json"),
                rs.getInt("interval_minutes"), rs.getString("timezone"),
                rs.getString("status"), instant(rs, "test_passed_at"), rs.getString("last_test_status"),
                instant(rs, "next_run_at"), instant(rs, "last_success_at"), rs.getString("last_status"),
                rs.getString("last_error_code"), instant(rs, "created_at"), instant(rs, "updated_at"),
                rs.getBoolean("credential_configured"));
    }

    private static RunRow mapRun(ResultSet rs) throws SQLException {
        return new RunRow(
                rs.getLong("id"), rs.getLong("source_id"), rs.getLong("vendor_id"),
                rs.getLong("outlet_id"), rs.getString("trigger"), rs.getString("status"),
                rs.getInt("attempt"), instant(rs, "available_at"), instant(rs, "started_at"),
                instant(rs, "finished_at"), instant(rs, "lease_expires_at"),
                rs.getString("callback_token_hash"), rs.getString("error_code"),
                rs.getString("error_message"), rs.getString("summary_json"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("sha256 unavailable", error);
        }
    }

    private record SourceRow(long id, long vendorId, long outletId, String name, String adapterKey,
                             int adapterVersion, String strategy, String baseUrl, String configJson,
                             String datasetsJson, String importPolicyJson, int intervalMinutes,
                             String timezone, String status,
                             Instant testPassedAt, String lastTestStatus, Instant nextRunAt,
                             Instant lastSuccessAt, String lastStatus, String lastErrorCode,
                             Instant createdAt, Instant updatedAt, boolean credentialConfigured) {}

    private record RunRow(long id, long sourceId, long vendorId, long outletId, String trigger,
                          String status, int attempt, Instant availableAt, Instant startedAt,
                          Instant finishedAt, Instant leaseExpiresAt, String callbackTokenHash,
                          String errorCode, String errorMessage, String summaryJson,
                          Instant createdAt, Instant updatedAt) {}

    private record ClaimRow(long id, long sourceId, long vendorId, String trigger, int attempt) {}

    private record StaleLease(long id, long sourceId, long vendorId, int attempt,
                              String sourceStatus, String trigger) {}

    private record InventoryRow(String externalProductId, String outletExternalId, BigDecimal quantity,
                                Long productId, Long productOutletId, boolean productDeleted) {}
}
