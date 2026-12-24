package com.orithos.tenant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Transactional dry-run against the real PostgreSQL schema. Enabled only when
 * the operator sets SAMPLE_SEED_SMOKE_ENV_FILE to a local .env path. Everything
 * (schema additions, fixture tenant and seed) is rolled back; no business rows
 * persist. Sequence values may advance regardless of rollback.
 */
@EnabledIfEnvironmentVariable(named = "SAMPLE_SEED_SMOKE_ENV_FILE", matches = ".+")
class SampleDataSeederDatabaseSmokeTest {

    @Test
    void seedAndResetWorkOnTheRealSchemaAndRollBack() throws Exception {
        String raw = readUrl(Path.of(System.getenv("SAMPLE_SEED_SMOKE_ENV_FILE")));
        URI uri = URI.create(raw.startsWith("postgresql://") ? "http://" + raw.substring("postgresql://".length()) : raw);
        String userInfo = uri.getUserInfo();
        String user = URLDecoder.decode(userInfo.split(":", 2)[0], StandardCharsets.UTF_8);
        String password = URLDecoder.decode(userInfo.split(":", 2)[1], StandardCharsets.UTF_8);
        String jdbcUrl = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + uri.getPath()
                + (uri.getQuery() != null ? "?" + uri.getQuery() : "");
        DriverManagerDataSource ds = new DriverManagerDataSource(jdbcUrl, user, password);
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        SampleDataSeeder seeder = new SampleDataSeeder(jdbc, new ObjectMapper());
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setTimeout(240);
        Map<String, Object> evidence = new LinkedHashMap<>();

        tx.executeWithoutResult(status -> {
            try {
                jdbc.execute("SET LOCAL statement_timeout = '180s'");
                // Apply the same idempotent migration inside this transaction only.
                jdbc.execute("ALTER TABLE vendor ADD COLUMN IF NOT EXISTS initial_data_mode VARCHAR(16) NOT NULL DEFAULT 'empty'");
                jdbc.execute("""
                        CREATE TABLE IF NOT EXISTS tenant_sample_seed (
                            vendor_id BIGINT PRIMARY KEY,
                            outlet_id BIGINT NOT NULL,
                            status VARCHAR(16) NOT NULL,
                            dataset_key VARCHAR(64) NOT NULL,
                            dataset_version VARCHAR(80) NOT NULL,
                            source_store_key VARCHAR(32) NOT NULL,
                            seeded_at TIMESTAMP NULL,
                            seeded_by BIGINT NULL,
                            stats_json TEXT NULL,
                            last_error TEXT NULL,
                            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                        )""");

                Integer beforeProducts = jdbc.queryForObject("SELECT COUNT(*) FROM product", Integer.class);
                Integer beforeSales = jdbc.queryForObject("SELECT COUNT(*) FROM sale", Integer.class);
                Integer beforeVendors = jdbc.queryForObject("SELECT COUNT(*) FROM vendor", Integer.class);

                Long vendorId = jdbc.queryForObject(
                        "INSERT INTO vendor (name, subdomain, status, url, outlet_id, dummy_data_requested, initial_data_mode) "
                                + "VALUES ('Smoke Sample Store', 'smoke-sample-test-txn', 'trial', 'https://smoke.invalid', 1, 1, 'sample') RETURNING id",
                        Long.class);
                Long outletId = jdbc.queryForObject(
                        "INSERT INTO outlet (vendor_id, name) VALUES (?, 'Smoke Sample Outlet') RETURNING id", Long.class, vendorId);
                jdbc.update("INSERT INTO register (name, outlet_id, invoice_number, closed) VALUES ('Register #1', ?, '1000', 1)", outletId);
                jdbc.update("INSERT INTO tax_rate (outlet_id, name, amount, is_default) VALUES (?, 'GST', 10, 1)", outletId);
                jdbc.update("INSERT INTO payment_method (outlet_id, name, type) VALUES (?, 'Cash', 'CASH')", outletId);

                long seedStarted = System.nanoTime();
                Map<String, Object> stats = seeder.seedNewTenant(vendorId, outletId, 1L);
                evidence.put("seedSeconds", Math.round((System.nanoTime() - seedStarted) / 100_000_000.0) / 10.0);
                @SuppressWarnings("unchecked")
                Map<String, Object> counts = (Map<String, Object>) stats.get("counts");
                evidence.put("seedCounts", counts);
                int expectedProducts = ((Number) counts.get("products")).intValue();
                int expectedSales = ((Number) counts.get("sales")).intValue();
                int expectedItems = ((Number) counts.get("saleItems")).intValue();
                int expectedPayments = ((Number) counts.get("salePayments")).intValue();
                int expectedBarcodes = ((Number) counts.get("productBarcodes")).intValue();
                assertEquals(expectedProducts, jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(expectedSales, jdbc.queryForObject("SELECT COUNT(*) FROM sale WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(expectedItems, jdbc.queryForObject("SELECT COUNT(*) FROM sale_item WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(expectedPayments, jdbc.queryForObject("SELECT COUNT(*) FROM sale_payment WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(((Number) counts.get("productPrices")).intValue(), jdbc.queryForObject("SELECT COUNT(*) FROM product_price WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(expectedBarcodes, jdbc.queryForObject("SELECT COUNT(*) FROM product_barcode WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(((Number) counts.get("customers")).intValue(), jdbc.queryForObject("SELECT COUNT(*) FROM customer WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(((Number) counts.get("suppliers")).intValue(), jdbc.queryForObject("SELECT COUNT(*) FROM supplier WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tenant_sample_seed WHERE vendor_id=? AND status='SEEDED'", Integer.class, vendorId));

                // Cross-record linkage and anonymous shape assertions.
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product_price p WHERE p.outlet_id=? AND NOT EXISTS (SELECT 1 FROM product x WHERE x.id=p.product_id AND x.outlet_id=p.outlet_id)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sale_item i WHERE i.outlet_id=? AND NOT EXISTS (SELECT 1 FROM sale s WHERE s.id=i.sale_id AND s.outlet_id=i.outlet_id)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sale_item i WHERE i.outlet_id=? AND i.product_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM product p WHERE p.id=i.product_id AND p.outlet_id=i.outlet_id)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sale_payment p WHERE p.outlet_id=? AND NOT EXISTS (SELECT 1 FROM sale s WHERE s.id=p.sale_id AND s.outlet_id=p.outlet_id)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product_price p WHERE p.outlet_id=? AND p.price IS NULL", Integer.class, outletId));
                String customerCodePrefix = "SAMPLE-" + vendorId + "-C-";
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM customer WHERE outlet_id=? AND (name NOT LIKE 'Sample customer %' OR code NOT LIKE ? OR email IS NOT NULL OR phone IS NOT NULL)", Integer.class, outletId, customerCodePrefix + "%"));
                // This unique code is global, so two tenants must never receive the same sample code.
                assertEquals(((Number) counts.get("customers")).intValue(), jdbc.queryForObject("SELECT COUNT(DISTINCT code) FROM customer WHERE code LIKE 'SAMPLE-%-C-%'", Integer.class));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier WHERE outlet_id=? AND (name NOT LIKE 'Sample supplier %' OR business_number IS NOT NULL OR account_number IS NOT NULL OR contact_id IS NOT NULL)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sale WHERE outlet_id=? AND (source_system IS DISTINCT FROM 'sample_seed' OR external_id IS NOT NULL OR source_store_key IS NOT NULL OR invoice_id IS NOT NULL OR note IS NOT NULL OR client_id IS NOT NULL)", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sale_payment WHERE outlet_id=? AND (external_payment_id IS NOT NULL OR receipt IS NOT NULL OR meta_data IS NOT NULL)", Integer.class, outletId));
                // shopfront_managed mirrors the source flag because the unique product-name index excludes
                // those imported products (the snapshot intentionally keeps real duplicate-name products).
                // No sync pointer or confirmation marker is carried over.
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE outlet_id=? AND (shopfront_source_updated_at IS NOT NULL OR shopfront_catalog_confirmed IS NOT NULL)", Integer.class, outletId));

                Long shift = ((Number) stats.get("appliedDateShiftDays")).longValue();
                java.time.LocalDate anchor = java.time.LocalDate.parse(stats.get("anchorBusinessDate").toString());
                assertEquals(java.time.LocalDate.now(java.time.ZoneId.of("Australia/Melbourne")), anchor.plusDays(shift));
                assertTrue(jdbc.queryForObject("SELECT COUNT(DISTINCT status) FROM sale WHERE outlet_id=?", Integer.class, outletId) >= 3);

                // Mutate the sample, like a user performing CRUD, then restore baseline.
                jdbc.update("UPDATE product SET name='User edited sample name' WHERE id=(SELECT MIN(id) FROM product WHERE outlet_id=?)", outletId);
                jdbc.update("UPDATE product_inventory SET quantity=999 WHERE product_id=(SELECT MIN(id) FROM product WHERE outlet_id=?)", outletId);
                jdbc.update("DELETE FROM product_barcode WHERE id=(SELECT MIN(id) FROM product_barcode WHERE outlet_id=?)", outletId);
                jdbc.update("INSERT INTO sale (outlet_id, status, total_price, source_system) VALUES (?, 'COMPLETED', 1, 'sample_seed')", outletId);

                long resetStarted = System.nanoTime();
                seeder.resetToBaseline(vendorId, outletId, 1L);
                evidence.put("resetSeconds", Math.round((System.nanoTime() - resetStarted) / 100_000_000.0) / 10.0);
                assertEquals(expectedProducts, jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE outlet_id=? AND name='User edited sample name'", Integer.class, outletId));
                assertEquals(expectedSales, jdbc.queryForObject("SELECT COUNT(*) FROM sale WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(expectedBarcodes, jdbc.queryForObject("SELECT COUNT(*) FROM product_barcode WHERE outlet_id=?", Integer.class, outletId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product_inventory WHERE outlet_id=? AND quantity=999", Integer.class, outletId));
                assertEquals("SEEDED", jdbc.queryForObject("SELECT status FROM tenant_sample_seed WHERE vendor_id=?", String.class, vendorId));

                // No other tenant's data may have changed.
                assertEquals(beforeProducts, jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE outlet_id<>?", Integer.class, outletId));
                assertEquals(beforeSales, jdbc.queryForObject("SELECT COUNT(*) FROM sale WHERE outlet_id<>?", Integer.class, outletId));
                assertEquals(beforeVendors + 1, jdbc.queryForObject("SELECT COUNT(*) FROM vendor", Integer.class));
                evidence.put("result", "PASS");

                System.out.println("SAMPLE_SEED_SMOKE " + evidence);
            } catch (Exception e) {
                throw new IllegalStateException("Sample seed database smoke failed", e);
            } finally {
                status.setRollbackOnly();
            }
        });

        // Verify the dry run really rolled back.
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM vendor WHERE subdomain='smoke-sample-test-txn'", Integer.class));
        assertTrue(evidence.get("result").equals("PASS"));
    }

    private static String readUrl(Path envFile) throws Exception {
        List<String> lines = Files.readAllLines(envFile);
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("POSTGRESQL_URL=")) continue;
            String value = trimmed.substring("POSTGRESQL_URL=".length()).trim();
            if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) {
                value = value.substring(1, value.length() - 1);
            }
            return value;
        }
        throw new IllegalStateException("POSTGRESQL_URL missing from env file");
    }
}
