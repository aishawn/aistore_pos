package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Single server-side source of truth for margin-based price suggestions.
 *
 * <p>The page, assistant brief, decision preview and shadow snapshot all use
 * this query and {@link PriceSuggestionPolicy}; the browser no longer prices
 * products itself. Sales are net completed store-timezone units for the 28
 * business days ending today. Cost provenance is returned with every result.
 */
@Service
public class PriceSuggestionService {
    public static final double DEFAULT_MARGIN = 0.30;
    public static final String ENGINE_VERSION = "margin-review-v2";
    public static final int MAX_LIMIT = 100;

    private static final String SEARCH_CLAUSE = """
              AND (
                  p.name ILIKE ?
                  OR EXISTS (SELECT 1 FROM product_barcode pb WHERE pb.product_id = p.id AND pb.code ILIKE ?)
                  OR EXISTS (SELECT 1 FROM product_supplier ps WHERE ps.product_id = p.id AND ps.code ILIKE ?)
                  OR p.region ILIKE ?
                  OR p.vintage ILIKE ?
              )
            """;

    private static final String SUGGESTION_SQL = """
            WITH bounds AS (
                SELECT (CURRENT_TIMESTAMP AT TIME ZONE ?)::date AS today
            ), sold AS (
                SELECT si.product_id, SUM(si.quantity) AS units
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                CROSS JOIN bounds b
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                  AND COALESCE(s.business_date, s.local_sold_at::date, s.created_at::date)
                      BETWEEN b.today - 27 AND b.today
                GROUP BY si.product_id
            )
            SELECT p.id, p.name, p.type, p.abv, p.volume_ml, p.vintage,
                   c.name AS category_name,
                   (SELECT pp.price FROM product_price pp
                    WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id
                    ORDER BY pp.quantity, pp.id LIMIT 1) AS current_price,
                   CASE WHEN COALESCE(p.cost_percentage, 0) <> 0 THEN NULL
                        WHEN pc.landed_cost > 0 THEN pc.landed_cost
                        WHEN pc.average_cost > 0 THEN pc.average_cost
                        WHEN pc.cost > 0 THEN pc.cost
                        WHEN (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL) AND p.cost > 0 THEN p.cost
                        ELSE NULL END AS unit_cost,
                   CASE WHEN COALESCE(p.cost_percentage, 0) <> 0 THEN 'cost_percentage'
                        WHEN pc.landed_cost > 0 THEN 'product_cost.landed_cost'
                        WHEN pc.average_cost > 0 THEN 'product_cost.average_cost'
                        WHEN pc.cost > 0 THEN 'product_cost.cost'
                        WHEN (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL) AND p.cost > 0 THEN 'product.cost'
                        ELSE 'missing' END AS resolved_cost_source,
                   pc.cost_basis AS cost_basis,
                   pc.observed_at AS cost_observed_at,
                   pc.sample_units AS cost_sample_units,
                   tr.amount AS tax_percent,
                   COALESCE(inv.total_qty, 0) AS on_hand,
                   COALESCE(sold.units, 0) AS sold_units,
                   (SELECT pb.code FROM product_barcode pb
                    WHERE pb.product_id = p.id AND pb.code IS NOT NULL AND BTRIM(pb.code) <> ''
                    ORDER BY pb.id LIMIT 1) AS sku
            FROM product p
            LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id
            LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
            LEFT JOIN tax_rate tr ON tr.id = p.tax_rate_id AND tr.outlet_id = p.outlet_id AND tr.deleted_at IS NULL
            LEFT JOIN (
                SELECT product_id, outlet_id, SUM(quantity) AS total_qty
                FROM product_inventory GROUP BY product_id, outlet_id
            ) inv ON inv.product_id = p.id AND inv.outlet_id = p.outlet_id
            LEFT JOIN sold ON sold.product_id = p.id
            WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
            """;

    private static final String SUGGESTION_TAIL = """
            ORDER BY COALESCE(sold.units, 0) DESC, p.name, p.id
            LIMIT ? OFFSET ?
            """;

    private static final String COUNT_SQL = """
            SELECT COUNT(*) FROM product p
            WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
            """;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;

    public PriceSuggestionService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
    }

    public PriceSuggestionPage page(TenantContext tenant, double marginTarget, int offset, int limit,
                                    String productSearch) {
        if (tenant == null) return null;
        Long outletId = tenant.requireOutletId();
        if (outletId == null) return null;
        return page(tenant.vendorId(), outletId, marginTarget, offset, limit, productSearch);
    }

    public PriceSuggestionPage page(long vendorId, long outletId, double marginTarget, int offset, int limit,
                                    String productSearch) {
        double margin = normalizeMargin(marginTarget);
        int size = Math.max(1, Math.min(limit, MAX_LIMIT));
        int safeOffset = Math.max(0, offset);
        String search = productSearch == null || productSearch.isBlank() ? null : productSearch.trim();
        String zoneId = businessTimezone.zoneForVendor(vendorId).getId();

        List<Object> arguments = new ArrayList<>();
        arguments.add(zoneId);
        arguments.add(outletId);
        arguments.add(outletId);
        String where = "";
        if (search != null) {
            String pattern = "%" + search + "%";
            for (int i = 0; i < 5; i++) arguments.add(pattern);
            where = SEARCH_CLAUSE;
        }
        arguments.add(size);
        arguments.add(safeOffset);

        List<SuggestionRow> rows = jdbc.query(SUGGESTION_SQL + where + SUGGESTION_TAIL,
                (rs, rowNum) -> mapRow(rs), arguments.toArray());
        long total;
        if (search == null) {
            Long value = jdbc.queryForObject(COUNT_SQL, Long.class, outletId);
            total = value == null ? 0L : value;
        } else {
            String pattern = "%" + search + "%";
            Long value = jdbc.queryForObject(COUNT_SQL + SEARCH_CLAUSE, Long.class,
                    outletId, pattern, pattern, pattern, pattern, pattern);
            total = value == null ? 0L : value;
        }
        List<PriceSuggestionView> items = rows.stream()
                .map(row -> evaluate(row, margin, vendorId, outletId))
                .toList();
        return new PriceSuggestionPage(margin, items, total, safeOffset / size + 1, size,
                Instant.now().toString(), ENGINE_VERSION);
    }

    /** First page used by the assistant/preview so every surface shares one calculation. */
    public List<PriceSuggestionView> firstPage(long vendorId, long outletId, double marginTarget, String search) {
        return page(vendorId, outletId, marginTarget, 0, 80, search).items();
    }

    /**
     * Re-evaluates one product through the same query and policy, used to verify
     * a client's suggestionId before an interaction or outcome is recorded.
     * Returns null when the product is not an active product of this outlet.
     */
    public PriceSuggestionView suggestionForProduct(long vendorId, long outletId, long productId, double marginTarget) {
        double margin = normalizeMargin(marginTarget);
        String zoneId = businessTimezone.zoneForVendor(vendorId).getId();
        List<Object> arguments = new ArrayList<>();
        arguments.add(zoneId);
        arguments.add(outletId);
        arguments.add(outletId);
        arguments.add(productId);
        arguments.add(1);
        arguments.add(0);
        List<SuggestionRow> rows = jdbc.query(SUGGESTION_SQL + "  AND p.id = ?\n" + SUGGESTION_TAIL,
                (rs, rowNum) -> mapRow(rs), arguments.toArray());
        return rows.isEmpty() ? null : evaluate(rows.getFirst(), margin, vendorId, outletId);
    }

    public static double normalizeMargin(double marginTarget) {
        return marginTarget > 0 && marginTarget < 1 ? marginTarget : DEFAULT_MARGIN;
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget) {
        return evaluate(row, marginTarget, 0L, 0L);
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId) {
        PriceSuggestionPolicy.Evaluation evaluation = PriceSuggestionPolicy.evaluate(
                new PriceSuggestionPolicy.Input(row.type(), row.categoryName(), row.currentPrice(), row.cost(),
                        row.taxPercent(), row.onHand(), row.costSource()), marginTarget);
        boolean costsProvenance = "product_cost.landed_cost".equals(row.costSource());
        String vintage = row.vintage() == null || row.vintage().isBlank() ? null : row.vintage().trim();
        PriceSuggestionView withoutIdentity = new PriceSuggestionView(
                row.id(), row.name(), row.sku() == null ? "" : row.sku(), row.abv(), row.volumeMl(), vintage,
                "units", row.soldUnits(), row.onHand(), row.cost(), row.currentPrice(), evaluation.currentMargin(),
                evaluation.suggestedPrice(), evaluation.suggestedMargin(), evaluation.status(), evaluation.reason(),
                evaluation.reasonCodes(), evaluation.currentNetPrice(), evaluation.currentGst(),
                evaluation.suggestedNetPrice(), evaluation.suggestedGst(), row.currentPrice(),
                evaluation.suggestedPrice(), row.costSource(),
                costsProvenance ? row.costBasis() : null,
                costsProvenance ? row.costObservedAt() : null,
                costsProvenance ? row.costSampleUnits() : null,
                row.taxPercent(), row.type(), row.categoryName(), null, null);
        String inputsHash = PriceSuggestionIdentity.inputsHash(vendorId, outletId, marginTarget, withoutIdentity);
        return new PriceSuggestionView(
                withoutIdentity.id(), withoutIdentity.name(), withoutIdentity.sku(), withoutIdentity.abv(),
                withoutIdentity.volumeMl(), withoutIdentity.vintage(), withoutIdentity.unit(),
                withoutIdentity.soldUnits(), withoutIdentity.onHand(), withoutIdentity.cost(),
                withoutIdentity.currentPrice(), withoutIdentity.currentMargin(), withoutIdentity.suggestedPrice(),
                withoutIdentity.suggestedMargin(), withoutIdentity.status(), withoutIdentity.reason(),
                withoutIdentity.reasonCodes(), withoutIdentity.currentNetPrice(), withoutIdentity.currentGst(),
                withoutIdentity.suggestedNetPrice(), withoutIdentity.suggestedGst(),
                withoutIdentity.currentListPrice(), withoutIdentity.suggestedListPrice(),
                withoutIdentity.costSource(), withoutIdentity.costBasis(), withoutIdentity.costObservedAt(),
                withoutIdentity.costSampleUnits(), withoutIdentity.taxPercent(), withoutIdentity.type(),
                withoutIdentity.categoryName(), PriceSuggestionIdentity.suggestionId(inputsHash), inputsHash);
    }

    private static SuggestionRow mapRow(ResultSet rs) throws SQLException {
        Timestamp observedAt = rs.getTimestamp("cost_observed_at");
        String vintage = rs.getString("vintage");
        return new SuggestionRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("type"),
                rs.getString("category_name"),
                rs.getString("sku"),
                number(rs.getObject("abv")),
                rs.getObject("volume_ml") instanceof Number value ? value.intValue() : null,
                vintage == null || vintage.isBlank() ? null : vintage.trim(),
                number(rs.getObject("current_price")),
                number(rs.getObject("unit_cost")),
                rs.getString("resolved_cost_source"),
                rs.getString("cost_basis"),
                observedAt == null ? null : observedAt.toInstant().toString(),
                number(rs.getObject("cost_sample_units")),
                number(rs.getObject("tax_percent")),
                number(rs.getObject("on_hand")) == null ? 0d : number(rs.getObject("on_hand")),
                number(rs.getObject("sold_units")) == null ? 0d : number(rs.getObject("sold_units"))
        );
    }

    private static Double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    record SuggestionRow(long id, String name, String type, String categoryName, String sku,
                          Double abv, Integer volumeMl, String vintage, Double currentPrice,
                          Double cost, String costSource, String costBasis, String costObservedAt,
                          Double costSampleUnits, Double taxPercent, double onHand, double soldUnits) {
    }
}
