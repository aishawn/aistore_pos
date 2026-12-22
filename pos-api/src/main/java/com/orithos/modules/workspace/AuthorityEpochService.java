package com.orithos.modules.workspace;

import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single-writer bookkeeping for one outlet's sales/stock facts.
 *
 * <p>AI_ONLY may have at most one EXTERNAL_POS epoch. The first real import
 * claims it atomically. A second connector can still be configured as a source
 * but cannot import/import current facts until the first authority is resolved.
 * POS_ENABLED outlets are backfilled with an ORITHOS_NATIVE epoch.</p>
 */
@Service
public class AuthorityEpochService {
    public static final String EXTERNAL_POS = "EXTERNAL_POS";
    public static final String ORITHOS_NATIVE = "ORITHOS_NATIVE";

    private final JdbcTemplate jdbc;

    public AuthorityEpochService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public EpochView activeForOutlet(long vendorId, long outletId) {
        List<EpochView> rows = jdbc.query("""
                SELECT id, vendor_id, outlet_id, kind, connector_source_id,
                       valid_from, valid_to, status, activation_id
                  FROM outlet_authority_epoch
                 WHERE vendor_id = ? AND outlet_id = ? AND status = 'ACTIVE'
                 ORDER BY id DESC LIMIT 1
                """, (rs, rowNum) -> new EpochView(
                rs.getLong("id"), rs.getLong("vendor_id"), rs.getLong("outlet_id"),
                rs.getString("kind"), nullableLong(rs, "connector_source_id"),
                toInstant(rs.getTimestamp("valid_from")), toInstant(rs.getTimestamp("valid_to")),
                rs.getString("status"), nullableLong(rs, "activation_id")), vendorId, outletId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /**
     * Native tenders/refunds are allowed only while the outlet's active
     * authority is ORITHOS_NATIVE. AI-only stores are already blocked earlier
     * by the workspace write guard; this also catches inconsistent native stores.
     */
    public EpochView requireNativeAuthority(long vendorId, long outletId) {
        EpochView active = activeForOutlet(vendorId, outletId);
        if (active == null || !ORITHOS_NATIVE.equals(active.kind())) {
            throw new BusinessException(40900,
                    "This outlet does not have an active Orithos native ledger authority. Native checkout is not available.");
        }
        return active;
    }

    /** A brand-new full-POS outlet starts with the native ledger as its authority. */
    @Transactional
    public void registerNativeForNewOutlet(long vendorId, long outletId, Instant now) {
        Integer existing = jdbc.queryForObject("""
                SELECT COUNT(*) FROM outlet_authority_epoch
                 WHERE outlet_id = ? AND status = 'ACTIVE'
                """, Integer.class, outletId);
        if (existing != null && existing > 0) return;
        jdbc.update("""
                INSERT INTO outlet_authority_epoch
                    (vendor_id, outlet_id, kind, valid_from, status, created_at)
                VALUES (?, ?, 'ORITHOS_NATIVE', ?, 'ACTIVE', ?)
                """, vendorId, outletId, toTimestamp(now), toTimestamp(now));
    }

    /**
     * Called immediately before an external inventory/sales import. The outlet
     * row is locked so two concurrent first imports cannot both claim authority.
     */
    @Transactional
    public EpochView claimExternalAuthority(long vendorId, long outletId, long sourceId) {
        List<Long> locked = jdbc.query("""
                SELECT id FROM outlet
                 WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL FOR UPDATE
                """, (rs, rowNum) -> rs.getLong("id"), outletId, vendorId);
        if (locked.isEmpty()) throw new BusinessException(40410, "Outlet not found");
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ?",
                String.class, outletId, vendorId);
        if (!WorkspaceMode.AI_ONLY.name().equals(mode)) {
            throw new BusinessException(40900,
                    "External POS data can only be the current authority while the outlet is AI-only.");
        }
        Integer sourceExists = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_source
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, Integer.class, sourceId, vendorId, outletId);
        if (sourceExists == null || sourceExists == 0) {
            throw new BusinessException(40400, "Connector source not found for this store.");
        }
        EpochView active = activeForOutlet(vendorId, outletId);
        if (active != null) {
            if (EXTERNAL_POS.equals(active.kind()) && active.connectorSourceId() != null
                    && active.connectorSourceId() == sourceId) {
                return active;
            }
            throw new BusinessException(40900,
                    "This outlet already has a single active system of record. Only its current POS or Orithos native can write current facts.");
        }
        Instant now = Instant.now();
        Long id = jdbc.queryForObject("""
                INSERT INTO outlet_authority_epoch
                    (vendor_id, outlet_id, kind, connector_source_id, valid_from, status, created_at)
                VALUES (?, ?, 'EXTERNAL_POS', ?, ?, 'ACTIVE', ?)
                RETURNING id
                """, Long.class, vendorId, outletId, sourceId, Timestamp.from(now), Timestamp.from(now));
        return new EpochView(id, vendorId, outletId, EXTERNAL_POS, sourceId, now, null, "ACTIVE", null);
    }

    public Map<String, Object> view(EpochView epoch) {
        if (epoch == null) return null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", epoch.id());
        result.put("kind", epoch.kind());
        result.put("connectorSourceId", epoch.connectorSourceId());
        result.put("validFrom", epoch.validFrom());
        result.put("validTo", epoch.validTo());
        result.put("status", epoch.status());
        result.put("activationId", epoch.activationId());
        return result;
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    public record EpochView(long id, long vendorId, long outletId, String kind, Long connectorSourceId,
                            Instant validFrom, Instant validTo, String status, Long activationId) {}
}
