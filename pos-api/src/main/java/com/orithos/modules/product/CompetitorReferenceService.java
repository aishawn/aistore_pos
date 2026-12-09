package com.orithos.modules.product;

import com.orithos.modules.product.mapper.CompetitorPriceMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregates verified competitor observations into a market reference and a bounded
 * recommendation per store price tier. Read-only: it never changes a price.
 */
@Service
public class CompetitorReferenceService {
    private final JdbcTemplate jdbc;
    private final CompetitorPriceMapper mapper;
    private final CompetitorPricingPolicy.Config config;

    public CompetitorReferenceService(
            JdbcTemplate jdbc,
            CompetitorPriceMapper mapper,
            @Value("${AI_COMPETITOR_TARGET_MARGIN:0.30}") double marginTarget,
            @Value("${AI_COMPETITOR_MIN_MARGIN:0.15}") double minMargin,
            @Value("${AI_COMPETITOR_DM_WEIGHT:0.40}") double dmWeight,
            @Value("${AI_COMPETITOR_OTHER_WEIGHT:0.20}") double otherWeight,
            @Value("${AI_COMPETITOR_STALE_DAYS:14}") int staleDays,
            @Value("${AI_COMPETITOR_MAX_CHANGE_PCT:0.10}") double maxChangePct) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.config = new CompetitorPricingPolicy.Config(
                clamp(marginTarget, 0.05, 0.60), clamp(minMargin, 0, 0.50),
                clamp(dmWeight, 0, 1), clamp(otherWeight, 0, 1),
                Math.max(1, staleDays), clamp(maxChangePct, 0.01, 0.5), 0.25, 1.10);
    }

    public List<Map<String, Object>> forProducts(long vendorId, long outletId, List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        List<Long> ids = productIds.stream().filter(Objects::nonNull).distinct().limit(100).toList();
        List<CompetitorPriceObservation> observations =
                mapper.verifiedForProducts(vendorId, outletId, ids, false);
        Products products = loadProducts(outletId, ids);
        Map<Long, List<CompetitorPriceObservation>> byProduct = new HashMap<>();
        for (CompetitorPriceObservation observation : observations) {
            byProduct.computeIfAbsent(observation.getProductId(), key -> new ArrayList<>()).add(observation);
        }
        long now = System.currentTimeMillis() / 1000L;
        List<Map<String, Object>> result = new ArrayList<>();
        for (Long productId : ids) {
            ProductRow product = products.rows().get(productId);
            if (product == null) continue;
            List<CompetitorPriceObservation> productObservations =
                    byProduct.getOrDefault(productId, List.of());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("productId", productId);
            item.put("name", product.name());
            item.put("volumeMl", product.volumeMl());
            item.put("unitCost", product.unitCost());
            item.put("gstFactor", product.gstFactor());
            item.put("latestObservedAt", latest(productObservations));
            item.put("observationCount", productObservations.size());
            List<Map<String, Object>> tiers = new ArrayList<>();
            for (PriceTier tier : products.tiers().getOrDefault(productId, List.of())) {
                tiers.add(evaluateTier(product, tier, productObservations, now));
            }
            item.put("tiers", tiers);
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> evaluateTier(ProductRow product, PriceTier tier,
                                             List<CompetitorPriceObservation> observations, long now) {
        List<CompetitorPriceObservation> volumeMatched = observations.stream()
                .filter(o -> o.getVolumeMl() != null && o.getVolumeMl().equals(product.volumeMl()))
                .toList();
        boolean volumeApprox = volumeMatched.isEmpty();
        List<CompetitorPriceObservation> candidates = volumeApprox ? observations : volumeMatched;
        List<CompetitorPriceObservation> tierMatched = candidates.stream()
                .filter(o -> packMatches(o.getPackSize(), tier.quantity()))
                .toList();

        Map<String, CompetitorPriceObservation> latestPerSource = new LinkedHashMap<>();
        for (CompetitorPriceObservation observation : tierMatched) {
            if (observation.getUnitPrice() == null || observation.getUnitPrice().signum() <= 0) continue;
            if (!"PER_LITRE".equalsIgnoreCase(observation.getUnitPriceBasis())) continue;
            String key = observation.getSourceKey();
            if (key == null || key.isBlank()) key = "source-" + observation.getSourceId();
            CompetitorPriceObservation current = latestPerSource.get(key);
            if (current == null
                    || observation.getObservedAt().isAfter(current.getObservedAt())
                    || (observation.getObservedAt().isEqual(current.getObservedAt())
                        && observation.getUnitPrice().compareTo(current.getUnitPrice()) < 0)) {
                latestPerSource.put(key, observation);
            }
        }

        List<CompetitorPricingPolicy.SourcePrice> sources = latestPerSource.entrySet().stream()
                .map(entry -> new CompetitorPricingPolicy.SourcePrice(
                        entry.getKey(), entry.getValue().getUnitPrice().doubleValue(),
                        entry.getValue().getPackSize()))
                .toList();
        long latestObservedAt = candidateLatest(tierMatched.isEmpty() ? candidates : tierMatched);
        CompetitorPricingPolicy.Decision decision = CompetitorPricingPolicy.evaluate(
                tier.quantity(), tier.price(), product.unitCost(), product.volumeMl(),
                sources, latestObservedAt, now, false, config);

        List<String> reasons = new ArrayList<>(decision.reasons());
        if (volumeApprox) reasons.add("VOLUME_APPROX");
        Map<String, Object> tierView = new LinkedHashMap<>();
        tierView.put("quantity", tier.quantity());
        tierView.put("ourUnitPrice", tier.price());
        tierView.put("packPrice", round2(tier.price() * tier.quantity()));
        tierView.put("status", decision.status());
        tierView.put("action", decision.action());
        tierView.put("suggestedUnitPrice", decision.suggestedUnitPrice());
        tierView.put("gapPct", Double.isNaN(decision.gapPct()) ? null : round4(decision.gapPct()));
        tierView.put("referenceUnitPrice", round4(decision.referenceUnitPrice()));
        tierView.put("referencePerLitre", round4(decision.referencePerLitre()));
        tierView.put("sourceCount", decision.sourceCount());
        tierView.put("reasons", reasons);
        tierView.put("sources", latestPerSource.entrySet().stream().map(entry -> {
            CompetitorPriceObservation observation = entry.getValue();
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("sourceKey", entry.getKey());
            source.put("competitor", observation.getCompetitor());
            source.put("competitorProductName", observation.getCompetitorProductName());
            source.put("packSize", observation.getPackSize());
            source.put("packPrice", observation.getObservedPrice());
            source.put("perLitre", observation.getUnitPrice());
            source.put("observedAt", observation.getObservedAt());
            source.put("sourceUrl", observation.getSourceUrl());
            source.put("isDanMurphys", CompetitorPricingPolicy.isDanMurphys(entry.getKey()));
            return source;
        }).toList());
        return tierView;
    }

    private Products loadProducts(long outletId, List<Long> ids) {
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        String productSql = """
                SELECT p.id, p.name, p.volume_ml,
                       COALESCE(pc.landed_cost, pc.average_cost, pc.cost, p.cost) AS unit_cost,
                       tr.amount AS tax_percent
                FROM product p
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                LEFT JOIN tax_rate tr ON tr.id = p.tax_rate_id AND tr.outlet_id = p.outlet_id
                     AND tr.deleted_at IS NULL
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.id IN (%s)
                """.formatted(placeholders);
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(ids);
        Map<Long, ProductRow> rows = new HashMap<>();
        jdbc.query(productSql, (RowCallbackHandler) rs -> {
            long id = rs.getLong("id");
            double cost = rs.getObject("unit_cost") == null ? 0 : rs.getDouble("unit_cost");
            double tax = rs.getObject("tax_percent") == null ? 10 : rs.getDouble("tax_percent");
            rows.put(id, new ProductRow(id, rs.getString("name"), rs.getInt("volume_ml"), cost, 1 + tax / 100d));
        }, args.toArray());

        String tierSql = """
                SELECT product_id, quantity, price FROM product_price
                WHERE outlet_id = ? AND product_id IN (%s)
                ORDER BY product_id, quantity
                """.formatted(placeholders);
        Map<Long, List<PriceTier>> tiers = new HashMap<>();
        jdbc.query(tierSql, (RowCallbackHandler) rs -> {
            long productId = rs.getLong("product_id");
            tiers.computeIfAbsent(productId, key -> new ArrayList<>())
                    .add(new PriceTier(rs.getDouble("quantity"), rs.getDouble("price")));
        }, args.toArray());
        return new Products(rows, tiers);
    }

    private static boolean packMatches(Integer packSize, double quantity) {
        if (packSize == null || packSize <= 0) return false;
        if (quantity <= 1.01) return packSize == 1;
        double ratio = packSize / quantity;
        return ratio >= 0.75 && ratio <= 1.25;
    }

    private static long candidateLatest(List<CompetitorPriceObservation> observations) {
        LocalDateTime latest = null;
        for (CompetitorPriceObservation observation : observations) {
            if (observation.getObservedAt() == null) continue;
            if (latest == null || observation.getObservedAt().isAfter(latest)) latest = observation.getObservedAt();
        }
        return latest == null ? 0 : latest.toInstant(ZoneOffset.UTC).getEpochSecond();
    }

    private static LocalDateTime latest(List<CompetitorPriceObservation> observations) {
        return observations.stream().map(CompetitorPriceObservation::getObservedAt)
                .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round2(double value) {
        return Math.round(value * 100d) / 100d;
    }

    private static double round4(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private record ProductRow(long id, String name, int volumeMl, double unitCost, double gstFactor) {
    }

    private record PriceTier(double quantity, double price) {
    }

    private record Products(Map<Long, ProductRow> rows, Map<Long, List<PriceTier>> tiers) {
    }
}
