package com.orithos.modules.workspace;

import com.orithos.modules.integration.connector.ConnectorReadinessService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * AI trial lifecycle for AI-only stores.
 *
 * <p>The clock starts the first time an outlet has at least one source whose
 * inventory advice is genuinely READY (mapped products + imported stock +
 * imported sales with the engine's history window). It never starts on
 * signup, and expiry never changes workspace_mode or creates a POS trial.</p>
 */
@Service
public class AiTrialService {
    public static final int TRIAL_DAYS = 14;
    public static final int REGISTRATION_DEADLINE_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final ConnectorReadinessService readiness;

    public AiTrialService(JdbcTemplate jdbc, ConnectorReadinessService readiness) {
        this.jdbc = jdbc;
        this.readiness = readiness;
    }

    /** Called once when an AI-only store is provisioned; idempotent. */
    public void createForAiSignup(long outletId, long vendorId, Instant now) {
        jdbc.update("""
                INSERT INTO outlet_ai_entitlement
                    (outlet_id, vendor_id, status, trial_deadline_at, updated_at)
                VALUES (?, ?, 'NOT_STARTED', ?, ?)
                ON CONFLICT (outlet_id) DO NOTHING
                """, outletId, vendorId, ts(now.plus(REGISTRATION_DEADLINE_DAYS, ChronoUnit.DAYS)), ts(now));
    }

    /**
     * Starts the trial only when the outlet is AI-only and a real source has
     * reached READY. Once started, later data degradation never resets it.
     */
    public void maybeStartTrial(long outletId, long vendorId) {
        Instant now = Instant.now();
        EntitlementRow row = find(outletId, vendorId);
        if (row == null || !"NOT_STARTED".equals(row.status())) return;
        if (now.isAfter(row.deadlineAt())) {
            jdbc.update("UPDATE outlet_ai_entitlement SET status = 'EXPIRED', updated_at = ? WHERE outlet_id = ?",
                    ts(now), outletId);
            return;
        }
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ?",
                String.class, outletId, vendorId);
        if (!"AI_ONLY".equals(mode)) return;
        List<Long> sourceIds = jdbc.queryForList(
                "SELECT id FROM connector_source WHERE outlet_id = ? AND vendor_id = ? ORDER BY id DESC",
                Long.class, outletId, vendorId);
        for (Long sourceId : sourceIds) {
            try {
                if (readiness.readiness(sourceId, vendorId, outletId)
                        .get("inventoryAdvice") instanceof ConnectorReadinessService.InventoryReadiness advice
                        && advice.ready()) {
                    Instant endsAt = now.plus(TRIAL_DAYS, ChronoUnit.DAYS);
                    int updated = jdbc.update("""
                            UPDATE outlet_ai_entitlement
                               SET status = 'TRIAL', trial_started_at = ?, trial_ends_at = ?, updated_at = ?
                             WHERE outlet_id = ? AND status = 'NOT_STARTED'
                            """, ts(now), ts(endsAt), ts(now), outletId);
                    if (updated > 0) return;
                    return;
                }
            } catch (RuntimeException ignored) {
                // One incomplete source must not prevent checking the others.
            }
        }
    }

    /**
     * Returns the live commercial state. Expiry is applied lazily. A missing
     * row on an AI-only store is treated as not started with no implicit start;
     * legacy POS stores simply have no AI trial.
     */
    public TrialView describe(long outletId, long vendorId) {
        maybeStartTrial(outletId, vendorId);
        EntitlementRow row = find(outletId, vendorId);
        if (row == null) {
            return new TrialView("NOT_STARTED", null, null, null, null, false);
        }
        Instant now = Instant.now();
        String status = row.status();
        if ("TRIAL".equals(status) && row.endsAt() != null && !now.isBefore(row.endsAt())) {
            jdbc.update("UPDATE outlet_ai_entitlement SET status = 'EXPIRED', updated_at = ? WHERE outlet_id = ?",
                    ts(now), outletId);
            status = "EXPIRED";
        }
        if ("NOT_STARTED".equals(status) && now.isAfter(row.deadlineAt())) {
            jdbc.update("UPDATE outlet_ai_entitlement SET status = 'EXPIRED', updated_at = ? WHERE outlet_id = ?",
                    ts(now), outletId);
            status = "EXPIRED";
        }
        Long daysRemaining = null;
        if (row.endsAt() != null) {
            long seconds = Math.max(0, Duration.between(now, row.endsAt()).getSeconds());
            daysRemaining = (seconds + 86_399) / 86_400;
        }
        boolean canUseAi = "TRIAL".equals(status);
        return new TrialView(status, row.startedAt(), row.endsAt(), row.deadlineAt(), daysRemaining, canUseAi);
    }

    private EntitlementRow find(long outletId, long vendorId) {
        List<EntitlementRow> rows = jdbc.query("""
                SELECT status, trial_started_at, trial_ends_at, trial_deadline_at
                  FROM outlet_ai_entitlement WHERE outlet_id = ? AND vendor_id = ?
                """, (rs, rowNum) -> new EntitlementRow(
                rs.getString("status"),
                toInstant(rs.getTimestamp("trial_started_at")),
                toInstant(rs.getTimestamp("trial_ends_at")),
                toInstant(rs.getTimestamp("trial_deadline_at"))), outletId, vendorId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    private record EntitlementRow(String status, Instant startedAt, Instant endsAt, Instant deadlineAt) {}

    public record TrialView(String status, Instant trialStartedAt, Instant trialEndsAt, Instant trialDeadlineAt,
                            Long daysRemaining, boolean canUseAi) {}
}
