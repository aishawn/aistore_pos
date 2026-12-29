package com.orithos.modules.ai.forecast;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rebuilds the exact causal v2 feature vector inside POS for the shadow runner.
 *
 * <p>No forecast or replenishment table is modified here. The feature code is
 * a direct port of the evaluated offline model's {@code features_v2.py}; a
 * mismatch in any window/decay would silently change a tree path, so the
 * regression fixture in the test suite is intentionally exact.</p>
 */
@Component
public class SkuDemandShadowFeatureBuilder {
    static final int FEATURE_COUNT = 44;

    private static final String DAILY_SQL = """
            SELECT si.product_id,
                   COALESCE(s.business_date, s.local_sold_at::date) AS business_date,
                   SUM(si.quantity) AS units
            FROM sale s
            JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
            JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
            WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
              AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
              AND si.product_id IS NOT NULL
              AND p.status = 'ACTIVE' AND p.track_inventory = 1 AND p.deleted_at IS NULL
              AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                  SELECT 1 FROM product catalogue_scope
                  WHERE catalogue_scope.outlet_id = p.outlet_id
                    AND catalogue_scope.deleted_at IS NULL
                    AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
              AND COALESCE(s.business_date, s.local_sold_at::date) <= ?
            GROUP BY 1, 2
            ORDER BY 2, 1
            """;

    private final JdbcTemplate jdbc;

    public SkuDemandShadowFeatureBuilder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param outletId store scope
     * @param originDate last completed store business day (all inputs are <= it)
     * @param horizonDays 7 or 28; changes baseline_total/daily and the v2 row layout contract
     * @param baselineTotals productId -> v8 P50 sum over the horizon from the same run
     */
    public List<FeatureRow> build(long outletId, LocalDate originDate, int horizonDays,
                                  Map<Long, Double> baselineTotals) {
        List<DailyUnits> rows = jdbc.query(DAILY_SQL,
                (rs, rowNum) -> new DailyUnits(rs.getLong("product_id"),
                        rs.getDate("business_date").toLocalDate(), rs.getDouble("units")),
                outletId, originDate);
        if (rows.isEmpty()) return List.of();
        LocalDate firstDate = rows.stream().map(DailyUnits::date).min(LocalDate::compareTo).orElseThrow();
        int days = Math.toIntExact(ChronoUnit.DAYS.between(firstDate, originDate) + 1);
        int originIndex = days - 1;
        Map<Long, double[]> unitsByProduct = new HashMap<>();
        Set<Long> positiveHistoryProducts = new HashSet<>();
        for (DailyUnits row : rows) {
            if (!baselineTotals.containsKey(row.productId())) continue;
            int index = Math.toIntExact(ChronoUnit.DAYS.between(firstDate, row.date()));
            if (index < 0 || index >= days) continue;
            double[] values = unitsByProduct.computeIfAbsent(row.productId(), ignored -> new double[days]);
            double value = Math.max(0d, row.units());
            values[index] = value; // one grouped row per product/day
            if (value > 0d) positiveHistoryProducts.add(row.productId());
        }

        boolean[] closed = new boolean[days];
        jdbc.query("""
                SELECT calendar_date FROM ai_forecast_trading_closure
                WHERE outlet_id = ? AND calendar_date <= ?
                """, rs -> {
            LocalDate date = rs.getDate(1).toLocalDate();
            if (!date.isBefore(firstDate)) {
                int index = (int) ChronoUnit.DAYS.between(firstDate, date);
                if (index >= 0 && index < days) closed[index] = true;
            }
        }, outletId, originDate);
        Map<Long, boolean[]> stockout = new HashMap<>();
        jdbc.query("""
                SELECT d.product_id, d.business_date
                FROM ai_forecast_stockout_day d
                JOIN ai_forecast_stockout_source_day s
                  ON s.outlet_id = d.outlet_id AND s.source = d.source AND s.business_date = d.business_date
                WHERE d.outlet_id = ? AND d.source = 'SHOPFRONT_INVENTORY_AT_DATE'
                  AND d.business_date <= ? AND s.complete = TRUE
                """, rs -> {
            long productId = rs.getLong(1);
            if (!positiveHistoryProducts.contains(productId)) return;
            LocalDate date = rs.getDate(2).toLocalDate();
            if (date.isBefore(firstDate)) return;
            int index = (int) ChronoUnit.DAYS.between(firstDate, date);
            if (index >= 0 && index < days) {
                stockout.computeIfAbsent(productId, ignored -> new boolean[days])[index] = true;
            }
        }, outletId, originDate);

        LocalDate day = originDate;
        int dayOfYear = day.getDayOfYear();
        double sinDoy = Math.sin(2d * Math.PI * dayOfYear / 365.25d);
        double cosDoy = Math.cos(2d * Math.PI * dayOfYear / 365.25d);
        double sin2Doy = Math.sin(4d * Math.PI * dayOfYear / 365.25d);
        double cos2Doy = Math.cos(4d * Math.PI * dayOfYear / 365.25d);
        List<FeatureRow> result = new ArrayList<>();
        for (long productId : positiveHistoryProducts) {
            double[] units = unitsByProduct.get(productId);
            boolean[] excluded = stockout.getOrDefault(productId, new boolean[days]);
            boolean[] valid = new boolean[days];
            for (int i = 0; i < days; i++) valid[i] = !closed[i] && !excluded[i];
            double[] features = features(units, valid, originIndex, horizonDays,
                    baselineTotals.get(productId), outletId, firstDate.getDayOfWeek().getValue() - 1,
                    sinDoy, cosDoy, sin2Doy, cos2Doy);
            if (features == null) continue;
            String segment = features[1] == 1d ? "fast_weekday"
                    : features[2] == 1d ? "intermittent_recency" : "regular_two_stage";
            result.add(new FeatureRow(productId, baselineTotals.get(productId), segment, features));
        }
        return result;
    }

    /** Returns null when the production v8 universe has no eligible recent demand. */
    static double[] features(double[] units, boolean[] valid, int originIndex, int horizonDays,
                             Double baselineTotal, long outletId,
                             int firstWeekdayMondayZero,
                             double sinDoy, double cosDoy, double sin2Doy, double cos2Doy) {
        if (units.length < 365 || originIndex < 364) return null;
        int n = originIndex + 1;
        double recentSum = 0d;
        int recentPositive = 0;
        int totalPositive = 0;
        int firstPositive = originIndex + 1;
        int lastPositive = -1;
        for (int i = 0; i <= originIndex; i++) {
            if (units[i] > 0d) {
                totalPositive++;
                if (firstPositive > originIndex) firstPositive = i;
                lastPositive = i;
                if (i >= originIndex - 55) recentPositive++;
            }
            if (i >= originIndex - 55) recentSum += units[i];
        }
        if (totalPositive < 2 || recentSum <= 0d) return null;
        double daily = recentSum / 56d;
        double occurrence = recentPositive / 56d;
        boolean best = daily >= 1d;
        boolean intermittent = !best && occurrence < 0.30d;
        double r90 = weighted(units, valid, originIndex, 56, 0.90d);
        double r364 = weighted(units, valid, originIndex, 365, 0.97d);
        double r364fast = weighted(units, valid, originIndex, 365, 0.90d);
        double[] means = new double[7];
        int[] windows = {7, 14, 28, 56, 91, 182, 365};
        for (int i = 0; i < windows.length; i++) means[i] = simpleMean(units, valid, originIndex, windows[i]);
        int[] nz = new int[5];
        int[] nzWindows = {7, 28, 56, 182, 365};
        for (int i = 0; i < nzWindows.length; i++) nz[i] = countPositive(units, valid, originIndex, nzWindows[i]);
        double nonzeroSum = 0d;
        double squares = 0d;
        int validCount = 0;
        for (int i = originIndex - 55; i <= originIndex; i++) {
            if (!valid[i]) continue;
            validCount++;
            squares += units[i] * units[i];
            if (units[i] > 0d) nonzeroSum += units[i];
        }
        double nonzeroMean56 = nz[2] > 0 ? nonzeroSum / nz[2] : 0d;
        double variance = validCount > 0 ? squares / validCount - r90 * r90 : 0d;
        double std56 = Math.sqrt(Math.max(0d, variance));
        // This mirrors features_v2.py's actual columns 29/30 (despite their old labels):
        // daysSinceLast, absolute last selling-day index, then tenure.
        int daysSinceLast = lastPositive >= 0 ? originIndex - lastPositive : 0;
        double lastPosVariable = daysSinceLast;
        int absoluteLast = lastPositive >= 0 ? lastPositive : 0;
        double weekdayRaw = weekdayAllHistoryMean(units, valid, originIndex, r90, firstWeekdayMondayZero);
        double[] f = new double[FEATURE_COUNT];
        f[0] = 1d;
        f[1] = best ? 1d : 0d;
        f[2] = intermittent ? 1d : 0d;
        f[3] = !best && !intermittent ? 1d : 0d;
        f[4] = baselineTotal;
        f[5] = baselineTotal / horizonDays;
        f[6] = r90;
        f[7] = r364;
        f[8] = r364fast;
        f[9] = Math.log1p(Math.max(0d, r90));
        System.arraycopy(means, 0, f, 10, means.length);
        f[17] = nz[0]; f[18] = nz[1]; f[19] = nz[2]; f[20] = nz[3]; f[21] = nz[4];
        f[22] = nz[0] / 7d; f[23] = nz[1] / 28d; f[24] = nz[2] / 56d;
        f[25] = nz[3] / 182d; f[26] = nz[4] / 365d;
        f[27] = nonzeroMean56;
        f[28] = std56;
        f[29] = lastPosVariable;
        f[30] = originIndex - lastPosVariable;
        f[31] = originIndex - firstPositive;
        f[32] = r90 / Math.max(r364, 1e-4d);
        f[33] = means[0] / Math.max(means[2], 1e-4d);
        f[34] = means[2] / Math.max(means[4], 1e-4d);
        f[35] = means[3] / Math.max(means[6], 1e-4d);
        f[36] = weekdayRaw;
        f[37] = weekdayRaw / Math.max(r90, 1e-4d);
        f[38] = baselineTotal / Math.max(weekdayRaw * horizonDays, 1e-4d);
        f[39] = outletId;
        f[40] = sinDoy; f[41] = cosDoy; f[42] = sin2Doy; f[43] = cos2Doy;
        return f;
    }

    private static double weighted(double[] units, boolean[] valid, int originIndex, int days, double weeklyDecay) {
        double sum = 0d, weightSum = 0d;
        int start = originIndex - days + 1;
        for (int i = start; i <= originIndex; i++) {
            if (!valid[i]) continue;
            double weight = Math.pow(weeklyDecay, (originIndex - i) / 7d);
            sum += units[i] * weight;
            weightSum += weight;
        }
        return weightSum > 0d ? sum / weightSum : 0d;
    }

    private static double simpleMean(double[] units, boolean[] valid, int originIndex, int days) {
        double sum = 0d; int count = 0;
        for (int i = originIndex - days + 1; i <= originIndex; i++) {
            if (valid[i]) { sum += units[i]; count++; }
        }
        return count > 0 ? sum / count : 0d;
    }

    private static int countPositive(double[] units, boolean[] valid, int originIndex, int days) {
        int count = 0;
        for (int i = originIndex - days + 1; i <= originIndex; i++) {
            if (valid[i] && units[i] > 0d) count++;
        }
        return count;
    }

    /** Mean of the seven weekday EW values; equals the mean of the next 7/28 weekdays. */
    static double weekdayAllHistoryMean(double[] units, boolean[] valid, int originIndex,
                                         double fallback, int firstWeekdayMondayZero) {
        double[] values = new double[7];
        for (int i = 0; i < 7; i++) values[i] = fallback;
        for (int weekday = 0; weekday < 7; weekday++) {
            double numerator = 0d, denominator = 0d;
            for (int i = 0; i <= originIndex; i++) {
                if (!valid[i]) continue;
                if ((firstWeekdayMondayZero + i) % 7 != weekday) continue;
                double weight = Math.pow(0.90d, (originIndex - i) / 7d);
                numerator += units[i] * weight;
                denominator += weight;
            }
            if (denominator > 0d) values[weekday] = numerator / denominator;
        }
        double total = 0d;
        for (double value : values) total += value;
        return total / 7d;
    }

    public record FeatureRow(long productId, double baselineP50Total, String segment, double[] features) { }
    private record DailyUnits(long productId, LocalDate date, double units) { }
}
