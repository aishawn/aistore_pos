package com.orithos.modules.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Explicit cutover from an external POS authority to the Orithos native ledger.
 * Preview does not change anything. Execute runs one transaction that closes
 * the external epoch, opens a native epoch, snapshots opening stock and only
 * then flips workspace_mode to POS_ENABLED. Any failure rolls the whole
 * transaction back, leaving the outlet AI-only with its external authority.
 */
@Service
public class PosActivationService {
    private final JdbcTemplate jdbc;
    private final AuthorityEpochService authority;
    private final ObjectMapper objectMapper;

    public PosActivationService(JdbcTemplate jdbc, AuthorityEpochService authority, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.authority = authority;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Map<String, Object> preview(long vendorId, long outletId, Long userId) {
        requireAiOnly(vendorId, outletId, "Only an AI-only outlet can preview a POS activation.");
        AuthorityEpochService.EpochView epoch = authority.activeForOutlet(vendorId, outletId);
        if (epoch == null || !AuthorityEpochService.EXTERNAL_POS.equals(epoch.kind())
                || epoch.connectorSourceId() == null) {
            throw new BusinessException(40900,
                    "No external POS is the current authority yet. Import products, stock and sales from one connector first.");
        }
        Snapshot snapshot = analyzeSnapshot(vendorId, outletId, epoch.connectorSourceId());
        Map<String, Object> preflight = preflight(snapshot);
        preflight.put("externalEpochId", epoch.id());
        preflight.put("connectorSourceId", epoch.connectorSourceId());
        Instant now = Instant.now();
        jdbc.update("""
                UPDATE pos_activation SET status = 'CANCELLED', cancelled_at = ?
                 WHERE vendor_id = ? AND outlet_id = ? AND status IN ('PREVIEWED', 'SCHEDULED')
                """, ts(now), vendorId, outletId);
        Long id = jdbc.queryForObject("""
                INSERT INTO pos_activation (vendor_id, outlet_id, status, external_epoch_id,
                    inventory_run_id, inventory_fetched_at, preflight_json, created_by, created_at)
                VALUES (?, ?, 'PREVIEWED', ?, ?, ?, ?::jsonb, ?, ?)
                RETURNING id
                """, Long.class, vendorId, outletId, epoch.id(), snapshot.inventoryRunId(),
                snapshot.inventoryFetchedAt() == null ? null : ts(snapshot.inventoryFetchedAt()),
                writeJson(preflight), userId, ts(now));
        Map<String, Object> view = activationView(id, vendorId, outletId);
        if (view != null) view.put("preflight", preflight);
        return view;
    }

    public Map<String, Object> get(long activationId, long vendorId, long outletId) {
        Map<String, Object> view = activationView(activationId, vendorId, outletId);
        if (view == null) throw new BusinessException(40400, "Activation preview not found.");
        return view;
    }

    /**
     * Schedule an already reviewed preview for a future instant. Nothing changes
     * now; the scheduler re-runs the same validation and cutover transaction at
     * the due time. A stale snapshot or changed authority makes the scheduled
     * attempt FAIL rather than silently switching on stale facts.
     */
    @Transactional
    public Map<String, Object> schedule(long activationId, long vendorId, long outletId, Instant scheduledFor) {
        if (scheduledFor == null) throw new BusinessException(40000, "scheduledFor is required.");
        Instant now = Instant.now();
        String timeProblem = validateScheduleTime(scheduledFor, now);
        if (timeProblem != null) throw new BusinessException(40000, timeProblem);
        List<Long> locked = jdbc.query("""
                SELECT id FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL FOR UPDATE
                """, (rs, rowNum) -> rs.getLong("id"), outletId, vendorId);
        if (locked.isEmpty()) throw new BusinessException(40410, "Outlet not found");
        requireAiOnly(vendorId, outletId, "This outlet is already using the Orithos native ledger.");
        ActivationRow activation = activationRow(activationId, vendorId, outletId);
        if (activation == null) throw new BusinessException(40400, "Activation preview not found.");
        if (!"PREVIEWED".equals(activation.status())) {
            throw new BusinessException(40900, "Only an unexecuted preview can be scheduled.");
        }
        AuthorityEpochService.EpochView epoch = authority.activeForOutlet(vendorId, outletId);
        if (epoch == null || !AuthorityEpochService.EXTERNAL_POS.equals(epoch.kind())
                || activation.externalEpochId() == null || epoch.id() != activation.externalEpochId()) {
            throw new BusinessException(40900, "The external authority changed after this preview. Create a new preview.");
        }
        SnapshotRun latest = epoch.connectorSourceId() == null ? null : latestCompleteInventoryRun(epoch.connectorSourceId());
        if (activation.inventoryRunId() == null || latest == null || !activation.inventoryRunId().equals(latest.id())) {
            throw new BusinessException(40900, "Stock has been refreshed since this preview. Create a new preview before scheduling.");
        }
        int updated = jdbc.update("""
                UPDATE pos_activation SET status = 'SCHEDULED', scheduled_for = ?, failure_code = NULL, failure_message = NULL
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ? AND status = 'PREVIEWED'
                """, ts(scheduledFor), activationId, vendorId, outletId);
        if (updated != 1) throw new BusinessException(40900, "This activation could not be scheduled.");
        return activationView(activationId, vendorId, outletId);
    }

    /** null when acceptable; otherwise a human-readable validation reason. */
    static String validateScheduleTime(Instant scheduledFor, Instant now) {
        if (scheduledFor == null) return "scheduledFor is required.";
        if (!scheduledFor.isAfter(now.plusSeconds(20))) return "Choose a time at least 20 seconds in the future.";
        if (scheduledFor.isAfter(now.plus(14, java.time.temporal.ChronoUnit.DAYS))) {
            return "Scheduled activation cannot be more than 14 days ahead.";
        }
        return null;
    }

    @Transactional
    public Map<String, Object> execute(long activationId, long vendorId, long outletId, Long userId) {
        List<Long> locked = jdbc.query("""
                SELECT id FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL FOR UPDATE
                """, (rs, rowNum) -> rs.getLong("id"), outletId, vendorId);
        if (locked.isEmpty()) throw new BusinessException(40410, "Outlet not found");
        requireAiOnly(vendorId, outletId, "This outlet is already using the Orithos native ledger.");
        ActivationRow activation = activationRow(activationId, vendorId, outletId);
        if (activation == null) throw new BusinessException(40400, "Activation preview not found.");
        if (!"PREVIEWED".equals(activation.status()) && !"SCHEDULED".equals(activation.status())) {
            throw new BusinessException(40900, "This activation is no longer executable (status " + activation.status() + "). Create a new preview.");
        }
        AuthorityEpochService.EpochView epoch = authority.activeForOutlet(vendorId, outletId);
        if (epoch == null || !AuthorityEpochService.EXTERNAL_POS.equals(epoch.kind())
                || epoch.connectorSourceId() == null
                || activation.externalEpochId() == null
                || epoch.id() != activation.externalEpochId()) {
            throw new BusinessException(40900, "The external authority changed after this preview. Create a new preview.");
        }
        Snapshot snapshot = analyzeSnapshot(vendorId, outletId, epoch.connectorSourceId());
        if (activation.inventoryRunId() == null || !activation.inventoryRunId().equals(snapshot.inventoryRunId())) {
            throw new BusinessException(40900, "Stock has been refreshed since this preview. Create a new preview before switching.");
        }
        if (!snapshot.blockers().isEmpty()) {
            throw new BusinessException(40900, "Activation is blocked: " + String.join(" ", snapshot.blockers()));
        }

        Instant now = Instant.now();
        int closed = jdbc.update("""
                UPDATE outlet_authority_epoch SET status = 'ENDED', valid_to = ?
                 WHERE id = ? AND status = 'ACTIVE'
                """, ts(now), epoch.id());
        if (closed != 1) throw new IllegalStateException("External authority was not active during cutover");
        Long nativeEpochId = jdbc.queryForObject("""
                INSERT INTO outlet_authority_epoch
                    (vendor_id, outlet_id, kind, valid_from, status, activation_id, created_at)
                VALUES (?, ?, 'ORITHOS_NATIVE', ?, 'ACTIVE', ?, ?)
                RETURNING id
                """, Long.class, vendorId, outletId, ts(now), activationId, ts(now));

        for (OpeningLine line : snapshot.opening()) {
            jdbc.update("""
                    INSERT INTO pos_opening_stock (activation_id, product_id, quantity, snapshot_run_id, fetched_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, activationId, line.productId(), line.quantity(), snapshot.inventoryRunId(),
                    ts(snapshot.inventoryFetchedAt()));
            jdbc.update("""
                    INSERT INTO product_inventory (product_id, outlet_id, quantity, updated_at)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT (product_id, outlet_id) DO UPDATE
                       SET quantity = EXCLUDED.quantity, updated_at = EXCLUDED.updated_at
                    """, line.productId(), outletId, line.quantity(), ts(now));
        }
        jdbc.update("""
                UPDATE connector_source SET status = 'PAUSED', next_run_at = NULL, updated_at = ?
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, ts(now), epoch.connectorSourceId(), vendorId, outletId);
        prepareCheckoutDefaults(outletId);
        jdbc.update("UPDATE outlet SET workspace_mode = 'POS_ENABLED' WHERE id = ? AND vendor_id = ?",
                outletId, vendorId);
        jdbc.update("""
                UPDATE pos_activation SET status = 'LIVE', native_epoch_id = ?, executed_at = ?, scheduled_for = NULL
                 WHERE id = ? AND status IN ('PREVIEWED', 'SCHEDULED')
                """, nativeEpochId, ts(now), activationId);
        Map<String, Object> view = activationView(activationId, vendorId, outletId);
        if (view != null) view.put("openingStockCount", snapshot.opening().size());
        return view;
    }

    @Transactional
    public Map<String, Object> cancel(long activationId, long vendorId, long outletId) {
        ActivationRow activation = activationRow(activationId, vendorId, outletId);
        if (activation == null) throw new BusinessException(40400, "Activation preview not found.");
        if (!"PREVIEWED".equals(activation.status()) && !"SCHEDULED".equals(activation.status())) {
            throw new BusinessException(40900, "Only a preview or scheduled activation that has not been executed can be cancelled.");
        }
        jdbc.update("UPDATE pos_activation SET status = 'CANCELLED', cancelled_at = ?, scheduled_for = NULL WHERE id = ?",
                ts(Instant.now()), activationId);
        return activationView(activationId, vendorId, outletId);
    }

    /** Due scheduled activations; the scheduler calls execute for each (same transaction path as manual). */
    public List<DueActivation> dueScheduled(Instant now, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbc.query("""
                SELECT id, vendor_id, outlet_id, created_by FROM pos_activation
                 WHERE status = 'SCHEDULED' AND scheduled_for IS NOT NULL AND scheduled_for <= ?
                 ORDER BY scheduled_for, id LIMIT ?
                """, (rs, rowNum) -> new DueActivation(
                rs.getLong("id"), rs.getLong("vendor_id"), rs.getLong("outlet_id"),
                nullableLong(rs, "created_by")), ts(now), safeLimit);
    }

    /**
     * Records a failed scheduled attempt in its own transaction after the
     * cutover transaction rolled back. Never changes a LIVE activation.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markScheduledFailed(long activationId, String code, String message) {
        String safeMessage = message == null ? "Scheduled activation could not run." : message;
        if (safeMessage.length() > 500) safeMessage = safeMessage.substring(0, 500);
        jdbc.update("""
                UPDATE pos_activation SET status = 'FAILED', failure_code = ?, failure_message = ?
                 WHERE id = ? AND status = 'SCHEDULED'
                """, code, safeMessage, activationId);
    }

    /**
     * Safe undo window: only before the first native sale and only while stock
     * still equals the recorded opening baseline. After that the two ledgers
     * have diverged and a one-click undo would silently lose data.
     */
    @Transactional
    public Map<String, Object> undo(long activationId, long vendorId, long outletId, Long userId) {
        List<Long> locked = jdbc.query("""
                SELECT id FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL FOR UPDATE
                """, (rs, rowNum) -> rs.getLong("id"), outletId, vendorId);
        if (locked.isEmpty()) throw new BusinessException(40410, "Outlet not found");
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ?",
                String.class, outletId, vendorId);
        if (!WorkspaceMode.POS_ENABLED.name().equals(mode)) {
            throw new BusinessException(40900, "This outlet is not using the Orithos native ledger.");
        }
        ActivationRow activation = activationRow(activationId, vendorId, outletId);
        if (activation == null) throw new BusinessException(40400, "Activation not found.");
        if (!"LIVE".equals(activation.status()) || activation.executedAt() == null
                || activation.nativeEpochId() == null || activation.externalEpochId() == null) {
            throw new BusinessException(40900, "Only a live cutover can be undone.");
        }
        AuthorityEpochService.EpochView active = authority.activeForOutlet(vendorId, outletId);
        if (active == null || !AuthorityEpochService.ORITHOS_NATIVE.equals(active.kind())
                || active.id() != activation.nativeEpochId()) {
            throw new BusinessException(40900, "The active native authority no longer matches this activation.");
        }
        int nativeSales = nativeSalesSince(outletId, activation.executedAt());
        int changedStock = changedOpeningStock(outletId, activationId);
        String blocker = undoBlocker(nativeSales, changedStock);
        if (blocker != null) throw new BusinessException(40900, blocker);

        Instant now = Instant.now();
        List<Long> externalSource = jdbc.query("""
                SELECT connector_source_id FROM outlet_authority_epoch
                 WHERE id = ? AND outlet_id = ? AND vendor_id = ?
                """, (rs, rowNum) -> rs.getLong("connector_source_id"),
                activation.externalEpochId(), outletId, vendorId);
        jdbc.update("UPDATE outlet_authority_epoch SET status = 'ENDED', valid_to = ? WHERE id = ? AND status = 'ACTIVE'",
                ts(now), activation.nativeEpochId());
        jdbc.update("""
                UPDATE outlet_authority_epoch SET status = 'ACTIVE', valid_to = NULL
                 WHERE id = ? AND outlet_id = ? AND vendor_id = ? AND status = 'ENDED'
                """, activation.externalEpochId(), outletId, vendorId);
        if (!externalSource.isEmpty()) {
            jdbc.update("""
                    UPDATE connector_source SET status = 'ACTIVE', next_run_at = ?, updated_at = ?
                     WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                    """, ts(now), ts(now), externalSource.getFirst(), vendorId, outletId);
        }
        jdbc.update("UPDATE outlet SET workspace_mode = 'AI_ONLY' WHERE id = ? AND vendor_id = ?",
                outletId, vendorId);
        jdbc.update("UPDATE pos_activation SET status = 'UNDONE', undone_at = ? WHERE id = ?",
                ts(now), activationId);
        Map<String, Object> view = activationView(activationId, vendorId, outletId);
        if (view != null) view.put("nativeSalesAtUndo", nativeSales);
        return view;
    }

    /** null means safe; otherwise the human-readable reason undo is refused. */
    static String undoBlocker(int nativeSales, int changedStock) {
        if (nativeSales > 0) {
            return "Orithos POS already has native sales, so this switch can no longer be undone automatically. Reconcile both ledgers manually.";
        }
        if (changedStock > 0) {
            return "Stock has changed since the opening snapshot. Reconcile inventory before considering an undo; automatic rollback would lose that work.";
        }
        return null;
    }

    /**
     * Read-only answer for the Settings workspace card: can the latest cutover
     * still be undone? Mirrors the safety gates in {@link #undo} without
     * changing anything. undo() remains authoritative and re-checks under lock.
     */
    public UndoStatus undoStatus(long vendorId, long outletId) {
        List<String> modes = jdbc.query("""
                SELECT workspace_mode FROM outlet
                 WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL
                """, (rs, rowNum) -> rs.getString("workspace_mode"), outletId, vendorId);
        if (modes.isEmpty() || !WorkspaceMode.POS_ENABLED.name().equals(modes.getFirst())) {
            return UndoStatus.of(false, "This outlet is not using the Orithos native ledger.");
        }
        List<Long> latestIds = jdbc.query("""
                SELECT id FROM pos_activation
                 WHERE vendor_id = ? AND outlet_id = ?
                 ORDER BY id DESC LIMIT 1
                """, (rs, rowNum) -> rs.getLong("id"), vendorId, outletId);
        if (latestIds.isEmpty()) {
            return UndoStatus.of(false, "No Orithos POS activation is recorded for this outlet.");
        }
        ActivationRow activation = activationRow(latestIds.getFirst(), vendorId, outletId);
        if (activation == null || !"LIVE".equals(activation.status()) || activation.executedAt() == null
                || activation.nativeEpochId() == null || activation.externalEpochId() == null) {
            return UndoStatus.of(false, "Only a live cutover can be undone.");
        }
        AuthorityEpochService.EpochView active = authority.activeForOutlet(vendorId, outletId);
        boolean authorityMatches = active != null
                && AuthorityEpochService.ORITHOS_NATIVE.equals(active.kind())
                && active.id() == activation.nativeEpochId();
        return evaluateUndoStatus(true, "LIVE", authorityMatches,
                nativeSalesSince(outletId, activation.executedAt()),
                changedOpeningStock(outletId, activation.id()));
    }

    /** Pure decision behind {@link #undoStatus}; testable without a database. */
    static UndoStatus evaluateUndoStatus(boolean posEnabled, String activationStatus, boolean authorityMatches,
                                         int nativeSales, int changedStock) {
        if (!posEnabled) return UndoStatus.of(false, "This outlet is not using the Orithos native ledger.");
        if (!"LIVE".equals(activationStatus)) return UndoStatus.of(false, "Only a live cutover can be undone.");
        if (!authorityMatches) {
            return UndoStatus.of(false, "The active native authority no longer matches this activation.");
        }
        String blocker = undoBlocker(nativeSales, changedStock);
        return blocker == null ? UndoStatus.of(true, null) : UndoStatus.of(false, blocker);
    }

    public record UndoStatus(boolean available, String reason) {
        static UndoStatus of(boolean available, String reason) {
            return new UndoStatus(available, reason);
        }
    }

    private int nativeSalesSince(long outletId, Instant executedAt) {
        return count("""
                SELECT COUNT(*) FROM sale
                 WHERE outlet_id = ? AND source_system IS NULL
                   AND (created_at >= ? OR updated_at >= ?)
                """, outletId, ts(executedAt), ts(executedAt));
    }

    private int changedOpeningStock(long outletId, long activationId) {
        return count("""
                SELECT COUNT(*) FROM pos_opening_stock os
                  LEFT JOIN product_inventory pi
                    ON pi.product_id = os.product_id AND pi.outlet_id = ?
                 WHERE os.activation_id = ?
                   AND (pi.quantity IS NULL OR ABS(pi.quantity - os.quantity) > 0.00005)
                """, outletId, activationId);
    }

    /** Latest activation for the current outlet, used by the post-switch undo window UI. */
    public Map<String, Object> latest(long vendorId, long outletId) {
        List<Long> ids = jdbc.query("""
                SELECT id FROM pos_activation
                 WHERE vendor_id = ? AND outlet_id = ?
                 ORDER BY id DESC LIMIT 1
                """, (rs, rowNum) -> rs.getLong("id"), vendorId, outletId);
        return ids.isEmpty() ? null : activationView(ids.getFirst(), vendorId, outletId);
    }

    private void requireAiOnly(long vendorId, long outletId, String message) {
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        if (!WorkspaceMode.AI_ONLY.name().equals(mode)) throw new BusinessException(40900, message);
    }

    /**
     * Give a newly converted AI-only outlet the same minimal checkout setup an
     * ordinary POS trial receives. Never changes existing register/payment rows.
     */
    private void prepareCheckoutDefaults(long outletId) {
        if (count("SELECT COUNT(*) FROM register WHERE outlet_id = ? AND deleted_at IS NULL", outletId) == 0) {
            jdbc.update("""
                    INSERT INTO register (name, outlet_id, invoice_number, closed)
                    VALUES ('Register #1', ?, '1000', 1)
                    """, outletId);
        }
        if (count("SELECT COUNT(*) FROM payment_method WHERE outlet_id = ? AND deleted_at IS NULL", outletId) == 0) {
            jdbc.update("""
                    INSERT INTO payment_method (name, type, surcharge, always_open_drawer, always_print,
                                                use_rounding, default_pay_exact, outlet_id)
                    VALUES ('Cash', 'CASH', 0, 1, 0, 1, 0, ?)
                    """, outletId);
        }
    }

    /**
     * A complete snapshot is the only source of opening stock. Every mapped
     * product must occur exactly once at a single external location; unknown
     * or ambiguous quantities block the cutover instead of becoming zero.
     */
    Snapshot analyzeSnapshot(long vendorId, long outletId, long sourceId) {
        List<LinkRow> links = jdbc.query("""
                SELECT l.external_product_id, l.product_id, p.name
                  FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                 WHERE l.source_id = ?
                 ORDER BY p.id
                """, (rs, rowNum) -> new LinkRow(rs.getString("external_product_id"),
                rs.getLong("product_id"), rs.getString("name")), outletId, sourceId);
        SnapshotRun run = latestCompleteInventoryRun(sourceId);
        Map<String, List<ObsRow>> observations = new LinkedHashMap<>();
        int snapshotRows = 0;
        if (run != null) {
            snapshotRows = jdbc.query("""
                    SELECT external_product_id, outlet_external_id, quantity
                      FROM connector_inventory_observation
                     WHERE source_id = ? AND run_id = ?
                     ORDER BY external_product_id, outlet_external_id
                    """, rs -> {
                int count = 0;
                while (rs.next()) {
                    count++;
                    observations.computeIfAbsent(rs.getString("external_product_id"), ignored -> new ArrayList<>())
                            .add(new ObsRow(rs.getString("outlet_external_id"), rs.getBigDecimal("quantity")));
                }
                return count;
            }, sourceId, run.id());
        }

        int sellable = count("""
                SELECT COUNT(*) FROM product p
                 WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                   AND p.tax_rate_id IS NOT NULL
                   AND EXISTS (SELECT 1 FROM product_price pp
                                WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id)
                """, outletId);
        int registers = count("SELECT COUNT(*) FROM register WHERE outlet_id = ? AND deleted_at IS NULL", outletId);
        int paymentMethods = count("SELECT COUNT(*) FROM payment_method WHERE outlet_id = ? AND deleted_at IS NULL", outletId);
        return evaluateSnapshot(links, run, observations, snapshotRows, sellable, registers, paymentMethods);
    }

    /** Pure assessment of a final snapshot against mapped products; testable without a database. */
    static Snapshot evaluateSnapshot(List<LinkRow> links, SnapshotRun run, Map<String, List<ObsRow>> observations,
                                     int snapshotRows, int sellable, int registers, int paymentMethods) {
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (links == null || links.isEmpty()) blockers.add("No staged products are mapped to this outlet.");
        if (run == null) blockers.add("No complete inventory snapshot has been synchronised for this source.");

        List<OpeningLine> opening = new ArrayList<>();
        int missing = 0;
        int ambiguous = 0;
        Map<String, List<ObsRow>> obs = observations == null ? Map.of() : observations;
        int linkCount = links == null ? 0 : links.size();
        for (LinkRow link : links == null ? List.<LinkRow>of() : links) {
            List<ObsRow> rows = obs.get(link.externalProductId());
            if (rows == null || rows.isEmpty()) {
                missing++;
                continue;
            }
            Set<String> locations = new LinkedHashSet<>();
            for (ObsRow row : rows) locations.add(row.outletExternalId() == null ? "" : row.outletExternalId());
            if (locations.size() != 1 || rows.size() != 1) {
                ambiguous++;
                continue;
            }
            BigDecimal quantity = rows.getFirst().quantity();
            if (quantity == null || quantity.signum() < 0) {
                missing++;
                continue;
            }
            opening.add(new OpeningLine(link.productId(), link.name(), quantity.setScale(4, RoundingMode.HALF_UP)));
        }
        if (missing > 0) blockers.add(missing + " mapped product(s) have no unambiguous non-negative stock quantity in the latest complete snapshot.");
        if (ambiguous > 0) blockers.add(ambiguous + " mapped product(s) appear at multiple external stock locations; the opening balance is ambiguous.");
        if (opening.isEmpty() && linkCount > 0 && run != null) blockers.add("No usable opening stock rows could be derived from the final snapshot.");
        if (sellable == 0) blockers.add("No native-sellable products yet: import prices, costs and tax (or set them in Orithos) so at least one product has ACTIVE status, a tax rate and a shelf price.");
        if (registers == 0) warnings.add("No Orithos register exists yet; Register #1 will be created when you activate.");
        if (paymentMethods == 0) warnings.add("No native payment method exists yet; a Cash payment method will be created when you activate.");
        return new Snapshot(run == null ? null : run.id(), run == null ? null : run.finishedAt(),
                linkCount, snapshotRows, opening, blockers, warnings, sellable, registers, paymentMethods);
    }

    private Map<String, Object> preflight(Snapshot snapshot) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("canExecute", snapshot.blockers().isEmpty());
        result.put("mappedProducts", snapshot.mappedProducts());
        result.put("snapshotRows", snapshot.snapshotRows());
        result.put("openingStockProducts", snapshot.opening().size());
        result.put("inventoryRunId", snapshot.inventoryRunId());
        result.put("inventoryFetchedAt", snapshot.inventoryFetchedAt());
        result.put("sellableProducts", snapshot.sellableProducts());
        result.put("registers", snapshot.registers());
        result.put("paymentMethods", snapshot.paymentMethods());
        result.put("blockers", snapshot.blockers());
        result.put("warnings", snapshot.warnings());
        return result;
    }

    private SnapshotRun latestCompleteInventoryRun(long sourceId) {
        List<SnapshotRun> rows = jdbc.query("""
                SELECT id, COALESCE(finished_at, created_at) AS captured_at
                  FROM connector_run
                 WHERE source_id = ? AND status IN ('SUCCEEDED', 'PARTIAL')
                   AND summary IS NOT NULL
                   AND summary -> 'inventory' ->> 'complete' = 'true'
                 ORDER BY id DESC LIMIT 1
                """, (rs, rowNum) -> new SnapshotRun(rs.getLong("id"),
                rs.getTimestamp("captured_at").toInstant()), sourceId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private ActivationRow activationRow(long id, long vendorId, long outletId) {
        List<ActivationRow> rows = jdbc.query("""
                SELECT id, status, external_epoch_id, native_epoch_id, inventory_run_id, executed_at
                  FROM pos_activation WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, (rs, rowNum) -> new ActivationRow(rs.getLong("id"), rs.getString("status"),
                nullableLong(rs, "external_epoch_id"), nullableLong(rs, "native_epoch_id"),
                nullableLong(rs, "inventory_run_id"),
                rs.getTimestamp("executed_at") == null ? null : rs.getTimestamp("executed_at").toInstant()),
                id, vendorId, outletId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Map<String, Object> activationView(long id, long vendorId, long outletId) {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT id, vendor_id, outlet_id, status, external_epoch_id, native_epoch_id,
                       inventory_run_id, inventory_fetched_at, preflight_json::text AS preflight,
                       failure_code, failure_message, created_at, executed_at, cancelled_at, undone_at, scheduled_for
                  FROM pos_activation WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, (rs, rowNum) -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", rs.getLong("id"));
            view.put("vendorId", rs.getLong("vendor_id"));
            view.put("outletId", rs.getLong("outlet_id"));
            view.put("status", rs.getString("status"));
            view.put("externalEpochId", nullableLong(rs, "external_epoch_id"));
            view.put("nativeEpochId", nullableLong(rs, "native_epoch_id"));
            view.put("inventoryRunId", nullableLong(rs, "inventory_run_id"));
            Timestamp fetched = rs.getTimestamp("inventory_fetched_at");
            view.put("inventoryFetchedAt", fetched == null ? null : fetched.toInstant());
            view.put("preflight", readJson(rs.getString("preflight")));
            view.put("failureCode", rs.getString("failure_code"));
            view.put("failureMessage", rs.getString("failure_message"));
            Timestamp createdAt = rs.getTimestamp("created_at");
            view.put("createdAt", createdAt == null ? null : createdAt.toInstant());
            Timestamp executedAt = rs.getTimestamp("executed_at");
            view.put("executedAt", executedAt == null ? null : executedAt.toInstant());
            Timestamp cancelledAt = rs.getTimestamp("cancelled_at");
            view.put("cancelledAt", cancelledAt == null ? null : cancelledAt.toInstant());
            Timestamp undoneAt = rs.getTimestamp("undone_at");
            view.put("undoneAt", undoneAt == null ? null : undoneAt.toInstant());
            Timestamp scheduledFor = rs.getTimestamp("scheduled_for");
            view.put("scheduledFor", scheduledFor == null ? null : scheduledFor.toInstant());
            return view;
        }, id, vendorId, outletId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise activation preflight", e);
        }
    }

    private Object readJson(String value) {
        if (value == null) return Map.of();
        try {
            return objectMapper.readValue(value, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read activation preflight", e);
        }
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    record LinkRow(String externalProductId, long productId, String name) {}
    record ObsRow(String outletExternalId, BigDecimal quantity) {}
    record SnapshotRun(long id, Instant finishedAt) {}
    private record ActivationRow(long id, String status, Long externalEpochId, Long nativeEpochId,
                                  Long inventoryRunId, Instant executedAt) {}
    record OpeningLine(long productId, String name, BigDecimal quantity) {}
    public record DueActivation(long id, long vendorId, long outletId, Long createdBy) {}
    record Snapshot(Long inventoryRunId, Instant inventoryFetchedAt, int mappedProducts, int snapshotRows,
                    List<OpeningLine> opening, List<String> blockers, List<String> warnings,
                    int sellableProducts, int registers, int paymentMethods) {}
}
