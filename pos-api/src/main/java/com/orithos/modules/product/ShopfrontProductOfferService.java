package com.orithos.modules.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collection;
import java.util.Set;

@Service
public class ShopfrontProductOfferService {
    private static final Duration CHECKOUT_SNAPSHOT_MAX_AGE = Duration.ofHours(2);
    private static final Duration DEFAULT_PROMOTION_SNAPSHOT_MAX_AGE = Duration.ofHours(24);
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public ShopfrontProductOfferService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.json = json;
    }

    public Map<Long, List<Offer>> currentOffers(long vendorId, long outletId, Collection<Long> productIds) {
        return loadOffers(vendorId, outletId, productIds, false).offers();
    }

    public CheckoutOffers checkoutOffers(long vendorId, long outletId, Collection<Long> productIds) {
        return loadOffers(vendorId, outletId, productIds, true);
    }

    /**
     * Every currently active promotion that names one of the mapped products,
     * returned as product id to promotion name. Unlike checkout offers this is
     * a protective dependency for price increases: it includes multi-item,
     * express, mix-criteria and customer-group promotions, and excludes products
     * explicitly removed from the promotion's item list. Missing mappings
     * produce no entries; malformed, missing or stale snapshots throw so the
     * caller can fail closed instead of assuming there are no promotions.
     */
    public Map<Long, String> activePromotions(long vendorId, long outletId, Collection<Long> productIds) {
        return activePromotions(vendorId, outletId, productIds, DEFAULT_PROMOTION_SNAPSHOT_MAX_AGE);
    }

    public Map<Long, String> activePromotions(long vendorId, long outletId, Collection<Long> productIds,
                                              Duration maxSnapshotAge) {
        if (productIds.isEmpty()) return Map.of();
        Duration maxAge = maxSnapshotAge == null ? DEFAULT_PROMOTION_SNAPSHOT_MAX_AGE : maxSnapshotAge;
        return jdbc.query("""
                WITH mappings AS (
                    SELECT p.id, m.source_product_id, sm.shopfront_outlet
                    FROM product p
                    JOIN shopfront_product_mapping m ON m.pos_product_id = p.id AND m.status = 'MAPPED'
                    JOIN shopfront_store_mapping sm ON sm.store_key = m.store_key AND sm.enabled
                      AND sm.outlet_id = p.outlet_id::text
                    WHERE p.outlet_id = :outlet AND p.id IN (:products) AND p.status = 'ACTIVE' AND p.deleted_at IS NULL
                )
                SELECT s.snapshot_at, s.promotions::text AS promotions,
                       (SELECT jsonb_agg(to_jsonb(m)) FROM mappings m)::text AS mappings
                FROM (SELECT 1) anchor
                JOIN outlet o ON o.id = :outlet AND o.vendor_id = :vendor AND o.deleted_at IS NULL
                LEFT JOIN shopfront_promotion_snapshot s ON s.outlet_id = o.id
                WHERE EXISTS (SELECT 1 FROM mappings)
                """, Map.of("vendor", vendorId, "outlet", outletId, "products", productIds), rs -> {
            if (!rs.next()) return Map.of();
            OffsetDateTime snapshotAtValue = rs.getObject("snapshot_at", OffsetDateTime.class);
            if (snapshotAtValue == null) {
                throw new IllegalStateException("No Shopfront promotion snapshot");
            }
            Instant now = Instant.now();
            Instant snapshotAt = snapshotAtValue.toInstant();
            if (snapshotAt.isAfter(now) || snapshotAt.isBefore(now.minus(maxAge))) {
                throw new IllegalStateException("Shopfront promotion snapshot is stale");
            }
            JsonNode snapshot;
            JsonNode mappings;
            try {
                snapshot = json.readTree(rs.getString("promotions"));
                mappings = json.readTree(rs.getString("mappings"));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Invalid Shopfront promotion snapshot", e);
            }
            if (snapshot == null || !snapshot.isArray()) {
                throw new IllegalStateException("Invalid Shopfront promotion snapshot");
            }
            return activePromotions(snapshot, mappings, now);
        });
    }

    static Map<Long, String> activePromotions(JsonNode snapshot, JsonNode mappings, Instant now) {
        Map<String, Map<String, Map<String, String>>> included = new HashMap<>();
        Map<String, Map<String, Set<String>>> excluded = new HashMap<>();
        int index = 0;
        for (JsonNode promotion : snapshot) {
            index++;
            if (!promotion.path("active").asBoolean()) continue;
            Instant start;
            Instant end;
            try {
                start = date(promotion.get("start"));
                end = date(promotion.get("end"));
            } catch (DateTimeParseException invalid) {
                throw new IllegalStateException("Unrecognised date in Shopfront promotion snapshot", invalid);
            }
            if ((start != null && now.isBefore(start)) || (end != null && now.isAfter(end))) continue;
            String key = promotion.path("id").asText();
            if (key.isBlank()) key = "promotion-" + index;
            String name = promotion.path("name").asText("").strip();
            if (name.isEmpty()) name = "Active promotion";
            List<String> sourceOutlets = new ArrayList<>();
            for (JsonNode sourceOutlet : promotion.path("outlets")) {
                String id = sourceOutlet.path("id").asText();
                if (!id.isBlank()) sourceOutlets.add(id);
            }
            if (sourceOutlets.isEmpty()) continue;
            for (JsonNode criteria : promotion.path("criteria")) {
                for (JsonNode entry : criteria.path("items")) {
                    JsonNode product = entry.path("item");
                    if (!"Product".equals(product.path("__typename").asText())) continue;
                    String sourceId = product.path("id").asText();
                    if (sourceId.isBlank()) continue;
                    boolean removed = entry.path("exclude").asBoolean();
                    for (String sourceOutlet : sourceOutlets) {
                        if (removed) {
                            excluded.computeIfAbsent(sourceOutlet, ignored -> new HashMap<>())
                                    .computeIfAbsent(sourceId, ignored -> new HashSet<>()).add(key);
                        } else {
                            included.computeIfAbsent(sourceOutlet, ignored -> new HashMap<>())
                                    .computeIfAbsent(sourceId, ignored -> new LinkedHashMap<>())
                                    .putIfAbsent(key, name);
                        }
                    }
                }
            }
        }
        Map<Long, String> result = new LinkedHashMap<>();
        if (mappings == null || !mappings.isArray()) return result;
        for (JsonNode mapping : mappings) {
            long posId = mapping.path("id").asLong();
            String sourceId = mapping.path("source_product_id").asText();
            String sourceOutlet = mapping.path("shopfront_outlet").asText();
            Map<String, String> names = included.getOrDefault(sourceOutlet, Map.of())
                    .getOrDefault(sourceId, Map.of());
            if (names.isEmpty()) continue;
            Set<String> removed = excluded.getOrDefault(sourceOutlet, Map.of())
                    .getOrDefault(sourceId, Set.of());
            for (Map.Entry<String, String> candidate : names.entrySet()) {
                if (!removed.contains(candidate.getKey())) {
                    result.put(posId, candidate.getValue());
                    break;
                }
            }
        }
        return result;
    }

    private CheckoutOffers loadOffers(long vendorId, long outletId, Collection<Long> productIds, boolean forCheckout) {
        if (productIds.isEmpty()) return new CheckoutOffers(Map.of(), false);
        return jdbc.query("""
                WITH mappings AS (
                    SELECT p.id, m.source_product_id, sm.shopfront_outlet
                    FROM product p
                    JOIN shopfront_product_mapping m ON m.pos_product_id = p.id AND m.status = 'MAPPED'
                    JOIN shopfront_store_mapping sm ON sm.store_key = m.store_key AND sm.enabled
                        AND sm.outlet_id = p.outlet_id::text
                    WHERE p.outlet_id = :outlet AND p.id IN (:products) AND p.status = 'ACTIVE' AND p.deleted_at IS NULL
                      AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                          SELECT 1 FROM product catalogue_scope
                          WHERE catalogue_scope.outlet_id = p.outlet_id
                            AND catalogue_scope.deleted_at IS NULL
                            AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                )
                SELECT s.snapshot_at, s.promotions::text AS promotions,
                       (SELECT jsonb_agg(to_jsonb(m)) FROM mappings m)::text AS mappings
                FROM shopfront_promotion_snapshot s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = :vendor AND o.deleted_at IS NULL
                WHERE s.outlet_id = :outlet AND EXISTS (SELECT 1 FROM mappings)
                """, Map.of("vendor", vendorId, "outlet", outletId, "products", productIds), rs -> {
            Map<Long, List<Offer>> result = new LinkedHashMap<>();
            if (!rs.next()) return new CheckoutOffers(Map.of(), false);
            Instant syncedAt = rs.getObject("snapshot_at", OffsetDateTime.class).toInstant();
            Instant now = Instant.now();
            if (forCheckout && snapshotExpired(syncedAt, now)) return new CheckoutOffers(Map.of(), true);
            JsonNode snapshot;
            JsonNode mappings;
            try {
                snapshot = json.readTree(rs.getString("promotions"));
                mappings = json.readTree(rs.getString("mappings"));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Invalid Shopfront promotion snapshot", e);
            }
            // A whole-catalogue offer lookup used to walk every promotion for
            // every mapped product (O(products x promotions)) and could stall a
            // recommendation for tens of seconds. Index single-product
            // promotions once when the caller asks for a large product set.
            Map<String, List<JsonNode>> singleItemIndex = productIds.size() > 500
                    ? indexSingleItemPromotions(snapshot) : null;
            for (JsonNode mapping : mappings) {
                String sourceId = mapping.path("source_product_id").asText();
                var offers = singleItemIndex == null
                        ? matchingOffers(snapshot, sourceId,
                                mapping.path("shopfront_outlet").asText(), syncedAt, now, forCheckout)
                        : matchingOffers(singleItemIndex.getOrDefault(sourceId, List.of()), sourceId,
                                mapping.path("shopfront_outlet").asText(), syncedAt, now, forCheckout);
                if (!offers.isEmpty()) result.computeIfAbsent(mapping.path("id").asLong(), ignored -> new ArrayList<>()).addAll(offers);
            }
            result.replaceAll((id, offers) -> offers.stream().distinct().sorted(
                    Comparator.comparing(Offer::requiredUnits).thenComparing(Offer::total).thenComparing(Offer::name)).toList());
            return new CheckoutOffers(result, false);
        });
    }

    static List<Offer> matchingOffers(JsonNode snapshot, String sourceId, String sourceOutlet, Instant syncedAt, Instant now) {
        return matchingOffers(snapshot, sourceId, sourceOutlet, syncedAt, now, false);
    }

    static List<Offer> matchingOffers(JsonNode snapshot, String sourceId, String sourceOutlet,
                                      Instant syncedAt, Instant now, boolean forCheckout) {
        List<JsonNode> promotions = new ArrayList<>();
        if (snapshot != null) snapshot.forEach(promotions::add);
        return matchingOffers(promotions, sourceId, sourceOutlet, syncedAt, now, forCheckout);
    }

    static List<Offer> matchingOffers(List<JsonNode> promotions, String sourceId, String sourceOutlet,
                                      Instant syncedAt, Instant now, boolean forCheckout) {
        List<Offer> result = new ArrayList<>();
        if (forCheckout && snapshotExpired(syncedAt, now)) {
            return result;
        }
        if (sourceOutlet == null || sourceOutlet.isBlank()) return result;
        for (JsonNode promotion : promotions) {
            if (!promotion.path("active").asBoolean()
                    || promotion.path("express").asBoolean() || promotion.path("mixCriteria").asBoolean()
                    || promotion.hasNonNull("activatedBy") || promotion.hasNonNull("schedule")
                    || promotion.hasNonNull("saleMaxApplicationCount")
                    || !promotion.path("customerGroups").isArray() || !promotion.path("customerGroups").isEmpty()
                    || !promotion.path("criteria").isArray() || promotion.path("criteria").size() != 1) continue;
            boolean appliesAtOutlet = false;
            for (JsonNode outlet : promotion.path("outlets")) {
                if (sourceOutlet.equals(outlet.path("id").asText())) appliesAtOutlet = true;
            }
            if (!appliesAtOutlet) continue;
            try {
                Instant start = date(promotion.get("start"));
                Instant end = date(promotion.get("end"));
                if ((start != null && now.isBefore(start)) || (end != null && now.isAfter(end))) continue;
                JsonNode criteria = promotion.path("criteria").get(0);
                JsonNode items = criteria.path("items");
                if (!items.isArray() || items.isEmpty() || (!forCheckout && items.size() != 1)) continue;
                if (criteria.path("excludePricePoints").asBoolean() || criteria.path("excludeCountQuantity").asBoolean()
                        || criteria.path("discountEverydayPromotions").asBoolean() || criteria.path("mixedOnly").asBoolean()
                        || criteria.path("optional").asBoolean() || criteria.hasNonNull("buyAmountMax")
                        || criteria.hasNonNull("minQuantity")
                        || !"SELL_TOTAL".equals(criteria.path("type").asText())
                        || !"QUANTITY".equals(criteria.path("buyAmountType").asText())
                        || !"EXACT".equals(criteria.path("quantityType").asText())) continue;
                boolean matchesProduct = false;
                boolean supportedItems = true;
                for (JsonNode entry : items) {
                    JsonNode product = entry.path("item");
                    if (!"Product".equals(product.path("__typename").asText()) || product.path("id").asText().isBlank()
                            || entry.path("exclude").asBoolean() || entry.path("rebate").asDouble() != 0) {
                        supportedItems = false;
                        break;
                    }
                    matchesProduct |= sourceId.equals(product.path("id").asText());
                }
                if (!supportedItems || !matchesProduct) continue;
                JsonNode buy = criteria.path("buyAmount");
                JsonNode total = criteria.path("discountAmount");
                if (!buy.isNumber() || !total.isNumber() || buy.decimalValue().signum() <= 0 || total.decimalValue().signum() <= 0) continue;
                String name = promotion.path("name").asText("").strip();
                String groupId = items.size() > 1 ? promotion.path("id").asText() : null;
                if (!name.isEmpty() && (groupId == null || !groupId.isBlank())) {
                    result.add(new Offer(name, buy.decimalValue(), total.decimalValue(), start, end, syncedAt, groupId));
                }
            } catch (DateTimeParseException ignored) {
                // An unrecognised date cannot establish that the offer is current.
            }
        }
        return result;
    }

    /** Group single-product promotions by the Shopfront product id they name. */
    static Map<String, List<JsonNode>> indexSingleItemPromotions(JsonNode snapshot) {
        Map<String, List<JsonNode>> index = new LinkedHashMap<>();
        if (snapshot == null) return index;
        for (JsonNode promotion : snapshot) {
            JsonNode criteria = promotion.path("criteria");
            if (!criteria.isArray() || criteria.size() != 1) continue;
            JsonNode items = criteria.get(0).path("items");
            if (!items.isArray() || items.size() != 1) continue;
            JsonNode product = items.get(0).path("item");
            if (!"Product".equals(product.path("__typename").asText())) continue;
            String id = product.path("id").asText();
            if (id.isBlank()) continue;
            index.computeIfAbsent(id, ignored -> new ArrayList<>()).add(promotion);
        }
        return index;
    }

    private static Instant date(JsonNode node) {
        if (node == null || node.isNull()) return null;
        return OffsetDateTime.parse(node.asText().replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2")).toInstant();
    }

    private static boolean snapshotExpired(Instant syncedAt, Instant now) {
        return syncedAt.isAfter(now) || syncedAt.isBefore(now.minus(CHECKOUT_SNAPSHOT_MAX_AGE));
    }

    public record CheckoutOffers(Map<Long, List<Offer>> offers, boolean snapshotExpired) {}

    public record Offer(
            @Schema(description = "Offer display name.")
            String name,
            @Schema(description = "Units required to qualify for the offer.", example = "1")
            BigDecimal requiredUnits,
            @Schema(description = "Offer total price.", example = "24.99")
            BigDecimal total,
            @Schema(description = "Offer start timestamp.")
            Instant startsAt,
            @Schema(description = "Offer end timestamp.")
            Instant endsAt,
            @Schema(description = "Timestamp when the offer snapshot was synced.")
            Instant syncedAt,
            @Schema(description = "Offer group identifier.")
            String groupId) {
        public Offer(String name, BigDecimal requiredUnits, BigDecimal total, Instant startsAt, Instant endsAt, Instant syncedAt) {
            this(name, requiredUnits, total, startsAt, endsAt, syncedAt, null);
        }
    }
}
