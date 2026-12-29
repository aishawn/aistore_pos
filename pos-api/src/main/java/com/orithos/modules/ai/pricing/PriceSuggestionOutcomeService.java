package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Records whether a price the user actually saved can be confirmed by reading
 * the price ledger back. The client supplies the intent (suggestion id + price it
 * believes it saved); the server supplies the previous/suggested evidence from
 * the matching interaction row and the authoritative readback price.
 */
@Service
public class PriceSuggestionOutcomeService {
    private final JdbcTemplate jdbc;

    public PriceSuggestionOutcomeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Outcome(long id, String suggestionId, String outcome, BigDecimal appliedPrice,
                          BigDecimal readbackPrice, BigDecimal previousPrice, BigDecimal suggestedPrice,
                          String engineVersion) {
    }

    public record OutcomeRow(long id, long productId, String productName, String suggestionId, String outcome,
                             BigDecimal appliedPrice, BigDecimal readbackPrice, BigDecimal previousPrice,
                             BigDecimal suggestedPrice, String engineVersion, String createdAt) {
    }

    public record OutcomeReport(int days, String since, long total, long applied, long mismatch,
                                List<OutcomeRow> items) {
    }

    /**
     * Read-only reconciliation view for the current outlet. Counts cover the whole
     * window while items are the latest records in that same window.
     */
    public OutcomeReport report(long vendorId, long outletId, int days, int limit) {
        int safeDays = Math.max(1, Math.min(days, 365));
        int safeLimit = Math.max(1, Math.min(limit, 100));
        Instant since = Instant.now().minus(safeDays, ChronoUnit.DAYS);
        Timestamp sinceTs = Timestamp.from(since);
        Counts counts = jdbc.queryForObject("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE outcome = 'APPLIED') AS applied,
                       count(*) FILTER (WHERE outcome = 'MISMATCH') AS mismatch
                FROM price_suggestion_outcome
                WHERE vendor_id = ? AND outlet_id = ? AND created_at >= ?
                """, (rs, rowNum) -> new Counts(rs.getLong("total"), rs.getLong("applied"),
                rs.getLong("mismatch")), vendorId, outletId, sinceTs);
        List<OutcomeRow> items = jdbc.query("""
                SELECT o.id, o.product_id, COALESCE(p.name, 'Product #' || o.product_id) AS product_name,
                       o.suggestion_id, o.outcome, o.applied_price, o.readback_price, o.previous_price,
                       o.suggested_price, o.engine_version,
                       to_char(o.created_at, 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS created_at
                FROM price_suggestion_outcome o
                LEFT JOIN product p ON p.id = o.product_id AND p.outlet_id = o.outlet_id
                WHERE o.vendor_id = ? AND o.outlet_id = ? AND o.created_at >= ?
                ORDER BY o.created_at DESC, o.id DESC
                LIMIT ?
                """, (rs, rowNum) -> new OutcomeRow(
                rs.getLong("id"), rs.getLong("product_id"), rs.getString("product_name"),
                rs.getString("suggestion_id"), rs.getString("outcome"), rs.getBigDecimal("applied_price"),
                rs.getBigDecimal("readback_price"), rs.getBigDecimal("previous_price"),
                rs.getBigDecimal("suggested_price"), rs.getString("engine_version"), rs.getString("created_at")),
                vendorId, outletId, sinceTs, safeLimit);
        Counts safeCounts = counts == null ? new Counts(0, 0, 0) : counts;
        return new OutcomeReport(safeDays, since.toString(), safeCounts.total(), safeCounts.applied(),
                safeCounts.mismatch(), items == null ? List.of() : items);
    }

    record Counts(long total, long applied, long mismatch) {
    }

    public Outcome record(long vendorId, long outletId, Long userId, long productId, String suggestionId,
                          BigDecimal appliedPrice, String engineVersion) {
        if (appliedPrice == null || appliedPrice.signum() <= 0) {
            throw new BusinessException(40010, "Applied price must be positive");
        }
        List<BigDecimal> price = jdbc.query("""
                SELECT (
                    SELECT pp.price FROM product_price pp
                    WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id
                    ORDER BY pp.quantity, pp.id LIMIT 1
                ) AS current_price
                FROM product p
                JOIN outlet o ON o.id = p.outlet_id AND o.vendor_id = ?
                WHERE p.id = ? AND p.outlet_id = ? AND p.deleted_at IS NULL AND o.deleted_at IS NULL
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, (rs, rowNum) -> rs.getBigDecimal("current_price"), vendorId, productId, outletId);
        if (price.isEmpty()) throw new BusinessException(40410, "Product not found in this outlet.");
        BigDecimal readbackPrice = price.getFirst();

        List<Previous> previousRows = jdbc.query("""
                SELECT current_price, suggested_price, engine_version
                FROM price_suggestion_interaction
                WHERE vendor_id = ? AND outlet_id = ? AND product_id = ? AND suggestion_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 1
                """, (rs, rowNum) -> new Previous(
                rs.getBigDecimal("current_price"), rs.getBigDecimal("suggested_price"),
                rs.getString("engine_version")), vendorId, outletId, productId, suggestionId);
        Previous previous = previousRows.isEmpty() ? null : previousRows.getFirst();
        String version = previous != null && previous.engineVersion() != null
                ? previous.engineVersion() : engineVersion;
        String outcome = outcomeFor(appliedPrice, readbackPrice);
        Long id = jdbc.queryForObject("""
                INSERT INTO price_suggestion_outcome
                    (vendor_id, outlet_id, product_id, user_id, suggestion_id, engine_version,
                     previous_price, suggested_price, applied_price, readback_price, outcome)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class,
                vendorId, outletId, productId, userId, suggestionId, version,
                previous == null ? null : previous.currentPrice(),
                previous == null ? null : previous.suggestedPrice(),
                appliedPrice, readbackPrice, outcome);
        return new Outcome(id == null ? 0L : id, suggestionId, outcome, appliedPrice, readbackPrice,
                previous == null ? null : previous.currentPrice(),
                previous == null ? null : previous.suggestedPrice(), version);
    }

    static String outcomeFor(BigDecimal appliedPrice, BigDecimal readbackPrice) {
        return readbackPrice != null && appliedPrice != null && readbackPrice.compareTo(appliedPrice) == 0
                ? "APPLIED" : "MISMATCH";
    }

    record Previous(BigDecimal currentPrice, BigDecimal suggestedPrice, String engineVersion) {
    }
}
