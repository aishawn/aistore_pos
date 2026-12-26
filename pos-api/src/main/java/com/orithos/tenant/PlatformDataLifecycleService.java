package com.orithos.tenant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.auth.AccountLifecycleService;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Governed test-tenant data lifecycle.
 *
 * <p>The purge is deliberately conservative: it only runs for an explicitly classified
 * TEST store, after a second active Owner approves it, and only when every non-database
 * copy has been shown to be absent. One unhandled copy blocks the whole request.</p>
 */
@Service
public class PlatformDataLifecycleService {

    private static final Pattern SQL_IDENTIFIER = Pattern.compile("[a-z_][a-z0-9_]*");
    private static final String PURGE_KIND = "TEST_DATA_PURGE";
    private static final List<String> BLOCKING_STORE_KEY_TABLES = List.of(
            "daily_sales_summaries", "sales", "products", "shopfront_product_mapping",
            "sync_jobs", "sync_runs", "pos_import_runs", "webhook_events", "store_mappings", "stores",
            "inventory_snapshot_manifests", "inventory_snapshot_scans", "inventory_snapshot_stage");
    private static final List<String> SOURCE_CHILD_TABLES = List.of(
            "connector_credential", "connector_inventory_observation", "connector_product",
            "connector_product_link", "connector_sale", "connector_sale_line", "external_sync_states");

    private final JdbcTemplate jdbc;
    private final VendorMapper vendorMapper;
    private final AccountLifecycleService accountLifecycle;
    private final ObjectMapper objectMapper;
    private final TenantProperties tenantProperties;

    public PlatformDataLifecycleService(JdbcTemplate jdbc, VendorMapper vendorMapper,
                                        AccountLifecycleService accountLifecycle,
                                        ObjectMapper objectMapper, TenantProperties tenantProperties) {
        this.jdbc = jdbc;
        this.vendorMapper = vendorMapper;
        this.accountLifecycle = accountLifecycle;
        this.objectMapper = objectMapper;
        this.tenantProperties = tenantProperties;
    }

    public String accountKind(Vendor vendor) {
        String stored = jdbc.queryForObject(
                "SELECT COALESCE(account_kind, 'customer') FROM vendor WHERE id = ?", String.class, vendor.getId());
        return stored == null ? "customer" : stored;
    }

    public Map<String, Object> preview(Long vendorId) {
        Vendor vendor = requireVendor(vendorId);
        String kind = accountKind(vendor);
        List<String> blockers = blockers(vendor, kind);
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("staffAccounts", count("SELECT COUNT(*) FROM app_user WHERE vendor_id = ? AND deleted_at IS NULL", vendorId));
        counts.put("completedSaleRecords", count("SELECT COUNT(*) FROM sale s JOIN outlet o ON o.id = s.outlet_id WHERE o.vendor_id = ? AND s.status = 'COMPLETED'", vendorId));
        counts.put("products", count("SELECT COUNT(*) FROM product p JOIN outlet o ON o.id = p.outlet_id WHERE o.vendor_id = ?", vendorId));
        counts.put("customers", count("SELECT COUNT(*) FROM customer c JOIN outlet o ON o.id = c.outlet_id WHERE o.vendor_id = ?", vendorId));
        counts.put("outlets", count("SELECT COUNT(*) FROM outlet WHERE vendor_id = ?", vendorId));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storeId", vendorId);
        body.put("accountKind", kind);
        body.put("eligible", "test".equals(kind) && blockers.isEmpty());
        body.put("blockers", blockers);
        body.put("counts", counts);
        body.put("operations", operations(vendorId));
        return body;
    }

    public Map<String, Object> setAccountKind(Long vendorId, String rawKind, Long actorId) {
        String kind = rawKind == null ? "" : rawKind.trim().toLowerCase(Locale.ROOT);
        if (!List.of("customer", "test").contains(kind)) {
            throw new BusinessException(40000, "accountKind must be customer or test");
        }
        Vendor vendor = requireVendor(vendorId);
        if (tenantProperties.platformOperatorSlugNormalized().equalsIgnoreCase(vendor.getSubdomain())) {
            throw new BusinessException(40920, "The operator store cannot be classified as customer or test through this flow");
        }
        if (activeOperationCount(vendorId) > 0) {
            throw new BusinessException(40920, "Finish or reject the open data operation before changing classification");
        }
        jdbc.update("""
                UPDATE vendor
                SET account_kind = ?, account_kind_updated_at = CURRENT_TIMESTAMP, account_kind_updated_by = ?
                WHERE id = ?
                """, kind, actorId, vendorId);
        return preview(vendorId);
    }

    public Map<String, Object> createPurgeRequest(Long vendorId, String reason, String ticketRef,
                                                  String confirmSubdomain, Long actorId, String actorName) {
        Vendor vendor = requireVendor(vendorId);
        Map<String, Object> preview = preview(vendorId);
        if (!"test".equals(preview.get("accountKind"))) {
            throw new BusinessException(40920, "Only stores explicitly classified as test can be purged");
        }
        if (!castStrings(preview.get("blockers")).isEmpty()) {
            throw new BusinessException(40920, "Purge is blocked: " + String.join("; ", castStrings(preview.get("blockers"))));
        }
        if (confirmSubdomain == null || !confirmSubdomain.trim().equalsIgnoreCase(vendor.getSubdomain())) {
            throw new BusinessException(40000, "Type the store subdomain exactly to confirm");
        }
        if (activeOperationCount(vendorId) > 0) {
            throw new BusinessException(40921, "A test-data purge is already awaiting approval or running");
        }
        Long id = jdbc.queryForObject("""
                INSERT INTO platform_data_operation
                    (tenant_id, kind, status, requested_by, requested_by_name, reason, ticket_ref)
                VALUES (?, ?, 'PENDING_APPROVAL', ?, ?, ?, ?)
                RETURNING id
                """, Long.class, vendorId, PURGE_KIND, actorId, actorName, reason.trim(),
                ticketRef == null || ticketRef.isBlank() ? null : ticketRef.trim());
        return requireOperation(vendorId, id);
    }

    public Map<String, Object> reject(Long operationId, Long actorId, String actorName, String note) {
        Map<String, Object> op = requireOperationById(operationId);
        if (!"PENDING_APPROVAL".equals(op.get("status"))) {
            throw new BusinessException(40922, "Only a pending request can be rejected");
        }
        if (actorId != null && actorId.equals(((Number) op.get("requestedBy")).longValue())) {
            throw new BusinessException(40923, "The person who requested a purge cannot reject or approve it");
        }
        jdbc.update("""
                UPDATE platform_data_operation
                SET status = 'REJECTED', approved_by = ?, approved_by_name = ?, approved_at = CURRENT_TIMESTAMP,
                    decision_note = ?, completed_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PENDING_APPROVAL'
                """, actorId, actorName, note, operationId);
        return requireOperationById(operationId);
    }

    /**
     * Approval and database purge share one transaction. Any failure rolls the whole purge
     * back; the controller records the failure outside this transaction.
     */
    @Transactional
    public Map<String, Object> approveAndExecute(Long operationId, Long approverId, String approverName,
                                                 String decisionNote) {
        Map<String, Object> op = requireOperationByIdForUpdate(operationId);
        if (!"PENDING_APPROVAL".equals(op.get("status"))) {
            throw new BusinessException(40922, "This request is no longer pending");
        }
        if (approverId != null && approverId.equals(((Number) op.get("requestedBy")).longValue())) {
            throw new BusinessException(40923, "A second Owner must approve a test-data purge");
        }
        Long vendorId = ((Number) op.get("tenantId")).longValue();
        Vendor vendor = requireVendor(vendorId);
        String kind = accountKind(vendor);
        if (!"test".equals(kind)) {
            throw new BusinessException(40920, "This store is no longer classified as test");
        }
        List<String> blockers = blockers(vendor, kind);
        if (!blockers.isEmpty()) {
            throw new BusinessException(40920, "Purge is blocked: " + String.join("; ", blockers));
        }
        jdbc.update("""
                UPDATE platform_data_operation
                SET status = 'RUNNING', approved_by = ?, approved_by_name = ?, approved_at = CURRENT_TIMESTAMP,
                    decision_note = ?, started_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PENDING_APPROVAL'
                """, approverId, approverName, decisionNote, operationId);
        Map<String, Object> summary = executePurge(vendorId);
        jdbc.update("""
                UPDATE platform_data_operation
                SET status = 'SUCCEEDED', completed_at = CURRENT_TIMESTAMP, summary_json = ?, error_summary = NULL
                WHERE id = ? AND status = 'RUNNING'
                """, json(summary), operationId);
        return requireOperationById(operationId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long operationId, String error) {
        String summary = error == null ? "Purge failed" : error.substring(0, Math.min(error.length(), 800));
        jdbc.update("""
                UPDATE platform_data_operation
                SET status = 'FAILED', completed_at = CURRENT_TIMESTAMP, error_summary = ?
                WHERE id = ? AND status IN ('RUNNING', 'PENDING_APPROVAL')
                """, summary, operationId);
    }

    public Map<String, Object> requireOperation(Long vendorId, Long operationId) {
        List<Map<String, Object>> found = jdbc.query("""
                SELECT * FROM platform_data_operation WHERE id = ? AND tenant_id = ?
                """, (rs, rowNum) -> mapOperation(rs), operationId, vendorId);
        if (found.isEmpty()) throw new BusinessException(40420, "Data operation not found");
        return found.get(0);
    }

    public Map<String, Object> requireOperationById(Long operationId) {
        List<Map<String, Object>> found = jdbc.query(
                "SELECT * FROM platform_data_operation WHERE id = ?",
                (rs, rowNum) -> mapOperation(rs), operationId);
        if (found.isEmpty()) throw new BusinessException(40420, "Data operation not found");
        return found.get(0);
    }

    private Map<String, Object> requireOperationByIdForUpdate(Long operationId) {
        List<Map<String, Object>> found = jdbc.query(
                "SELECT * FROM platform_data_operation WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> mapOperation(rs), operationId);
        if (found.isEmpty()) throw new BusinessException(40420, "Data operation not found");
        return found.get(0);
    }

    private Map<String, Object> executePurge(Long vendorId) {
        Vendor vendor = requireVendor(vendorId);
        List<Long> outletIds = jdbc.queryForList("SELECT id FROM outlet WHERE vendor_id = ?", Long.class, vendorId);
        int outletsRemoved = outletIds.size();
        if (outletIds.isEmpty()) outletIds = List.of(-1L);
        long staffRows = count("SELECT COUNT(*) FROM app_user WHERE vendor_id = ?", vendorId);

        // Child rows without a vendor_id/outlet_id column, in child-first order.
        jdbc.update("DELETE FROM ai_chat_message WHERE thread_id IN (SELECT id FROM ai_chat_thread WHERE vendor_id = ?)", vendorId);
        jdbc.update("DELETE FROM ai_forecast_replenishment_shadow_item WHERE replenishment_shadow_run_id IN (SELECT id FROM ai_forecast_replenishment_shadow_run WHERE vendor_id = ?)", vendorId);
        jdbc.update("DELETE FROM ai_forecast_sku_shadow_item WHERE run_id IN (SELECT id FROM ai_forecast_sku_shadow_run WHERE vendor_id = ?)", vendorId);
        for (String table : SOURCE_CHILD_TABLES) {
            jdbc.update("DELETE FROM " + safeIdentifier(table) + " WHERE source_id IN (SELECT id FROM connector_source WHERE vendor_id = ?)", vendorId);
        }
        jdbc.update("DELETE FROM invoice_scan_line WHERE session_id IN (SELECT id FROM invoice_scan_session WHERE vendor_id = ?)", vendorId);
        jdbc.update("""
                DELETE FROM purchase_receipt_batch
                WHERE receipt_line_id IN (
                    SELECT l.id FROM purchase_receipt_line l
                    JOIN purchase_receipt r ON r.id = l.receipt_id
                    WHERE r.vendor_id = ?
                )
                """, vendorId);
        jdbc.update("DELETE FROM purchase_receipt_line WHERE receipt_id IN (SELECT id FROM purchase_receipt WHERE vendor_id = ?)", vendorId);
        jdbc.update("DELETE FROM pos_api_webhook_delivery WHERE webhook_id IN (SELECT w.id FROM webhook w JOIN outlet o ON o.id = w.outlet_id WHERE o.vendor_id = ?)", vendorId);

        accountLifecycle.revokeAndDeleteVendorAccounts(vendorId);

        Map<String, List<String>> tenantColumns = tenantTableColumns();
        long rowsDeleted = 0;
        int tablesTouched = 0;
        for (Map.Entry<String, List<String>> entry : tenantColumns.entrySet()) {
            String table = entry.getKey();
            List<String> columns = entry.getValue();
            String quoted = quoteIdentifier(table);
            String where = tenantWhere(columns);
            List<Object> args = tenantWhereArgs(columns, vendorId);
            int changed = jdbc.update("DELETE FROM " + quoted + " WHERE " + where, args.toArray());
            rowsDeleted += changed;
            if (changed > 0) tablesTouched++;
            Long remaining = jdbc.queryForObject("SELECT COUNT(*) FROM " + quoted + " WHERE " + where,
                    Long.class, args.toArray());
            if (remaining != null && remaining > 0) {
                throw new IllegalStateException("Purge verification failed for " + table + ": " + remaining + " rows remain");
            }
        }
        rowsDeleted += jdbc.update("DELETE FROM outlet WHERE vendor_id = ?", vendorId);

        // Keep a non-personal tombstone so the store id and subdomain cannot be silently reused.
        jdbc.update("""
                UPDATE vendor
                SET status = 'deleted', name = ?, url = NULL, contact_name = NULL, trial_ends_at = NULL,
                    outlet_id = NULL, r2_prefix = NULL, default_tax_rate_id = NULL,
                    account_kind = 'test', account_kind_updated_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, "Deleted test store #" + vendorId, vendorId);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("databaseTenantTables", tenantColumns.size());
        summary.put("tablesWithRowsRemoved", tablesTouched);
        summary.put("rowsRemoved", rowsDeleted);
        summary.put("staffAccountsRemoved", staffRows);
        summary.put("outletsRemoved", outletsRemoved);
        summary.put("retained", List.of("platform audit events", "data-operation record", "non-personal store tombstone"));
        summary.put("backupNote", "Existing encrypted backups expire under the backup retention schedule and are not selectively edited.");
        return summary;
    }

    private List<String> blockers(Vendor vendor, String kind) {
        List<String> blockers = new ArrayList<>();
        if (!"test".equals(kind)) {
            blockers.add("Classify this store as a test store first.");
        }
        if (tenantProperties.platformOperatorSlugNormalized().equalsIgnoreCase(vendor.getSubdomain())) {
            blockers.add("The operator store is protected.");
        }
        String r2 = jdbc.query("SELECT r2_prefix FROM vendor WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, vendor.getId());
        if (r2 != null && !r2.isBlank()) {
            blockers.add("Object storage still has a prefix for this store; an object-storage adapter is required before a database-only purge.");
        }
        Map<String, Long> legacy = new LinkedHashMap<>();
        for (String table : BLOCKING_STORE_KEY_TABLES) {
            try {
                Long present = jdbc.queryForObject("SELECT COUNT(*) FROM " + safeIdentifier(table) + " WHERE store_key = ?",
                        Long.class, vendor.getSubdomain());
                if (present != null && present > 0) legacy.put(table, present);
            } catch (RuntimeException missingTable) {
                // A deployment may not have every legacy table. Missing tables cannot contain data.
            }
        }
        if (!legacy.isEmpty()) {
            blockers.add("Legacy store-key data exists in " + legacy.keySet() + "; it is outside the verified purge scope.");
        }
        Long sharedReviewLinks = jdbc.queryForObject("""
                SELECT COUNT(*) FROM competitor_source_terms_review r
                JOIN competitor_price_source s ON s.id = r.source_id
                WHERE s.vendor_id = ?
                """, Long.class, vendor.getId());
        if (sharedReviewLinks != null && sharedReviewLinks > 0) {
            blockers.add("A platform competitor-source terms review references this store's source; resolve that review before purging.");
        }
        return blockers;
    }

    private Map<String, List<String>> tenantTableColumns() {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.table_name, c.column_name
                FROM information_schema.columns c
                JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                  AND c.column_name IN ('vendor_id', 'outlet_id')
                  AND c.table_name NOT IN ('vendor', 'outlet')
                ORDER BY c.table_name, c.column_name
                """, rs -> {
            String table = rs.getString("table_name");
            tables.computeIfAbsent(table, ignored -> new ArrayList<>()).add(rs.getString("column_name"));
        });
        tables.keySet().removeIf(table -> !SQL_IDENTIFIER.matcher(table).matches());
        return orderChildFirst(tables);
    }

    /**
     * Foreign keys inside the tenant-owned table graph require child rows to be removed
     * before the parent rows they point at. Unknown cycles fail closed.
     */
    private Map<String, List<String>> orderChildFirst(Map<String, List<String>> tables) {
        Map<String, Integer> remainingChildren = new LinkedHashMap<>();
        Map<String, List<String>> parentsByChild = new LinkedHashMap<>();
        for (String table : tables.keySet()) remainingChildren.put(table, 0);
        jdbc.query("""
                SELECT tc.table_name AS child_table, ccu.table_name AS parent_table
                FROM information_schema.table_constraints tc
                JOIN information_schema.constraint_column_usage ccu
                  ON ccu.constraint_name = tc.constraint_name AND ccu.constraint_schema = tc.constraint_schema
                WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = 'public'
                """, rs -> {
            String child = rs.getString("child_table");
            String parent = rs.getString("parent_table");
            if (child == null || parent == null || child.equals(parent)) return;
            if (!tables.containsKey(child) || !tables.containsKey(parent)) return;
            parentsByChild.computeIfAbsent(child, ignored -> new ArrayList<>()).add(parent);
            remainingChildren.merge(parent, 1, Integer::sum);
        });
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        for (Map.Entry<String, Integer> entry : remainingChildren.entrySet()) {
            if (entry.getValue() == 0) queue.add(entry.getKey());
        }
        Map<String, List<String>> ordered = new LinkedHashMap<>();
        while (!queue.isEmpty()) {
            String table = queue.removeFirst();
            ordered.put(table, tables.get(table));
            for (String parent : parentsByChild.getOrDefault(table, List.of())) {
                int next = remainingChildren.merge(parent, -1, Integer::sum);
                if (next == 0) queue.addLast(parent);
            }
        }
        if (ordered.size() != tables.size()) {
            throw new IllegalStateException("Could not order tenant tables for purge; foreign-key cycle requires an explicit adapter");
        }
        return ordered;
    }

    private static String tenantWhere(List<String> columns) {
        boolean vendor = columns.contains("vendor_id");
        boolean outlet = columns.contains("outlet_id");
        if (vendor && outlet) return "(vendor_id = ? OR outlet_id IN (SELECT id FROM outlet WHERE vendor_id = ?))";
        if (vendor) return "vendor_id = ?";
        if (outlet) return "outlet_id IN (SELECT id FROM outlet WHERE vendor_id = ?)";
        throw new IllegalStateException("No tenant column");
    }

    private List<Object> tenantWhereArgs(List<String> columns, Long vendorId) {
        List<Object> args = new ArrayList<>();
        if (columns.contains("vendor_id")) args.add(vendorId);
        if (columns.contains("outlet_id")) args.add(vendorId);
        return args;
    }

    private List<Map<String, Object>> operations(Long vendorId) {
        return jdbc.query("""
                SELECT * FROM platform_data_operation WHERE tenant_id = ? ORDER BY requested_at DESC, id DESC LIMIT 20
                """, (rs, rowNum) -> mapOperation(rs), vendorId);
    }

    private Map<String, Object> mapOperation(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getLong("id"));
        row.put("tenantId", rs.getLong("tenant_id"));
        row.put("kind", rs.getString("kind"));
        row.put("status", rs.getString("status"));
        row.put("requestedBy", rs.getLong("requested_by"));
        row.put("requestedByName", rs.getString("requested_by_name"));
        row.put("requestedAt", time(rs.getTimestamp("requested_at")));
        row.put("reason", rs.getString("reason"));
        row.put("ticketRef", rs.getString("ticket_ref"));
        row.put("approvedBy", rs.getObject("approved_by") == null ? null : rs.getLong("approved_by"));
        row.put("approvedByName", rs.getString("approved_by_name"));
        row.put("approvedAt", time(rs.getTimestamp("approved_at")));
        row.put("decisionNote", rs.getString("decision_note"));
        row.put("startedAt", time(rs.getTimestamp("started_at")));
        row.put("completedAt", time(rs.getTimestamp("completed_at")));
        row.put("summary", parseJson(rs.getString("summary_json")));
        row.put("errorSummary", rs.getString("error_summary"));
        return row;
    }

    private Object parseJson(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return objectMapper.readValue(value, Map.class);
        } catch (JsonProcessingException ignored) {
            return value;
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize purge summary", error);
        }
    }

    private long activeOperationCount(Long vendorId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM platform_data_operation
                WHERE tenant_id = ? AND status IN ('PENDING_APPROVAL', 'APPROVED', 'RUNNING')
                """, Long.class, vendorId);
        return count == null ? 0 : count;
    }

    private long count(String sql, long vendorId) {
        Long value = jdbc.queryForObject(sql, Long.class, vendorId);
        return value == null ? 0 : value;
    }

    private Vendor requireVendor(Long vendorId) {
        Vendor vendor = vendorMapper.findById(vendorId);
        if (vendor == null) throw new BusinessException(40410, "Store not found");
        return vendor;
    }

    private static String safeIdentifier(String value) {
        if (value == null || !SQL_IDENTIFIER.matcher(value).matches()) {
            throw new IllegalStateException("Unsafe SQL identifier");
        }
        return value;
    }

    private static String quoteIdentifier(String value) {
        return "\"" + safeIdentifier(value) + "\"";
    }

    private static OffsetDateTime time(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }

    @SuppressWarnings("unchecked")
    private static List<String> castStrings(Object value) {
        return value instanceof List<?> list ? (List<String>) list : List.of();
    }
}
