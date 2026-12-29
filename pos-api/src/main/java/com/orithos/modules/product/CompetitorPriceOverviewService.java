package com.orithos.modules.product;

import com.orithos.common.BusinessTimezoneService;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only store view of collected competitor prices.
 *
 * <p>One row per product in the daily watchlist (28-day sales order) plus any product
 * that already has an observation in the window. Every quote is returned with its pack
 * size and review state; the comparison column only pairs packs at the store's own case
 * tier so a single-can price is never compared with a carton price.</p>
 */
@Service
public class CompetitorPriceOverviewService {
    private static final int MAX_PRODUCTS = 200;
    private static final int MAX_RUNS = 30;
    private static final int SALES_WINDOW_DAYS = 28;
    private static final double PACK_TOLERANCE_LOW = 0.75;
    private static final double PACK_TOLERANCE_HIGH = 1.25;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezones;
    private final CompetitorReferenceService references;

    public CompetitorPriceOverviewService(JdbcTemplate jdbc, BusinessTimezoneService timezones,
                                          CompetitorReferenceService references) {
        this.jdbc = jdbc;
        this.timezones = timezones;
        this.references = references;
    }

    public Overview overview(long vendorId, long outletId, int topN, int days, boolean includePending) {
        int limit = Math.max(1, Math.min(topN, MAX_PRODUCTS));
        int windowDays = Math.max(1, Math.min(days, 90));
        ZoneId zone = timezones.zoneForVendor(vendorId);

        List<ProductRow> products = loadProducts(vendorId, outletId, zone, limit, windowDays);
        List<Long> productIds = products.stream().map(ProductRow::productId).toList();
        Map<Long, List<Tier>> tiers = loadTiers(outletId, productIds);
        List<Quote> quotes = loadQuotes(vendorId, outletId, productIds, windowDays, includePending);
        Map<Long, List<Quote>> quotesByProduct = new LinkedHashMap<>();
        for (Quote quote : quotes) {
            quotesByProduct.computeIfAbsent(quote.productId(), key -> new ArrayList<>()).add(quote);
        }
        Map<Long, List<Map<String, Object>>> referenceByProduct = new LinkedHashMap<>();
        for (Map<String, Object> row : references.forProducts(vendorId, outletId, productIds)) {
            Object id = row.get("productId");
            Object tierRows = row.get("tiers");
            if (id instanceof Number number && tierRows instanceof List<?> list) {
                List<Map<String, Object>> tierViews = new ArrayList<>();
                for (Object tier : list) {
                    if (tier instanceof Map<?, ?> map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> typed = (Map<String, Object>) map;
                        tierViews.add(typed);
                    }
                }
                referenceByProduct.computeIfAbsent(number.longValue(), key -> new ArrayList<>()).addAll(tierViews);
            }
        }

        long now = Instant.now().getEpochSecond();
        List<ItemView> items = new ArrayList<>();
        int pendingQuotes = 0;
        int verifiedQuotes = 0;
        int dmBelowCost = 0;
        String lastObservedAt = null;
        for (ProductRow product : products) {
            List<Quote> productQuotes = quotesByProduct.getOrDefault(product.productId(), List.of());
            List<Tier> productTiers = tiers.getOrDefault(product.productId(), List.of());
            Comparison comparison = compare(product, productTiers, productQuotes);
            for (Quote quote : productQuotes) {
                if ("PENDING_REVIEW".equals(quote.reviewStatus())) pendingQuotes++;
                if ("VERIFIED".equals(quote.reviewStatus())) verifiedQuotes++;
                if (lastObservedAt == null || quote.observedAt().compareTo(lastObservedAt) > 0) {
                    lastObservedAt = quote.observedAt();
                }
            }
            if (comparison.dmBelowCost()) dmBelowCost++;
            items.add(new ItemView(
                    product.productId(), product.name(), product.volumeMl(), product.abv(), product.vintage(),
                    product.caseQuantity(), product.units28d(), product.unitCost(), productTiers, comparison,
                    productQuotes, referenceByProduct.getOrDefault(product.productId(), List.of())));
        }

        List<SourceView> sources = loadSources(vendorId, outletId, windowDays);
        int sourcesReporting = (int) sources.stream()
                .filter(source -> source.lastObservedAt() != null).count();
        Summary summary = new Summary(
                items.size(),
                (int) items.stream().filter(item -> !item.quotes().isEmpty()).count(),
                quotes.size(), verifiedQuotes, pendingQuotes, sourcesReporting, pendingQuotes, dmBelowCost,
                lastObservedAt);
        return new Overview(Instant.now().toString(), vendorId, outletId, zone.getId(), windowDays, limit,
                summary, sources, loadRuns(vendorId, outletId), items, now);
    }

    private List<ProductRow> loadProducts(long vendorId, long outletId, ZoneId zone, int limit, int windowDays) {
        String sql = """
                WITH sold AS (
                    SELECT si.product_id, SUM(si.quantity) AS units
                    FROM sale s
                    JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                      AND s.linked_sale_id IS NULL
                      AND COALESCE(s.business_date, s.local_sold_at::date)
                          >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                    GROUP BY si.product_id
                ), observed AS (
                    SELECT DISTINCT o.product_id
                    FROM competitor_price_observation o
                    WHERE o.vendor_id = ? AND o.outlet_id = ?
                      AND o.observed_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - make_interval(days => ?)
                ), ids AS (
                    (SELECT product_id FROM sold ORDER BY units DESC, product_id LIMIT ?)
                    UNION
                    SELECT product_id FROM observed
                )
                SELECT p.id, p.name, p.volume_ml, p.abv, p.vintage, p.case_quantity,
                       COALESCE(sold.units, 0) AS units,
                       COALESCE(pc.landed_cost, pc.average_cost, pc.cost, p.cost) AS unit_cost
                FROM product p
                JOIN ids ON ids.product_id = p.id
                LEFT JOIN sold ON sold.product_id = p.id
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                ORDER BY units DESC, p.name, p.id
                LIMIT ?
                """;
        return jdbc.query(sql, (rs, rowNum) -> new ProductRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getObject("volume_ml") == null ? null : rs.getInt("volume_ml"),
                rs.getObject("abv") == null ? null : rs.getDouble("abv"),
                rs.getString("vintage"),
                rs.getDouble("case_quantity"),
                rs.getDouble("units"),
                rs.getObject("unit_cost") == null ? null : rs.getDouble("unit_cost")),
                outletId, zone.getId(), SALES_WINDOW_DAYS, vendorId, outletId, windowDays, limit, outletId,
                MAX_PRODUCTS);
    }

    private Map<Long, List<Tier>> loadTiers(long outletId, List<Long> productIds) {
        if (productIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(productIds.size(), "?"));
        String sql = "SELECT product_id, quantity, price FROM product_price "
                + "WHERE outlet_id = ? AND product_id IN (" + placeholders + ") "
                + "ORDER BY product_id, quantity, id";
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(productIds);
        Map<Long, LinkedHashMap<Double, Tier>> byProduct = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            long productId = rs.getLong("product_id");
            double quantity = rs.getDouble("quantity");
            double price = rs.getDouble("price");
            if (quantity <= 0 || price <= 0) return;
            byProduct.computeIfAbsent(productId, key -> new LinkedHashMap<>())
                    .putIfAbsent(round4(quantity), new Tier(quantity, price, round4(price * quantity)));
        }, args.toArray());
        Map<Long, List<Tier>> result = new LinkedHashMap<>();
        byProduct.forEach((productId, tiers) -> result.put(productId, new ArrayList<>(tiers.values())));
        return result;
    }

    private List<Quote> loadQuotes(long vendorId, long outletId, List<Long> productIds, int windowDays,
                                   boolean includePending) {
        if (productIds.isEmpty()) return List.of();
        String placeholders = String.join(",", Collections.nCopies(productIds.size(), "?"));
        String sql = """
                SELECT o.id, o.product_id, o.source_id, s.source_key, s.name AS source_name, s.source_type,
                       o.competitor_product_name, o.barcode, o.volume_ml, o.pack_size,
                       o.price_type, o.price_tax_basis, o.observed_price, o.member_price,
                       o.unit_price, o.unit_price_basis, o.observed_at, o.review_status,
                       o.match_method, o.match_confidence, o.source_url, o.evidence_url,
                       o.postcode, o.fulfillment, o.run_id
                FROM competitor_price_observation o
                JOIN competitor_price_source s ON s.id = o.source_id
                WHERE o.vendor_id = ? AND o.outlet_id = ?
                  AND o.product_id IN (%s)
                  AND o.observed_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - make_interval(days => ?)
                  AND (o.review_status = 'VERIFIED' OR (? = TRUE AND o.review_status = 'PENDING_REVIEW'))
                ORDER BY o.product_id, s.name, o.pack_size, o.observed_at DESC, o.id DESC
                """.formatted(placeholders);
        List<Object> args = new ArrayList<>();
        args.add(vendorId);
        args.add(outletId);
        args.addAll(productIds);
        args.add(windowDays);
        args.add(includePending);
        return jdbc.query(sql, (rs, rowNum) -> {
            Integer volumeMl = rs.getObject("volume_ml") == null ? null : rs.getInt("volume_ml");
            int packSize = rs.getInt("pack_size");
            BigDecimal observedPrice = rs.getBigDecimal("observed_price");
            BigDecimal unitPrice = rs.getBigDecimal("unit_price");
            String basis = rs.getString("unit_price_basis");
            Double perLitre = null;
            if ("PER_LITRE".equalsIgnoreCase(basis) && unitPrice != null) {
                perLitre = unitPrice.doubleValue();
            } else if (volumeMl != null && volumeMl > 0) {
                perLitre = observedPrice.doubleValue() * 1000d / (volumeMl * packSize);
            }
            return new Quote(
                    rs.getLong("id"),
                    rs.getLong("product_id"),
                    rs.getLong("source_id"),
                    rs.getString("source_key"),
                    rs.getString("source_name"),
                    rs.getString("source_type"),
                    rs.getString("competitor_product_name"),
                    rs.getString("barcode"),
                    volumeMl,
                    packSize,
                    rs.getString("price_type"),
                    observedPrice.doubleValue(),
                    rs.getObject("member_price") == null ? null : rs.getBigDecimal("member_price").doubleValue(),
                    unitPrice == null ? null : unitPrice.doubleValue(),
                    basis,
                    perLitre == null ? null : round4(perLitre),
                    instant(rs.getObject("observed_at", LocalDateTime.class)),
                    rs.getString("review_status"),
                    rs.getString("match_method"),
                    rs.getObject("match_confidence") == null ? null : rs.getDouble("match_confidence"),
                    rs.getString("source_url"),
                    rs.getString("evidence_url"),
                    rs.getString("postcode"),
                    rs.getString("fulfillment"),
                    rs.getObject("run_id") == null ? null : rs.getLong("run_id"),
                    rs.getString("price_tax_basis"));
        }, args.toArray());
    }

    private List<SourceView> loadSources(long vendorId, long outletId, int windowDays) {
        String sql = """
                SELECT s.id, s.source_key, s.name, s.source_type, s.base_url,
                       COALESCE(vp.access_mode, 'UNREVIEWED') AS access_mode,
                       COALESCE(c.enabled, 0) AS enabled, c.postcode, c.fulfillment,
                       COALESCE(c.refresh_days, 7) AS refresh_days,
                       COALESCE(oc.total, 0) AS observation_count,
                       COALESCE(oc.verified, 0) AS verified_count,
                       COALESCE(oc.pending, 0) AS pending_count,
                       oc.last_observed_at,
                       lr.run_date, lr.status AS last_run_status,
                       COALESCE(lr.observations_inserted, 0) AS last_run_inserted,
                       lr.error_code
                FROM competitor_price_source s
                LEFT JOIN vendor_competitor_source_permission vp
                  ON vp.source_id = s.id AND vp.vendor_id = ?
                LEFT JOIN outlet_competitor_source c
                  ON c.source_id = s.id AND c.vendor_id = ? AND c.outlet_id = ?
                LEFT JOIN LATERAL (
                    SELECT count(*) FILTER (WHERE o.review_status IN ('VERIFIED', 'PENDING_REVIEW')) AS total,
                           count(*) FILTER (WHERE o.review_status = 'VERIFIED') AS verified,
                           count(*) FILTER (WHERE o.review_status = 'PENDING_REVIEW') AS pending,
                           max(o.observed_at) AS last_observed_at
                    FROM competitor_price_observation o
                    WHERE o.vendor_id = ? AND o.outlet_id = ? AND o.source_id = s.id
                      AND o.observed_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') - make_interval(days => ?)
                ) oc ON TRUE
                LEFT JOIN LATERAL (
                    SELECT r.run_date, r.status, r.observations_inserted, r.error_code
                    FROM competitor_price_run r
                    WHERE r.vendor_id = ? AND r.outlet_id = ? AND r.source_id = s.id
                    ORDER BY r.run_date DESC, r.id DESC
                    LIMIT 1
                ) lr ON TRUE
                WHERE s.enabled = 1 AND (s.vendor_id IS NULL OR s.vendor_id = ?)
                ORDER BY s.name
                """;
        return jdbc.query(sql, (rs, rowNum) -> new SourceView(
                rs.getLong("id"),
                rs.getString("source_key"),
                rs.getString("name"),
                rs.getString("source_type"),
                rs.getString("base_url"),
                rs.getString("access_mode"),
                rs.getInt("enabled") == 1,
                rs.getString("postcode"),
                rs.getString("fulfillment"),
                rs.getInt("refresh_days"),
                rs.getInt("observation_count"),
                rs.getInt("verified_count"),
                rs.getInt("pending_count"),
                instant(rs.getObject("last_observed_at", LocalDateTime.class)),
                rs.getObject("run_date", LocalDate.class) == null ? null
                        : rs.getObject("run_date", LocalDate.class).toString(),
                rs.getString("last_run_status"),
                rs.getInt("last_run_inserted"),
                rs.getString("error_code")),
                vendorId, vendorId, outletId, vendorId, outletId, windowDays, vendorId, outletId, vendorId);
    }

    private List<RunView> loadRuns(long vendorId, long outletId) {
        String sql = """
                SELECT r.id, r.source_id, s.source_key, s.name AS source_name, r.run_date,
                       r.started_at, r.finished_at, r.status, r.products_targeted,
                       r.observations_inserted, r.observations_skipped, r.error_code,
                       r.notes, r.egress_ip
                FROM competitor_price_run r
                JOIN competitor_price_source s ON s.id = r.source_id
                WHERE r.vendor_id = ? AND r.outlet_id = ?
                ORDER BY r.run_date DESC, r.id DESC
                LIMIT ?
                """;
        return jdbc.query(sql, (rs, rowNum) -> new RunView(
                rs.getLong("id"),
                rs.getLong("source_id"),
                rs.getString("source_key"),
                rs.getString("source_name"),
                rs.getObject("run_date", LocalDate.class).toString(),
                instant(rs.getObject("started_at", LocalDateTime.class)),
                instant(rs.getObject("finished_at", LocalDateTime.class)),
                rs.getString("status"),
                rs.getInt("products_targeted"),
                rs.getInt("observations_inserted"),
                rs.getInt("observations_skipped"),
                rs.getString("error_code"),
                rs.getString("notes"),
                rs.getString("egress_ip")),
                vendorId, outletId, MAX_RUNS);
    }

    static Comparison compare(ProductRow product, List<Tier> tiers, List<Quote> quotes) {
        Tier ourTier = chooseOurTier(tiers, product.caseQuantity());
        double ourQuantity = ourTier == null ? 1 : ourTier.quantity();
        double ourUnitPrice = ourTier == null ? 0 : ourTier.unitPrice();
        double ourPackPrice = ourTier == null ? 0 : ourTier.packPrice();

        Map<String, Quote> bestBySource = new LinkedHashMap<>();
        for (Quote quote : quotes) {
            if (product.volumeMl() != null && quote.volumeMl() != null
                    && !product.volumeMl().equals(quote.volumeMl())) {
                continue;
            }
            if (!packMatches(quote.packSize(), ourQuantity)) continue;
            String key = quote.sourceKey() == null ? "source-" + quote.sourceId() : quote.sourceKey();
            Quote current = bestBySource.get(key);
            if (current == null || better(quote, current)) bestBySource.put(key, quote);
        }

        List<SourcePrice> sourcePrices = new ArrayList<>();
        String lowestSource = null;
        Double lowestUnitPrice = null;
        Double dmUnitPrice = null;
        for (Map.Entry<String, Quote> entry : bestBySource.entrySet()) {
            Quote quote = entry.getValue();
            double unitPrice = round4(quote.observedPrice() / quote.packSize());
            Double gap = ourUnitPrice > 0 && unitPrice > 0 ? round4(ourUnitPrice / unitPrice - 1) : null;
            sourcePrices.add(new SourcePrice(entry.getKey(), quote.sourceName(), quote.packSize(),
                    quote.observedPrice(), unitPrice, quote.perLitre(), quote.observedAt(),
                    quote.reviewStatus(), quote.priceType(), quote.sourceUrl(),
                    quote.competitorProductName(), gap));
            if (lowestUnitPrice == null || unitPrice < lowestUnitPrice) {
                lowestUnitPrice = unitPrice;
                lowestSource = entry.getKey();
            }
            if (CompetitorPricingPolicy.isDanMurphys(entry.getKey())) dmUnitPrice = unitPrice;
        }
        Double gapPct = ourUnitPrice > 0 && lowestUnitPrice != null && lowestUnitPrice > 0
                ? round4(ourUnitPrice / lowestUnitPrice - 1) : null;
        boolean dmBelowCost = dmUnitPrice != null && product.unitCost() != null && product.unitCost() > 0
                && dmUnitPrice < product.unitCost() * 1.08;
        return new Comparison(ourQuantity, ourUnitPrice, ourPackPrice, lowestSource, lowestUnitPrice, gapPct,
                dmUnitPrice, dmBelowCost, sourcePrices);
    }

    private static Tier chooseOurTier(List<Tier> tiers, double caseQuantity) {
        if (tiers.isEmpty()) return null;
        double target = caseQuantity > 1.01 ? caseQuantity : 1;
        Tier best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Tier tier : tiers) {
            if (tier.quantity() <= 1.01) {
                if (target <= 1.01) return tier;
                continue;
            }
            double distance = Math.abs(tier.quantity() - target);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = tier;
            }
        }
        return best != null ? best : tiers.get(0);
    }

    private static boolean packMatches(int packSize, double ourQuantity) {
        if (packSize <= 0) return false;
        if (ourQuantity <= 1.01) return packSize == 1;
        double ratio = packSize / ourQuantity;
        return ratio >= PACK_TOLERANCE_LOW && ratio <= PACK_TOLERANCE_HIGH;
    }

    private static boolean better(Quote candidate, Quote current) {
        int candidateRank = rank(candidate);
        int currentRank = rank(current);
        if (candidateRank != currentRank) return candidateRank > currentRank;
        return candidate.observedAt().compareTo(current.observedAt()) > 0;
    }

    private static int rank(Quote quote) {
        int rank = 0;
        if ("VERIFIED".equalsIgnoreCase(quote.reviewStatus())) rank += 4;
        if ("STANDARD".equalsIgnoreCase(quote.priceType())) rank += 2;
        return rank;
    }

    private static String instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC).toString();
    }

    private static double round4(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    public record Overview(
            @Schema(description = "Timestamp when the overview was generated.", example = "2026-12-18T01:02:03Z")
            String generatedAt,
            @Schema(description = "Vendor identifier.", example = "55")
            long vendorId,
            @Schema(description = "Outlet identifier.", example = "87")
            long outletId,
            @Schema(description = "Business timezone.", example = "Australia/Melbourne")
            String timezone,
            @Schema(description = "Observation window in days.", example = "14")
            int windowDays,
            @Schema(description = "Maximum number of products returned.", example = "50")
            int topN,
            @Schema(description = "Overview summary counts.")
            Summary summary,
            @Schema(description = "Competitor sources.")
            List<SourceView> sources,
            @Schema(description = "Recent automated runs.")
            List<RunView> runs,
            @Schema(description = "Product comparison items.")
            List<ItemView> items,
            @Schema(description = "Generation time as epoch seconds.", example = "1766000000")
            long asOfEpochSeconds) {
    }

    public record Summary(
            @Schema(description = "Number of products in the overview.", example = "42")
            int products,
            @Schema(description = "Number of products with at least one quote.", example = "18")
            int productsWithQuotes,
            @Schema(description = "Number of quotes in the window.", example = "25")
            int quotes,
            @Schema(description = "Number of verified quotes.", example = "18")
            int verifiedQuotes,
            @Schema(description = "Number of quotes pending review.", example = "7")
            int pendingQuotes,
            @Schema(description = "Number of sources with at least one observation.", example = "3")
            int sourcesReporting,
            @Schema(description = "Number of observations pending review.", example = "7")
            int pendingReview,
            @Schema(description = "Number of products where the Dan Murphy's unit price is below cost plus 8%.",
                    example = "2")
            int dmBelowCost,
            @Schema(description = "Latest observation timestamp in the window (ISO-8601 UTC).",
                    example = "2026-12-18T01:02:03Z")
            String lastObservedAt) {
    }

    public record SourceView(
            @Schema(description = "Competitor source identifier.", example = "3")
            long id,
            @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
            String sourceKey,
            @Schema(description = "Competitor source display name.", example = "Dan Murphy's")
            String name,
            @Schema(description = "Competitor source type, such as RETAILER or MANUFACTURER.", example = "RETAILER")
            String sourceType,
            @Schema(description = "Base URL of the competitor site.", example = "https://www.danmurphys.com.au")
            String baseUrl,
            @Schema(description = "Store access mode: UNREVIEWED, MANUAL_ONLY, AUTOMATION_ALLOWED or BLOCKED.",
                    example = "MANUAL_ONLY")
            String accessMode,
            @Schema(description = "Whether this source is enabled for the current outlet.", example = "true")
            boolean enabled,
            @Schema(description = "Postcode configured for this source at the current outlet.", example = "3004")
            String postcode,
            @Schema(description = "Fulfillment context configured for this source.", example = "IN_STORE")
            String fulfillment,
            @Schema(description = "Days between automated refreshes.", example = "7")
            int refreshDays,
            @Schema(description = "Observations in the window with VERIFIED or PENDING_REVIEW status.",
                    example = "25")
            int observationCount,
            @Schema(description = "Verified observations in the window.", example = "18")
            int verifiedCount,
            @Schema(description = "Observations in the window awaiting review.", example = "7")
            int pendingCount,
            @Schema(description = "Timestamp of the latest observation in the window (ISO-8601 UTC).",
                    example = "2026-12-18T01:02:03Z")
            String lastObservedAt,
            @Schema(description = "Date of the latest automated run.", example = "2026-12-18")
            String lastRunDate,
            @Schema(description = "Status of the latest automated run.", example = "COMPLETED")
            String lastRunStatus,
            @Schema(description = "Observations inserted by the latest run.", example = "6")
            int lastRunInserted,
            @Schema(description = "Error code from the latest run, if any.")
            String lastRunError) {
    }

    public record RunView(
            @Schema(description = "Automated capture run identifier.", example = "77")
            long id,
            @Schema(description = "Competitor source identifier.", example = "3")
            long sourceId,
            @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
            String sourceKey,
            @Schema(description = "Competitor source display name.", example = "Dan Murphy's")
            String sourceName,
            @Schema(description = "Run date.", example = "2026-12-18")
            String runDate,
            @Schema(description = "Run start timestamp.")
            String startedAt,
            @Schema(description = "Run finish timestamp.")
            String finishedAt,
            @Schema(description = "Run status.", example = "COMPLETED")
            String status,
            @Schema(description = "Number of products targeted by the run.", example = "12")
            int productsTargeted,
            @Schema(description = "Observations inserted by the run.", example = "6")
            int observationsInserted,
            @Schema(description = "Observations skipped by the run.", example = "3")
            int observationsSkipped,
            @Schema(description = "Error code when the run failed.")
            String errorCode,
            @Schema(description = "Operator-facing notes for the run.")
            String notes,
            @Schema(description = "Egress IP address used by the run.", example = "203.0.113.10")
            String egressIp) {
    }

    public record Tier(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Pricing tier quantity.", example = "1")
            double quantity,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Unit price.", example = "24.99")
            double unitPrice,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Pack price.", example = "149.94")
            double packPrice) {
    }

    public record Quote(
            @Schema(description = "Observation identifier.", example = "1001")
            long id,
            @Schema(description = "Store product identifier.", example = "42")
            long productId,
            @Schema(description = "Configured competitor source identifier.", example = "3")
            long sourceId,
            @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
            String sourceKey,
            @Schema(description = "Competitor source display name.", example = "Dan Murphy's")
            String sourceName,
            @Schema(description = "Competitor source type, such as RETAILER or MANUFACTURER.", example = "RETAILER")
            String sourceType,
            @Schema(description = "Product name shown by the competitor.", example = "Example Shiraz 750mL")
            String competitorProductName,
            @Schema(description = "Barcode recorded for the competitor product, when available.",
                    example = "9300000000000")
            String barcode,
            @Schema(description = "Pack volume in millilitres.", example = "750")
            Integer volumeMl,
            @Schema(description = "Number of sellable units in the observed pack.", example = "1")
            int packSize,
            @Schema(description = "Observed price type: STANDARD, PROMOTION, MULTIBUY, MEMBER or CLEARANCE.",
                    example = "STANDARD")
            String priceType,
            @Schema(description = "Observed shelf or online price for the pack.", example = "24.99")
            double observedPrice,
            @Schema(description = "Member-only price recorded with the observation, when available.",
                    example = "21.99")
            Double memberPrice,
            @Schema(description = "Normalised unit price derived from the observed price and volume.",
                    example = "33.32")
            Double unitPrice,
            @Schema(description = "Basis for unitPrice: PER_LITRE or PER_UNIT.", example = "PER_LITRE")
            String unitPriceBasis,
            @Schema(description = "Price per litre derived from the unit price or observed pack price.",
                    example = "33.32")
            Double perLitre,
            @Schema(description = "Observation timestamp in ISO-8601 UTC.", example = "2026-12-18T01:02:03Z")
            String observedAt,
            @Schema(description = "Overall observation review status: PENDING_REVIEW, VERIFIED or REJECTED.",
                    example = "VERIFIED")
            String reviewStatus,
            @Schema(description = "How the competitor product was matched: EAN, ATTRIBUTE or MANUAL.",
                    example = "MANUAL")
            String matchMethod,
            @Schema(description = "Product-match confidence between 0 and 1.", example = "0.95")
            Double matchConfidence,
            @Schema(description = "URL of the competitor product page.", example = "https://example.com/product")
            String sourceUrl,
            @Schema(description = "URL of the evidence captured for the observation.",
                    example = "https://example.com/evidence")
            String evidenceUrl,
            @Schema(description = "Postcode used for the competitor price check.", example = "3004")
            String postcode,
            @Schema(description = "Fulfillment context used for the observation, such as IN_STORE or ONLINE_SHIP.",
                    example = "IN_STORE")
            String fulfillment,
            @Schema(description = "Automated capture run identifier; null for manual observations.", example = "77")
            Long runId,
            @Schema(description = "Whether the observed price includes GST: INCLUDES_GST, EXCLUDES_GST or UNKNOWN.",
                    example = "INCLUDES_GST")
            String priceTaxBasis) {
    }

    public record SourcePrice(
            @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
            String sourceKey,
            @Schema(description = "Competitor source display name.", example = "Dan Murphy's")
            String sourceName,
            @Schema(description = "Number of sellable units in the quoted pack.", example = "1")
            int packSize,
            @Schema(description = "Observed price for the pack.", example = "24.99")
            double packPrice,
            @Schema(description = "Normalised unit price for the pack.", example = "24.99")
            double unitPrice,
            @Schema(description = "Price per litre, when computable.", example = "33.32")
            Double perLitre,
            @Schema(description = "Observation timestamp in ISO-8601 UTC.", example = "2026-12-18T01:02:03Z")
            String observedAt,
            @Schema(description = "Observation review status.", example = "VERIFIED")
            String reviewStatus,
            @Schema(description = "Observed price type.", example = "STANDARD")
            String priceType,
            @Schema(description = "URL of the competitor product page.", example = "https://example.com/product")
            String sourceUrl,
            @Schema(description = "Product name shown by the competitor.", example = "Example Shiraz 750mL")
            String competitorProductName,
            @Schema(description = "Relative gap versus our unit price: ourUnitPrice / sourceUnitPrice - 1. "
                    + "For example 0.10 means we are 10% higher.", example = "0.10")
            Double gapPct) {
    }

    public record Comparison(
            @Schema(description = "Our pricing tier quantity used for comparison.", example = "1")
            double ourQuantity,
            @Schema(description = "Our unit price for the selected tier.", example = "24.99")
            double ourUnitPrice,
            @Schema(description = "Our pack price for the selected tier.", example = "24.99")
            double ourPackPrice,
            @Schema(description = "Source key with the lowest unit price.", example = "dan-murphys")
            String lowestSource,
            @Schema(description = "Lowest competitor unit price.", example = "22.72")
            Double lowestUnitPrice,
            @Schema(description = "Relative gap versus the lowest competitor price: ourUnitPrice / "
                    + "lowestUnitPrice - 1. For example 0.10 means we are 10% higher.", example = "0.10")
            Double gapPct,
            @Schema(description = "Dan Murphy's unit price when matched.", example = "22.72")
            Double dmUnitPrice,
            @Schema(description = "Whether Dan Murphy's unit price is below cost plus 8%.", example = "false")
            boolean dmBelowCost,
            @Schema(description = "Per-source prices included in the comparison.")
            List<SourcePrice> sources) {
    }

    public record ItemView(
            @Schema(description = "Store product identifier.", example = "42")
            long productId,
            @Schema(description = "Product display name.")
            String name,
            @Schema(description = "Pack volume in millilitres.", example = "750")
            Integer volumeMl,
            @Schema(description = "Alcohol by volume percentage.", example = "14.5")
            Double abv,
            @Schema(description = "Vintage label.", example = "2023")
            String vintage,
            @Schema(description = "Units per case.", example = "6")
            double caseQuantity,
            @Schema(description = "Units sold in the last 28 days.", example = "24")
            double units28d,
            @Schema(description = "Landed unit cost.", example = "12.50")
            Double unitCost,
            @Schema(description = "Store price tiers.")
            List<Tier> tiers,
            @Schema(description = "Comparison against matched competitor sources.")
            Comparison comparison,
            @Schema(description = "Observation quotes considered for the product.")
            List<Quote> quotes,
            @Schema(description = "Weighted reference price tiers used for comparison.")
            List<Map<String, Object>> reference) {
    }

    public record ProductRow(long productId, String name, Integer volumeMl, Double abv, String vintage,
                             double caseQuantity, double units28d, Double unitCost) {
    }
}
