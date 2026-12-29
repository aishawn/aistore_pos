package com.orithos.modules.integration;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only Shopfront → POS parity snapshot for one outlet.
 *
 * <p>Every number here is derived from POS-owned rows, so the page still works when the crawler is
 * down. Status is intentionally conservative: a date that cannot be read is reported as unknown
 * rather than "fine".
 */
@Service
public class SyncHealthService {
    private static final int INVENTORY_STALE_HOURS = 36;
    private static final int SALES_STALE_HOURS = 36;
    private static final int PURCHASE_STALE_DAYS = 7;
    private static final int PROMOTION_STALE_HOURS = 48;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezones;

    public SyncHealthService(JdbcTemplate jdbc, BusinessTimezoneService timezones) {
        this.jdbc = jdbc;
        this.timezones = timezones;
    }

    public Map<String, Object> snapshot(TenantContext tenant) {
        long outletId = tenant.requireOutletId();
        ZoneId zone = timezones.zoneForVendor(tenant.vendorId());

        long products = count("""
                SELECT COUNT(*) FROM product p
                WHERE p.outlet_id=? AND p.deleted_at IS NULL
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        Instant productsSyncedAt = instant("SELECT MAX(updated_at) FROM product WHERE outlet_id=? AND deleted_at IS NULL", outletId);
        long mapped = count("""
                SELECT COUNT(DISTINCT m.pos_product_id) FROM shopfront_product_mapping m
                JOIN product p ON p.id = m.pos_product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                WHERE m.status='MAPPED'
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        long inventoryRows = count("SELECT COUNT(*) FROM product_inventory WHERE outlet_id=?", outletId);
        long inventoryEligible = count("""
                SELECT COUNT(*) FROM product p
                WHERE p.outlet_id=? AND p.deleted_at IS NULL AND p.status='ACTIVE' AND COALESCE(p.track_inventory,0)=1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        long inventoryCovered = count("""
                SELECT COUNT(*) FROM product p
                JOIN product_inventory pi ON pi.product_id=p.id AND pi.outlet_id=p.outlet_id
                WHERE p.outlet_id=? AND p.deleted_at IS NULL AND p.status='ACTIVE' AND COALESCE(p.track_inventory,0)=1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        long negativeRows = count("SELECT COUNT(*) FROM product_inventory WHERE outlet_id=? AND quantity<0", outletId);
        long normalisedRows = count("SELECT COUNT(*) FROM product_inventory WHERE outlet_id=? AND source_quantity<0", outletId);
        Instant inventorySyncedAt = instant("SELECT MAX(updated_at) FROM product_inventory WHERE outlet_id=?", outletId);
        long landedCosts = count("SELECT COUNT(*) FROM product_cost WHERE outlet_id=? AND landed_cost>0", outletId);
        // "Catalogue only" must not double-count products that now have a verified
        // purchase-line cost; the cost card reports the two coverage groups separately.
        long catalogueOnlyCosts = count("""
                SELECT COUNT(*) FROM product p
                LEFT JOIN product_cost pc ON pc.product_id=p.id AND pc.outlet_id=p.outlet_id
                WHERE p.outlet_id=? AND p.deleted_at IS NULL AND p.cost>0
                  AND COALESCE(pc.landed_cost,0)<=0
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        long sales = count("SELECT COUNT(*) FROM sale WHERE outlet_id=? AND source_system='shopfront'", outletId);
        Instant salesSyncedAt = instant("SELECT MAX(created_at) FROM sale WHERE outlet_id=? AND source_system='shopfront'", outletId);
        long purchases = count("SELECT COUNT(*) FROM purchase_order WHERE outlet_id=?", outletId);
        Instant purchasesSyncedAt = instant("SELECT MAX(created_at) FROM purchase_order WHERE outlet_id=?", outletId);
        long customers = count("SELECT COUNT(*) FROM customer WHERE outlet_id=? AND deleted_at IS NULL", outletId);
        Instant customersSyncedAt = instant("SELECT MAX(updated_at) FROM customer WHERE outlet_id=? AND deleted_at IS NULL", outletId);
        Instant promotionsSyncedAt = instant("SELECT MAX(snapshot_at) FROM shopfront_promotion_snapshot WHERE outlet_id=?", outletId);
        long promotionCount = count("SELECT COALESCE(MAX(jsonb_array_length(promotions)),0) FROM shopfront_promotion_snapshot WHERE outlet_id=?", outletId);

        List<Map<String, Object>> entities = new ArrayList<>();
        entities.add(entity("products", "Products", products, mapped, "mapped", productsSyncedAt,
                staleness(products == 0, productsSyncedAt, 48)));
        entities.add(entity("inventory", "Inventory", inventoryRows, inventoryRows, "rows", inventorySyncedAt,
                staleness(inventoryRows == 0, inventorySyncedAt, INVENTORY_STALE_HOURS)));
        entities.add(entity("sales", "Sales", sales, sales, "shopfront rows", salesSyncedAt,
                staleness(sales == 0, salesSyncedAt, SALES_STALE_HOURS)));
        entities.add(entity("purchases", "Purchases", purchases, purchases, "orders", purchasesSyncedAt,
                staleness(purchases == 0, purchasesSyncedAt, PURCHASE_STALE_DAYS * 24)));
        entities.add(entity("customers", "Customers", customers, customers, "customers", customersSyncedAt,
                staleness(customers == 0, customersSyncedAt, 0)));
        entities.add(entity("promotions", "Promotions", promotionCount, promotionCount, "promotions", promotionsSyncedAt,
                staleness(promotionCount == 0, promotionsSyncedAt, PROMOTION_STALE_HOURS)));

        Map<String, Object> inventory = new LinkedHashMap<>();
        inventory.put("rows", inventoryRows);
        inventory.put("negativeRows", negativeRows);
        inventory.put("normalisedRows", normalisedRows);
        inventory.put("eligibleProducts", inventoryEligible);
        inventory.put("missingProducts", Math.max(0, inventoryEligible - inventoryCovered));
        // Coverage is measured against sellable (active, stock-tracked) products; inactive or
        // non-stock rows would otherwise make a complete catalogue look only 94% covered.
        inventory.put("coverage", inventoryEligible <= 0 ? null : round(inventoryCovered / (double) inventoryEligible));
        inventory.put("syncedAt", iso(inventorySyncedAt));

        Map<String, Object> cost = new LinkedHashMap<>();
        cost.put("landedProducts", landedCosts);
        cost.put("catalogueProducts", catalogueOnlyCosts);
        cost.put("landedShare", products <= 0 ? null : round(landedCosts / (double) products));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outletId", outletId);
        result.put("timezone", zone.getId());
        result.put("generatedAt", Instant.now().toString());
        result.put("products", products);
        result.put("unmappedProducts", Math.max(0, products - mapped));
        result.put("inventory", inventory);
        result.put("cost", cost);
        result.put("entities", entities);
        result.put("warnings", warnings(inventoryEligible, inventoryCovered, negativeRows, mapped, products));
        return result;
    }

    private List<Map<String, Object>> warnings(long inventoryEligible, long inventoryCovered, long negativeRows,
                                               long mapped, long productCount) {
        List<Map<String, Object>> warnings = new ArrayList<>();
        if (negativeRows > 0) {
            warnings.add(warning("NEGATIVE_STOCK", negativeRows + " inventory rows are still negative"));
        }
        if (productCount > 0 && mapped < productCount) {
            warnings.add(warning("UNMAPPED_PRODUCTS",
                    (productCount - mapped) + " products have no Shopfront mapping"));
        }
        long missingInventory = Math.max(0, inventoryEligible - inventoryCovered);
        if (missingInventory > 0) {
            warnings.add(warning("INVENTORY_GAPS",
                    missingInventory + " sellable products have never received an inventory row"));
        }
        return warnings;
    }

    private static Map<String, Object> warning(String code, String message) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("code", code);
        map.put("message", message);
        return map;
    }

    private static Map<String, Object> entity(String key, String label, long posCount, long matched,
                                              String matchedLabel, Instant lastSyncAt, String status) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", key);
        map.put("label", label);
        map.put("posCount", posCount);
        map.put("matchedCount", matched);
        map.put("matchedLabel", matchedLabel);
        map.put("lastSyncAt", iso(lastSyncAt));
        map.put("status", status);
        return map;
    }

    private static String staleness(boolean empty, Instant last, int staleAfterHours) {
        if (empty) return "MISSING";
        if (last == null) return "UNKNOWN";
        if (staleAfterHours > 0 && Duration.between(last, Instant.now()).toHours() > staleAfterHours) return "STALE";
        return "OK";
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private Instant instant(String sql, Object... args) {
        Timestamp value = jdbc.queryForObject(sql, Timestamp.class, args);
        return value == null ? null : value.toInstant();
    }

    private static String iso(Instant value) {
        return value == null ? null : value.toString();
    }

    private static Double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }
}
