package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Estimates lost sales from verified stockout days without inventing demand.
 *
 * <p>The baseline is the average units sold on observed days with positive stock.
 * Lost units on stockout days are the baseline demand beyond units actually sold.
 * Revenue uses the average net unit revenue from the same observed sales window.
 */
@Service
public class StockoutLossService {
    static final String SOURCE = "SHOPFRONT_INVENTORY_AT_DATE";
    private static final int MIN_AVAILABLE_DAYS = 7;
    private static final int MAX_ITEMS = 100;
    private static final int MAX_LOOKBACK_DAYS = 90;
    private static final int MAX_BASELINE_DAYS = 180;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;

    public StockoutLossService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
    }

    public StockoutLossView estimate(TenantContext tenant, int lookbackDays, int baselineDays) {
        long outletId = tenant.requireOutletId();
        int lookback = Math.max(1, Math.min(lookbackDays, MAX_LOOKBACK_DAYS));
        int baseline = Math.max(lookback, Math.min(baselineDays, MAX_BASELINE_DAYS));
        LocalDate today = businessTimezone.today(tenant.vendorId());
        LocalDate lossEnd = today.minusDays(1);
        LocalDate lossStart = today.minusDays(lookback);
        LocalDate baselineStart = today.minusDays(baseline);

        List<LossRow> rows = jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    WITH bounds AS (
                        SELECT ?::date AS baseline_start, ?::date AS loss_start, ?::date AS end_date
                    ), sales AS (
                        SELECT si.product_id,
                               COALESCE(s.business_date, s.local_sold_at::date) AS sale_day,
                               SUM(si.quantity)::double precision AS units,
                               SUM(si.total_price - COALESCE(si.tax, 0))::double precision AS net_revenue
                        FROM sale s
                        JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                        CROSS JOIN bounds b
                        WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                          AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                          AND COALESCE(s.business_date, s.local_sold_at::date)
                              BETWEEN b.baseline_start AND b.end_date
                        GROUP BY 1, 2
                    ), observations AS (
                        SELECT h.product_id, h.business_date AS day, h.quantity
                        FROM shopfront_inventory_history h
                        CROSS JOIN bounds b
                        WHERE h.outlet_id = ? AND h.source = ?
                          AND h.business_date BETWEEN b.baseline_start AND b.end_date
                          AND NOT EXISTS (
                              SELECT 1 FROM ai_forecast_trading_closure c
                              WHERE c.outlet_id = h.outlet_id AND c.calendar_date = h.business_date
                          )
                    ), baseline AS (
                        SELECT o.product_id,
                               COUNT(*) FILTER (WHERE o.quantity > 0) AS available_days,
                               COALESCE(SUM(COALESCE(s.units, 0)) FILTER (WHERE o.quantity > 0), 0)::double precision
                                   AS available_units
                        FROM observations o
                        LEFT JOIN sales s ON s.product_id = o.product_id AND s.sale_day = o.day
                        GROUP BY o.product_id
                    ), loss AS (
                        SELECT st.product_id,
                               COUNT(*) AS stockout_days,
                               COALESCE(SUM(COALESCE(s.units, 0)), 0)::double precision
                                   AS units_sold_on_stockout_days
                        FROM ai_forecast_stockout_day st
                        CROSS JOIN bounds b
                        JOIN ai_forecast_stockout_source_day sd
                          ON sd.outlet_id = st.outlet_id AND sd.source = st.source
                         AND sd.business_date = st.business_date AND sd.complete = TRUE
                        JOIN shopfront_inventory_history h
                          ON h.outlet_id = st.outlet_id AND h.source = st.source
                         AND h.product_id = st.product_id AND h.business_date = st.business_date
                        LEFT JOIN sales s ON s.product_id = st.product_id AND s.sale_day = st.business_date
                        WHERE st.outlet_id = ? AND st.source = ?
                          AND h.quantity = 0
                          AND st.business_date BETWEEN b.loss_start AND b.end_date
                          AND NOT EXISTS (
                              SELECT 1 FROM ai_forecast_trading_closure c
                              WHERE c.outlet_id = st.outlet_id AND c.calendar_date = st.business_date
                          )
                        GROUP BY st.product_id
                    ), prices AS (
                        SELECT product_id,
                               SUM(net_revenue) / NULLIF(SUM(units), 0) AS net_unit_price
                        FROM sales
                        GROUP BY product_id
                    )
                    SELECT p.id AS product_id, p.name,
                           b.available_days, b.available_units,
                           l.stockout_days, l.units_sold_on_stockout_days,
                           CASE WHEN b.available_days > 0
                                THEN b.available_units / b.available_days ELSE 0 END AS baseline_daily_units,
                           COALESCE(pr.net_unit_price, pp.price / 1.1, 0) AS net_unit_price
                    FROM loss l
                    JOIN product p ON p.id = l.product_id AND p.outlet_id = ?
                    JOIN outlet o ON o.id = p.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                    LEFT JOIN baseline b ON b.product_id = p.id
                    LEFT JOIN prices pr ON pr.product_id = p.id
                    LEFT JOIN LATERAL (
                        SELECT MIN(pp.price) AS price
                        FROM product_price pp
                        WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id
                    ) pp ON TRUE
                    WHERE b.available_days >= ?
                      AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                          SELECT 1 FROM product catalogue_scope
                          WHERE catalogue_scope.outlet_id = p.outlet_id
                            AND catalogue_scope.deleted_at IS NULL
                            AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                    ORDER BY p.name, p.id
                    """);
            statement.setObject(1, Date.valueOf(baselineStart));
            statement.setObject(2, Date.valueOf(lossStart));
            statement.setObject(3, Date.valueOf(lossEnd));
            statement.setLong(4, outletId);
            statement.setLong(5, outletId);
            statement.setString(6, SOURCE);
            statement.setLong(7, outletId);
            statement.setString(8, SOURCE);
            statement.setLong(9, outletId);
            statement.setLong(10, tenant.vendorId());
            statement.setInt(11, MIN_AVAILABLE_DAYS);
            return statement;
        }, (rs, rowNum) -> new LossRow(
                rs.getLong("product_id"),
                rs.getString("name"),
                rs.getInt("available_days"),
                rs.getDouble("baseline_daily_units"),
                rs.getInt("stockout_days"),
                rs.getDouble("units_sold_on_stockout_days"),
                rs.getDouble("net_unit_price")));

        List<StockoutLossView.Item> items = new ArrayList<>();
        double totalUnits = 0d;
        double totalRevenue = 0d;
        for (LossRow row : rows) {
            double lostUnits = Math.max(0d,
                    row.baselineDailyUnits() * row.stockoutDays() - row.unitsSoldOnStockoutDays());
            if (lostUnits <= 0d) continue;
            double price = Math.max(0d, row.netUnitPrice());
            double lostRevenue = lostUnits * price;
            totalUnits += lostUnits;
            totalRevenue += lostRevenue;
            items.add(new StockoutLossView.Item(
                    row.productId(), row.name(), row.availableDays(), row.stockoutDays(),
                    round(row.baselineDailyUnits(), 4), round(row.unitsSoldOnStockoutDays(), 4),
                    round(lostUnits, 4), round(lostRevenue, 2), round(price, 4)));
        }
        items.sort(Comparator
                .comparingDouble(StockoutLossView.Item::estimatedLostRevenueExGst).reversed()
                .thenComparing(Comparator.comparingDouble(StockoutLossView.Item::estimatedLostUnits).reversed())
                .thenComparing(StockoutLossView.Item::name)
                .thenComparingLong(StockoutLossView.Item::productId));
        int productCount = items.size();
        if (items.size() > MAX_ITEMS) items = new ArrayList<>(items.subList(0, MAX_ITEMS));
        return new StockoutLossView("READ_ONLY", SOURCE, lookback, baseline, lossStart, lossEnd,
                round(totalUnits, 3), round(totalRevenue, 2), productCount, List.copyOf(items));
    }

    private static double round(double value, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }

    private record LossRow(long productId, String name, int availableDays, double baselineDailyUnits,
                           int stockoutDays, double unitsSoldOnStockoutDays, double netUnitPrice) { }
}
