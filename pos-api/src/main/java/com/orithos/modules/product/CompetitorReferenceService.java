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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Aggregates verified competitor observations into a market reference and a bounded
 * recommendation per store price tier. Read-only: it never changes a price.
 */
@Service
public class CompetitorReferenceService {
    private final JdbcTemplate jdbc;
    private final CompetitorPriceMapper mapper;
    private final CompetitorPricingPolicy.Config config;
    private final int hotTier;
    private final int coreTier;
    private final int hotStaleDays;
    private final int coreStaleDays;
    private final int tailStaleDays;
    private static final long RANK_CACHE_TTL_NANOS = TimeUnit.SECONDS.toNanos(60);
    private static final int MAX_CACHED_OUTLETS = 256;
    /**
     * The sales-rank snapshot is independent of the requested product ids. Keep
     * the complete outlet ranking briefly so batch evaluations reuse one query.
     */
    private final Map<Long, CachedRanks> rankCache = new ConcurrentHashMap<>();

    public CompetitorReferenceService(
            JdbcTemplate jdbc,
            CompetitorPriceMapper mapper,
            @Value("${AI_COMPETITOR_TARGET_MARGIN:0.30}") double marginTarget,
            @Value("${AI_COMPETITOR_MIN_MARGIN:0.15}") double minMargin,
            @Value("${AI_COMPETITOR_DM_WEIGHT:0.40}") double dmWeight,
            @Value("${AI_COMPETITOR_OTHER_WEIGHT:0.20}") double otherWeight,
            @Value("${AI_COMPETITOR_STALE_DAYS:14}") int staleDays,
            @Value("${AI_COMPETITOR_MAX_CHANGE_PCT:0.10}") double maxChangePct,
            @Value("${app.competitor.tier.hot:40}") int hotTier,
            @Value("${app.competitor.tier.core:400}") int coreTier,
            @Value("${app.competitor.stale-days.hot:3}") int hotStaleDays,
            @Value("${app.competitor.stale-days.core:7}") int coreStaleDays,
            @Value("${app.competitor.stale-days.tail:14}") int tailStaleDays) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.config = new CompetitorPricingPolicy.Config(
                clamp(marginTarget, 0.05, 0.60), clamp(minMargin, 0, 0.50),
                clamp(dmWeight, 0, 1), clamp(otherWeight, 0, 1),
                Math.max(1, staleDays), clamp(maxChangePct, 0.01, 0.5), 0.25, 1.10);
        this.hotTier = Math.max(1, hotTier);
        this.coreTier = Math.max(this.hotTier, coreTier);
        this.hotStaleDays = Math.max(1, hotStaleDays);
        this.coreStaleDays = Math.max(this.hotStaleDays, coreStaleDays);
        this.tailStaleDays = Math.max(this.coreStaleDays, tailStaleDays);
    }

    public List<Map<String, Object>> forProducts(long vendorId, long outletId, List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        List<Long> ids = productIds.stream().filter(Objects::nonNull).distinct().toList();
        List<CompetitorPriceObservation> observations =
                mapper.verifiedForProducts(vendorId, outletId, ids, false);
        Products products = loadProducts(outletId, ids);
        Map<Long, List<CompetitorPriceObservation>> byProduct = new HashMap<>();
        for (CompetitorPriceObservation observation : observations) {
            byProduct.computeIfAbsent(observation.getProductId(), key -> new ArrayList<>()).add(observation);
        }
        long now = System.currentTimeMillis() / 1000L;
        Map<Long, String> tierRanks = tierRanks(outletId, ids);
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
                tiers.add(evaluateTier(product, tier, productObservations,
                        tierRanks.getOrDefault(productId, "T2"), now));
            }
            item.put("tiers", tiers);
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> evaluateTier(ProductRow product, PriceTier tier,
                                             List<CompetitorPriceObservation> observations,
                                             String tierName, long now) {
        // Local stores are the price constraint a walk-in customer sees; online shippers
        // are a nationwide benchmark and would drag the weighted reference down if mixed in.
        List<CompetitorPriceObservation> local = observations.stream()
                .filter(observation -> !isOnlineShip(observation))
                .toList();
        List<CompetitorPriceObservation> online = observations.stream()
                .filter(CompetitorReferenceService::isOnlineShip)
                .toList();

        List<CompetitorPriceObservation> volumeMatched = local.stream()
                .filter(o -> o.getVolumeMl() != null && o.getVolumeMl().equals(product.volumeMl()))
                .toList();
        boolean volumeApprox = volumeMatched.isEmpty();
        List<CompetitorPriceObservation> candidates = volumeApprox ? local : volumeMatched;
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
        int staleDays = switch (tierName) {
            case "T0" -> hotStaleDays;
            case "T1" -> coreStaleDays;
            default -> tailStaleDays;
        };
        CompetitorPricingPolicy.Decision decision = CompetitorPricingPolicy.evaluate(
                tier.quantity(), tier.price(), product.unitCost(), product.volumeMl(),
                sources, latestObservedAt, now, false, config.withStaleDays(staleDays));

        Double onlinePerLitre = onlinePerLitre(product, tier, online);
        Double onlineUnit = onlinePerLitre == null || product.volumeMl() <= 0
                ? null : onlinePerLitre * product.volumeMl() / 1000d;

        List<String> reasons = new ArrayList<>(decision.reasons());
        if (volumeApprox) reasons.add("VOLUME_APPROX");
        if (onlineUnit != null && tier.price() > 0 && onlineUnit < tier.price() * 0.85) {
            reasons.add("ONLINE_BELOW_OUR_PRICE_15PCT");
        }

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
        tierView.put("marketTier", tierName);
        tierView.put("staleAfterDays", staleDays);
        tierView.put("onlineBenchmarkPerLitre", round4OrNull(onlinePerLitre));
        tierView.put("onlineBenchmarkUnitPrice", round4OrNull(onlineUnit));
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
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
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

    /** Online shippers never enter the weighted reference; they are a benchmark only. */
    private static boolean isOnlineShip(CompetitorPriceObservation observation) {
        return "ONLINE_SHIP".equalsIgnoreCase(observation.getSourceClass());
    }

    /** Cheapest online offer at the same volume and pack tier, per litre. */
    private static Double onlinePerLitre(ProductRow product, PriceTier tier,
                                         List<CompetitorPriceObservation> online) {
        double best = Double.MAX_VALUE;
        for (CompetitorPriceObservation observation : online) {
            if (observation.getVolumeMl() == null || !observation.getVolumeMl().equals(product.volumeMl())) continue;
            if (!packMatches(observation.getPackSize(), tier.quantity())) continue;
            if (observation.getUnitPrice() == null || observation.getUnitPrice().signum() <= 0) continue;
            if (!"PER_LITRE".equalsIgnoreCase(observation.getUnitPriceBasis())) continue;
            double value = observation.getUnitPrice().doubleValue();
            if (value < best) best = value;
        }
        return best == Double.MAX_VALUE ? null : best;
    }

    /**
     * Sales-rank tier of each product, using the same definition as the collector's
     * watchlist so a product keeps one freshness window everywhere.
     */
    private Map<Long, String> tierRanks(long outletId, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        long now = System.nanoTime();
        CachedRanks cached = rankCache.get(outletId);
        if (cached == null || now - cached.loadedAtNanos() >= RANK_CACHE_TTL_NANOS) {
            cached = new CachedRanks(loadTierRanks(outletId), now);
            if (rankCache.size() >= MAX_CACHED_OUTLETS) rankCache.clear();
            rankCache.put(outletId, cached);
        }
        Map<Long, String> ranks = new HashMap<>();
        for (Long id : ids) {
            String tier = cached.ranks().get(id);
            if (tier != null) ranks.put(id, tier);
        }
        return ranks;
    }

    private Map<Long, String> loadTierRanks(long outletId) {
        Map<Long, String> ranks = new HashMap<>();
        String sql = """
                WITH sold AS (
                    SELECT si.product_id, SUM(si.quantity) AS units
                    FROM sale s
                    JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                      AND s.linked_sale_id IS NULL
                      AND COALESCE(s.business_date, s.local_sold_at::date) >= CURRENT_DATE - 28
                    GROUP BY si.product_id
                ), ranked AS (
                    SELECT p.id,
                           ROW_NUMBER() OVER (ORDER BY COALESCE(sold.units, 0) DESC, p.name, p.id) AS rn
                    FROM product p
                    LEFT JOIN sold ON sold.product_id = p.id
                    WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                      AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                          SELECT 1 FROM product catalogue_scope
                    WHERE catalogue_scope.outlet_id = p.outlet_id
                            AND catalogue_scope.deleted_at IS NULL
                            AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                )
                SELECT id, rn FROM ranked
                """;
        jdbc.query(sql, (RowCallbackHandler) rs -> {
            long rank = rs.getLong("rn");
            ranks.put(rs.getLong("id"), rank <= hotTier ? "T0" : rank <= coreTier ? "T1" : "T2");
        }, outletId, outletId);
        return ranks;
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

    private static Double round4OrNull(Double value) {
        return value == null ? null : round4(value);
    }

    private record ProductRow(long id, String name, int volumeMl, double unitCost, double gstFactor) {
    }

    private record PriceTier(double quantity, double price) {
    }

    private record Products(Map<Long, ProductRow> rows, Map<Long, List<PriceTier>> tiers) {
    }

    private record CachedRanks(Map<Long, String> ranks, long loadedAtNanos) {
    }
}
