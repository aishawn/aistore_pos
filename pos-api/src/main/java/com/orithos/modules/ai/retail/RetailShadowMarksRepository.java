package com.orithos.modules.ai.retail;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

/**
 * Persistence for owner marks on shadow replenishment suggestions.
 *
 * <p>Scoped by outlet and store key so SKR and Demo never see each other's
 * decisions, even though both stores share the same database.
 */
@Repository
public class RetailShadowMarksRepository {

    private static final RowMapper<RetailShadowMark> ROW = (ResultSet rs, int rowNum) -> new RetailShadowMark(
            rs.getString("sku_id"),
            rs.getString("product_name"),
            rs.getString("mark"),
            rs.getBigDecimal("quantity"),
            rs.getString("note"),
            instant(rs, "marked_at"),
            instant(rs, "expires_at"));

    private static final String ACTIVE_SQL = """
            SELECT sku_id, product_name, mark, quantity, note, marked_at, expires_at
            FROM ai_replenishment_mark
            WHERE outlet_id = ? AND store_key = ? AND cleared_at IS NULL
              AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)
            ORDER BY marked_at DESC
            """;

    private static final String UPSERT_SQL = """
            INSERT INTO ai_replenishment_mark
                (outlet_id, store_key, sku_id, product_name, mark, quantity, note, marked_by, marked_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?)
            ON CONFLICT (outlet_id, store_key, sku_id) DO UPDATE
               SET product_name = EXCLUDED.product_name,
                   mark = EXCLUDED.mark,
                   quantity = EXCLUDED.quantity,
                   note = EXCLUDED.note,
                   marked_by = EXCLUDED.marked_by,
                   marked_at = CURRENT_TIMESTAMP,
                   expires_at = EXCLUDED.expires_at,
                   cleared_at = NULL
            RETURNING sku_id, product_name, mark, quantity, note, marked_at, expires_at
            """;

    private static final String CLEAR_SQL = """
            UPDATE ai_replenishment_mark
               SET cleared_at = CURRENT_TIMESTAMP
             WHERE outlet_id = ? AND store_key = ? AND sku_id = ? AND cleared_at IS NULL
            """;

    private final JdbcTemplate jdbc;

    public RetailShadowMarksRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<RetailShadowMark> active(long outletId, String storeKey) {
        return jdbc.query(ACTIVE_SQL, ROW, outletId, storeKey);
    }

    public RetailShadowMark save(long outletId, String storeKey, String skuId, String productName,
                                 String mark, BigDecimal quantity, String note, Long userId,
                                 Instant expiresAt) {
        return jdbc.queryForObject(UPSERT_SQL, ROW, outletId, storeKey, skuId, productName, mark,
                quantity, note, userId, expiresAt == null ? null : java.sql.Timestamp.from(expiresAt));
    }

    public boolean clear(long outletId, String storeKey, String skuId) {
        return jdbc.update(CLEAR_SQL, outletId, storeKey, skuId) > 0;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
