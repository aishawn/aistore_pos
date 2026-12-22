package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mirrors the external POS product economics into the canonical product tables
 * used by native pricing advice and by a later cutover:
 * shelf price (GST inclusive), unit cost and tax rate.
 *
 * <p>Only AI-only outlets may run this. It never edits the external POS.
 * Values are applied only when present and valid; missing values stay missing.
 * A product becomes ACTIVE only when it has both a tax rate and a shelf price.
 * {@code price} is the shelf price including GST; {@code cost} is the unit cost
 * excluding tax; {@code taxRate} is percentage points (10 = 10% GST).</p>
 */
@Service
public class ConnectorCatalogImportService {
    private final JdbcTemplate jdbc;

    public ConnectorCatalogImportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Map<String, Object> importProducts(long sourceId, long vendorId, long outletId, Long userId) {
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        if (!"AI_ONLY".equals(mode)) {
            throw new BusinessException(40900,
                    "External prices can only be imported while the outlet is AI-only. Its native catalogue is authoritative after cutover.");
        }
        Integer sourceExists = jdbc.queryForObject("""
                SELECT COUNT(*) FROM connector_source
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, Integer.class, sourceId, vendorId, outletId);
        if (sourceExists == null || sourceExists == 0) {
            throw new BusinessException(40400, "Connector source not found for this store.");
        }
        List<ProductRow> rows = jdbc.query("""
                SELECT l.external_product_id, l.product_id, p.name AS product_name,
                       cp.price, cp.cost, cp.tax_rate, cp.currency
                  FROM connector_product_link l
                  JOIN connector_product cp
                    ON cp.source_id = l.source_id AND cp.external_id = l.external_product_id
                  JOIN product p
                    ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                 WHERE l.source_id = ?
                 ORDER BY p.id
                """, (rs, rowNum) -> new ProductRow(
                rs.getString("external_product_id"), rs.getLong("product_id"), rs.getString("product_name"),
                rs.getBigDecimal("price"), rs.getBigDecimal("cost"), rs.getBigDecimal("tax_rate"),
                rs.getString("currency")), outletId, sourceId);
        Instant now = Instant.now();
        Timestamp nowTs = Timestamp.from(now);
        int matched = rows.size();
        int applied = 0;
        int skipped = 0;
        int activated = 0;
        for (ProductRow row : rows) {
            ProductPlan plan = plan(row.price(), row.cost(), row.taxRate(), row.currency());
            if (!plan.ok()) {
                skipped++;
                continue;
            }
            if (plan.taxRate() != null) {
                Long taxId = findOrCreateTaxRate(plan.taxRate(), outletId);
                jdbc.update("""
                        UPDATE product SET tax_rate_id = ?, updated_at = CURRENT_TIMESTAMP
                         WHERE id = ? AND outlet_id = ? AND deleted_at IS NULL
                        """, taxId, row.productId(), outletId);
            }
            if (plan.cost() != null) {
                jdbc.update("""
                        UPDATE product SET cost = ?, updated_at = CURRENT_TIMESTAMP
                         WHERE id = ? AND outlet_id = ? AND deleted_at IS NULL
                        """, plan.cost().setScale(4, RoundingMode.HALF_UP), row.productId(), outletId);
            }
            if (plan.price() != null) {
                upsertDefaultPrice(row.productId(), outletId, plan.price(), plan.taxRate());
            }
            // Mirror availability: sellable only with a tax rate and a price.
            boolean sellable = plan.price() != null && plan.taxRate() != null;
            jdbc.update("""
                    UPDATE product SET status = ?, updated_at = CURRENT_TIMESTAMP
                     WHERE id = ? AND outlet_id = ? AND deleted_at IS NULL
                    """, sellable ? "ACTIVE" : "NOT_ACTIVE", row.productId(), outletId);
            if (sellable) activated++;
            applied++;
        }
        Long importId = jdbc.queryForObject("""
                INSERT INTO connector_import_run (source_id, vendor_id, outlet_id, dataset,
                    status, matched, applied, unmatched, skipped, created_by, created_at, finished_at)
                VALUES (?, ?, ?, 'products', 'COMPLETED', ?, ?, 0, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, sourceId, vendorId, outletId, matched, applied, skipped, userId, nowTs, nowTs);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", importId);
        result.put("sourceId", sourceId);
        result.put("vendorId", vendorId);
        result.put("outletId", outletId);
        result.put("dataset", "products");
        result.put("status", "COMPLETED");
        result.put("matched", matched);
        result.put("applied", applied);
        result.put("unmatched", 0);
        result.put("skipped", skipped);
        result.put("activated", activated);
        result.put("createdAt", now);
        result.put("finishedAt", now);
        return result;
    }

    /** Validates canonical economics. A missing value is left missing, never replaced by zero. */
    static ProductPlan plan(BigDecimal price, BigDecimal cost, BigDecimal taxRate, String currency) {
        if (currency != null && !currency.isBlank() && !"AUD".equalsIgnoreCase(currency.trim())) {
            return ProductPlan.skip();
        }
        if (price == null && cost == null && taxRate == null) return ProductPlan.skip();
        if (price != null && (price.signum() < 0 || price.scale() > 8)) return ProductPlan.skip();
        if (cost != null && (cost.signum() < 0 || cost.scale() > 8)) return ProductPlan.skip();
        if (taxRate != null && (taxRate.signum() < 0 || taxRate.compareTo(new BigDecimal("100")) > 0)) {
            return ProductPlan.skip();
        }
        return new ProductPlan(true, price, cost, taxRate);
    }

    private void upsertDefaultPrice(long productId, long outletId, BigDecimal price, BigDecimal taxRate) {
        BigDecimal priceValue = price.setScale(6, RoundingMode.HALF_UP);
        BigDecimal priceEx = null;
        if (taxRate != null) {
            BigDecimal divisor = BigDecimal.ONE.add(taxRate.divide(new BigDecimal("100"), 8, RoundingMode.HALF_UP));
            priceEx = priceValue.divide(divisor, 6, RoundingMode.HALF_UP);
        }
        List<Long> existing = jdbc.queryForList("""
                SELECT id FROM product_price
                 WHERE product_id = ? AND outlet_id = ?
                 ORDER BY quantity, id LIMIT 1
                """, Long.class, productId, outletId);
        if (existing.isEmpty()) {
            jdbc.update("""
                    INSERT INTO product_price (product_id, quantity, price, price_ex, outlet_id)
                    VALUES (?, 1, ?, ?, ?)
                    """, productId, priceValue, priceEx, outletId);
        } else {
            jdbc.update("""
                    UPDATE product_price SET price = ?, price_ex = ?
                     WHERE id = ? AND product_id = ? AND outlet_id = ?
                    """, priceValue, priceEx, existing.getFirst(), productId, outletId);
        }
    }

    private Long findOrCreateTaxRate(BigDecimal taxRate, long outletId) {
        List<Long> existing = jdbc.queryForList("""
                SELECT id FROM tax_rate
                 WHERE outlet_id = ? AND deleted_at IS NULL AND ABS(amount - ?) < 0.0001
                 ORDER BY is_default DESC, id LIMIT 1
                """, Long.class, outletId, taxRate);
        if (!existing.isEmpty()) return existing.getFirst();
        String value = taxRate.stripTrailingZeros().toPlainString();
        String name = taxRate.compareTo(BigDecimal.TEN) == 0 ? "GST" : "Imported tax " + value + "%";
        return jdbc.queryForObject("""
                INSERT INTO tax_rate (name, amount, is_default, outlet_id)
                VALUES (?, ?, 0, ?) RETURNING id
                """, Long.class, name, taxRate.setScale(4, RoundingMode.HALF_UP), outletId);
    }

    private record ProductRow(String externalProductId, long productId, String productName,
                              BigDecimal price, BigDecimal cost, BigDecimal taxRate, String currency) {}

    record ProductPlan(boolean ok, BigDecimal price, BigDecimal cost, BigDecimal taxRate) {
        static ProductPlan skip() { return new ProductPlan(false, null, null, null); }
    }
}
