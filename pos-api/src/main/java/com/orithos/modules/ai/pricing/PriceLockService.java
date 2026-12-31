package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Manual per-store price hold. A hold stops AI/automatic price increases for
 * the product without blocking a person from editing the product price
 * directly in the retail ledger.
 */
@Service
public class PriceLockService {
    private final JdbcTemplate jdbc;

    public PriceLockService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PriceLock get(long vendorId, long outletId, long productId) {
        requireProduct(vendorId, outletId, productId);
        List<PriceLock> rows = jdbc.query("""
                SELECT product_id, outlet_id, locked, reason, locked_by, locked_at, locked_until
                FROM product_price_lock
                WHERE product_id = ? AND outlet_id = ?
                """, (rs, rowNum) -> {
            Timestamp lockedAt = rs.getTimestamp("locked_at");
            Timestamp lockedUntil = rs.getTimestamp("locked_until");
            Long lockedBy = rs.getObject("locked_by") instanceof Number value ? value.longValue() : null;
            return new PriceLock(
                    rs.getLong("product_id"),
                    rs.getLong("outlet_id"),
                    rs.getBoolean("locked"),
                    rs.getString("reason"),
                    lockedBy,
                    lockedAt == null ? null : lockedAt.toInstant(),
                    lockedUntil == null ? null : lockedUntil.toInstant());
        }, productId, outletId);
        return rows.isEmpty()
                ? new PriceLock(productId, outletId, false, null, null, null, null)
                : rows.getFirst();
    }

    public PriceLock set(long vendorId, long outletId, long productId, Long userId,
                         boolean locked, String reason, Instant lockedUntil) {
        requireProduct(vendorId, outletId, productId);
        if (locked && lockedUntil != null && !lockedUntil.isAfter(Instant.now())) {
            throw new BusinessException(40001, "A price-lock expiry must be in the future.");
        }
        String normalizedReason = reason == null || reason.isBlank() ? null : reason.strip();
        jdbc.update("""
                INSERT INTO product_price_lock
                    (product_id, outlet_id, locked, reason, locked_by, locked_at, locked_until)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?)
                ON CONFLICT (product_id, outlet_id) DO UPDATE SET
                    locked = EXCLUDED.locked,
                    reason = EXCLUDED.reason,
                    locked_by = EXCLUDED.locked_by,
                    locked_at = CURRENT_TIMESTAMP,
                    locked_until = EXCLUDED.locked_until
                """, productId, outletId, locked, locked ? normalizedReason : null,
                userId, locked ? Timestamp.from(lockedUntil) : null);
        return get(vendorId, outletId, productId);
    }

    public PriceLock unlock(long vendorId, long outletId, long productId, Long userId) {
        return set(vendorId, outletId, productId, userId, false, null, null);
    }

    private void requireProduct(long vendorId, long outletId, long productId) {
        Integer found = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product p
                JOIN outlet o ON o.id = p.outlet_id
                WHERE p.id = ? AND p.outlet_id = ? AND o.vendor_id = ? AND p.deleted_at IS NULL
                """, Integer.class, productId, outletId, vendorId);
        if (found == null || found == 0) {
            throw new BusinessException(40400, "Product or outlet is not available to this outlet.");
        }
    }

    public record PriceLock(long productId, long outletId, boolean locked, String reason,
                            Long lockedBy, Instant lockedAt, Instant lockedUntil) {
    }
}
