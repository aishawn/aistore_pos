package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.product.CompetitorReferenceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.util.StreamUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL contract for the server-side margin-review core. Disabled unless
 * ORITHOS_PG_TEST_URL points at a disposable database with db/schema.sql loaded;
 * the test applies its own additive migrations and creates a fresh vendor/outlet.
 */
@EnabledIfEnvironmentVariable(named = "ORITHOS_PG_TEST_URL", matches = ".+")
class PriceSuggestionPostgresTest {
    private static final ZoneId MELBOURNE = ZoneId.of("Australia/Melbourne");
    private static final double TARGET = 0.30;

    @Test
    void realPostgresPricingUsesCostPriorityNetSalesWindowAndFailClosedGuards() throws Exception {
        String url = System.getenv("ORITHOS_PG_TEST_URL");
        String user = System.getenv().getOrDefault("ORITHOS_PG_TEST_USER", "postgres");
        String password = System.getenv().getOrDefault("ORITHOS_PG_TEST_PASSWORD", "postgres");
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        try (Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource())) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration_product_cost_landed.sql"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration_price_lock.sql"));
            jdbc.execute("ALTER TABLE product ADD COLUMN IF NOT EXISTS shopfront_source_updated_at VARCHAR(80) NULL");
            jdbc.execute("ALTER TABLE product ADD COLUMN IF NOT EXISTS shopfront_catalog_confirmed BOOLEAN NULL");
        }
        // Match the production migrator: the PL/pgSQL body is dollar-quoted,
        // so ScriptUtils' semicolon splitter cannot load it correctly.
        try (var input = new ClassPathResource("db/migration_price_change_cooldown.sql").getInputStream()) {
            jdbc.execute(StreamUtils.copyToString(input, StandardCharsets.UTF_8));
        }

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long vendorId = insert(jdbc,
                "INSERT INTO vendor (name, subdomain) VALUES (?, ?) RETURNING id",
                "Pricing PG " + suffix, "pgp" + suffix);
        long outletId = insert(jdbc,
                "INSERT INTO outlet (vendor_id, name) VALUES (?, ?) RETURNING id",
                vendorId, "Pricing PG outlet");
        jdbc.update("UPDATE vendor SET outlet_id = ? WHERE id = ?", outletId, vendorId);
        long taxId = insert(jdbc,
                "INSERT INTO tax_rate (name, amount, outlet_id) VALUES ('GST 10%', 10, ?) RETURNING id",
                outletId);
        long categoryId = insert(jdbc,
                "INSERT INTO category (name, outlet_id) VALUES ('Pricing PG category', ?) RETURNING id",
                outletId);

        long landed = product(jdbc, outletId, categoryId, taxId, "Landed " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost,
                    cost_basis, observed_at, sample_units)
                VALUES (?, ?, 6, 7, 8, 'EXCLUDES_GST', ?, 10)
                """, landed, outletId, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        price(jdbc, outletId, landed, 1, "10.00");
        price(jdbc, outletId, landed, 6, "54.00");
        inventory(jdbc, outletId, landed, 12);
        long raiseWithinStep = product(jdbc, outletId, categoryId, taxId, "Within step " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost,
                    cost_basis, observed_at, sample_units)
                VALUES (?, ?, 6, 7, 8, 'AS_RECORDED', ?, 10)
                """, raiseWithinStep, outletId, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        price(jdbc, outletId, raiseWithinStep, 1, "11.00");
        inventory(jdbc, outletId, raiseWithinStep, 5);
        LocalDate today = LocalDate.now(MELBOURNE);
        sale(jdbc, outletId, landed, today, 38, "COMPLETED", null, null);
        sale(jdbc, outletId, landed, today.minusDays(27), 4, "COMPLETED", null, null);
        sale(jdbc, outletId, landed, today.minusDays(28), 100, "COMPLETED", null, null);
        sale(jdbc, outletId, landed, today, 50, "VOIDED", null, null);
        sale(jdbc, outletId, landed, today, 20, "COMPLETED", "Duplicate sale", null);
        sale(jdbc, outletId, landed, today, 7, "COMPLETED", null, 999999L);
        sale(jdbc, outletId, landed, today, 5, "PARKED", null, null);

        long negativeStock = product(jdbc, outletId, categoryId, taxId, "Negative stock " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost,
                    cost_basis, observed_at, sample_units)
                VALUES (?, ?, 6, 7, 8, 'AS_RECORDED', ?, 10)
                """, negativeStock, outletId, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        price(jdbc, outletId, negativeStock, 1, "10.00");
        inventory(jdbc, outletId, negativeStock, -1);

        long fixedPrice = product(jdbc, outletId, categoryId, taxId, "Integrated " + suffix, 5, 0, null);
        jdbc.update("UPDATE product SET type = 'INTEGRATED' WHERE id = ?", fixedPrice);
        cost(jdbc, outletId, fixedPrice, 8, null);
        price(jdbc, outletId, fixedPrice, 1, "10.00");
        inventory(jdbc, outletId, fixedPrice, 5);

        long noCost = product(jdbc, outletId, categoryId, taxId, "No cost " + suffix, 5, 0,
                "2026-12-20T00:00:00Z");
        price(jdbc, outletId, noCost, 1, "10.00");
        inventory(jdbc, outletId, noCost, 5);

        long costPercentage = product(jdbc, outletId, categoryId, taxId, "Cost percent " + suffix, 5, 1, null);
        cost(jdbc, outletId, costPercentage, 8, null);
        price(jdbc, outletId, costPercentage, 1, "10.00");
        inventory(jdbc, outletId, costPercentage, 5);

        long averageFallback = product(jdbc, outletId, categoryId, taxId, "Average fallback " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost)
                VALUES (?, ?, 6, 7)
                """, averageFallback, outletId);
        price(jdbc, outletId, averageFallback, 1, "9.00");
        inventory(jdbc, outletId, averageFallback, 5);

        long catalogueFallback = product(jdbc, outletId, categoryId, taxId, "Catalogue fallback " + suffix, 5, 0, null);
        price(jdbc, outletId, catalogueFallback, 1, "6.00");
        inventory(jdbc, outletId, catalogueFallback, 5);

        long cooldownProduct = product(jdbc, outletId, categoryId, taxId, "Cooldown " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost,
                    cost_basis, observed_at, sample_units)
                VALUES (?, ?, 6, 7, 8, 'AS_RECORDED', ?, 10)
                """, cooldownProduct, outletId, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        price(jdbc, outletId, cooldownProduct, 1, "10.00");
        inventory(jdbc, outletId, cooldownProduct, 5);
        // A real price write records the change through the database trigger.
        jdbc.update("UPDATE product_price SET price = 11.00 WHERE product_id = ? AND quantity = 1",
                cooldownProduct);
        // Writing the same value is a no-op and must not reset the cooldown clock.
        jdbc.update("UPDATE product_price SET price = 11.00 WHERE product_id = ? AND quantity = 1",
                cooldownProduct);
        long lockedProduct = product(jdbc, outletId, categoryId, taxId, "Locked " + suffix, 5, 0, null);
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost,
                    cost_basis, observed_at, sample_units)
                VALUES (?, ?, 6, 7, 8, 'AS_RECORDED', ?, 10)
                """, lockedProduct, outletId, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        price(jdbc, outletId, lockedProduct, 1, "10.00");
        inventory(jdbc, outletId, lockedProduct, 5);
        jdbc.update("""
                INSERT INTO product_price_lock (product_id, outlet_id, locked, reason, locked_by, locked_until)
                VALUES (?, ?, TRUE, 'Wait for supplier meeting', 7, ?)
                """, lockedProduct, outletId, Timestamp.from(Instant.now().plus(2, ChronoUnit.DAYS)));
        Long changeRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_price_change WHERE product_id = ?", Long.class, cooldownProduct);
        assertEquals(2L, changeRows);

        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(any())).thenReturn(MELBOURNE);
        CompetitorReferenceService market = mock(CompetitorReferenceService.class);
        when(market.forProducts(anyLong(), anyLong(), anyList())).thenAnswer(invocation -> {
            List<Long> ids = invocation.getArgument(2);
            List<Map<String, Object>> references = new ArrayList<>();
            for (Long id : ids) {
                if (id != landed && id != raiseWithinStep) continue;
                references.add(Map.of(
                        "productId", id,
                        "tiers", List.of(Map.of(
                                "quantity", 1,
                                "referenceUnitPrice", 20.0,
                                "gapPct", -0.30,
                                "sourceCount", 2,
                                "status", "OK"))));
            }
            return references;
        });
        PriceSuggestionService service = new PriceSuggestionService(jdbc, timezone, market,
                new PricingProperties());

        PriceSuggestionPage page = service.page(vendorId, outletId, TARGET, 0, 100, null);
        assertEquals(10, page.items().size());
        assertEquals(10, page.total());
        assertEquals("margin-review-v6", page.engineVersion());
        Map<Long, PriceSuggestionView> byId = page.items().stream()
                .collect(Collectors.toMap(PriceSuggestionView::id, Function.identity()));

        PriceSuggestionView land = byId.get(landed);
        assertNotNull(land);
        assertEquals("review_cost", land.status());
        assertTrue(land.reasonCodes().contains("RAISE_EXCEEDS_MAX_STEP"));
        assertEquals(42.0, land.soldUnits());
        assertEquals(12.0, land.onHand());
        assertEquals(10.0, land.currentPrice());
        assertEquals(8.0, land.cost());
        assertEquals("product_cost.landed_cost", land.costSource());
        assertEquals("EXCLUDES_GST", land.costBasis());
        assertEquals(10.0, land.costSampleUnits());
        assertNull(land.suggestedPrice());
        assertEquals(12.60, land.marginCandidatePrice());
        assertNotNull(land.suggestionId());
        assertNotNull(land.inputsHash());
        assertEquals("pr-" + land.inputsHash(), land.suggestionId());

        PriceSuggestionView withinStep = byId.get(raiseWithinStep);
        assertNotNull(withinStep);
        assertEquals("raise", withinStep.status());
        assertEquals(11.0, withinStep.currentPrice());
        assertEquals(12.60, withinStep.suggestedPrice());
        assertNotNull(withinStep.suggestionId());

        PriceSuggestionView negative = byId.get(negativeStock);
        // Existing engine semantics clamp negative inventory rows to zero in SQL
        // (GREATEST(quantity, 0)); keep that policy unchanged and pin the result.
        assertEquals(0.0, negative.onHand());
        assertEquals("review_cost", negative.status());
        assertTrue(negative.reasonCodes().contains("RAISE_EXCEEDS_MAX_STEP"));
        assertNull(negative.suggestedPrice());
        PriceSuggestionView fixed = byId.get(fixedPrice);
        assertEquals("fixed_price", fixed.status());
        assertNull(fixed.suggestedPrice());
        PriceSuggestionView missing = byId.get(noCost);
        assertEquals("missing_cost", missing.status());
        assertNull(missing.suggestedPrice());
        PriceSuggestionView percentage = byId.get(costPercentage);
        assertEquals("missing_cost", percentage.status());
        assertEquals(List.of("COST_PERCENTAGE_UNSUPPORTED"), percentage.reasonCodes());
        assertEquals("product_cost.average_cost", byId.get(averageFallback).costSource());
        assertEquals("product.cost", byId.get(catalogueFallback).costSource());
        PriceSuggestionView cooling = byId.get(cooldownProduct);
        assertEquals("review_cooldown", cooling.status());
        assertTrue(cooling.reasonCodes().contains("PRICE_CHANGE_COOLDOWN"));
        assertNull(cooling.suggestedPrice());
        assertNotNull(cooling.cooldownUntil());
        PriceSuggestionView locked = byId.get(lockedProduct);
        assertEquals("review_locked", locked.status());
        assertTrue(locked.reasonCodes().contains("MANUAL_PRICE_LOCK"));
        assertNull(locked.suggestedPrice());
        assertEquals(12.60, locked.marginCandidatePrice());

        PriceSuggestionPage again = service.page(vendorId, outletId, TARGET, 0, 100, null);
        assertEquals(land.suggestionId(), again.items().stream()
                .filter(item -> item.id() == landed).findFirst().orElseThrow().suggestionId());
        PriceSuggestionView single = service.suggestionForProduct(vendorId, outletId, landed, TARGET);
        assertEquals(land.suggestionId(), single.suggestionId());

        PriceSuggestionPage search = service.page(vendorId, outletId, TARGET, 0, 100, "Average fallback " + suffix);
        assertEquals(1, search.items().size());
        assertEquals(averageFallback, search.items().getFirst().id());
    }

    private static long product(JdbcTemplate jdbc, long outletId, long categoryId, long taxId, String name,
                                int productCost, int costPercentage, String sourceUpdatedAt) {
        return insert(jdbc, """
                INSERT INTO product (name, type, status, case_quantity, outlet_id, category_id, tax_rate_id,
                    cost, cost_percentage, shopfront_source_updated_at)
                VALUES (?, 'STANDARD', 'ACTIVE', 1, ?, ?, ?, ?, ?, ?) RETURNING id
                """, name, outletId, categoryId, taxId, new BigDecimal(productCost), costPercentage, sourceUpdatedAt);
    }

    private static void cost(JdbcTemplate jdbc, long outletId, long productId, double landed, String average) {
        jdbc.update("""
                INSERT INTO product_cost (product_id, outlet_id, cost, average_cost, landed_cost)
                VALUES (?, ?, ?, ?, ?)
                """, productId, outletId, landed, average == null ? null : new BigDecimal(average),
                landed);
    }

    private static void price(JdbcTemplate jdbc, long outletId, long productId, int quantity, String price) {
        jdbc.update("""
                INSERT INTO product_price (product_id, quantity, price, outlet_id)
                VALUES (?, ?, ?, ?)
                """, productId, quantity, new BigDecimal(price), outletId);
    }

    private static void inventory(JdbcTemplate jdbc, long outletId, long productId, int quantity) {
        jdbc.update("""
                INSERT INTO product_inventory (product_id, outlet_id, quantity) VALUES (?, ?, ?)
                """, productId, outletId, quantity);
    }

    private static void sale(JdbcTemplate jdbc, long outletId, long productId, LocalDate businessDate,
                             int quantity, String status, String refundReason, Long linkedSaleId) {
        long saleId = insert(jdbc, """
                INSERT INTO sale (status, total_price, outlet_id, business_date, refund_reason, linked_sale_id)
                VALUES (?, 100, ?, ?, ?, ?) RETURNING id
                """, status, outletId, Date.valueOf(businessDate), refundReason, linkedSaleId);
        jdbc.update("""
                INSERT INTO sale_item (sale_id, product_id, quantity, outlet_id) VALUES (?, ?, ?, ?)
                """, saleId, productId, quantity, outletId);
    }

    private static long insert(JdbcTemplate jdbc, String sql, Object... args) {
        Long id = jdbc.queryForObject(sql, Long.class, args);
        if (id == null) throw new IllegalStateException("insert returned no id");
        return id;
    }
}
