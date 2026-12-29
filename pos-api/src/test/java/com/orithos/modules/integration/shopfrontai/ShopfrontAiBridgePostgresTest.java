package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.integration.connector.ConnectorAdapterCatalog;
import com.orithos.modules.integration.connector.ConnectorCatalogImportService;
import com.orithos.modules.integration.connector.ConnectorReadinessService;
import com.orithos.modules.integration.connector.ConnectorSalesImportService;
import com.orithos.modules.integration.connector.ConnectorSecretCipher;
import com.orithos.modules.integration.connector.ConnectorService;
import com.orithos.modules.workspace.AiTrialService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL proof that the reused Shopfront crawler contract fills the
 * AI-only connector staging and promotes it into canonical AI facts.
 * Disabled unless ORITHOS_PG_TEST_URL points to a disposable test database.
 */
@EnabledIfEnvironmentVariable(named = "ORITHOS_PG_TEST_URL", matches = ".+")
class ShopfrontAiBridgePostgresTest {
    private static final ZoneId MELBOURNE = ZoneId.of("Australia/Melbourne");

    @Test
    void crawlerConnectionExportsProductsStockAndSalesIntoReadyAiFacts() throws Exception {
        String url = System.getenv("ORITHOS_PG_TEST_URL");
        String user = System.getenv().getOrDefault("ORITHOS_PG_TEST_USER", "postgres");
        String password = System.getenv().getOrDefault("ORITHOS_PG_TEST_PASSWORD", "postgres");
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration_shopfront_ai_connection.sql"));
        }
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(any())).thenReturn(MELBOURNE);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long vendorId = jdbc.queryForObject(
                "INSERT INTO vendor (name, subdomain, status) VALUES (?, ?, 'trial') RETURNING id",
                Long.class, "Shopfront Bridge " + suffix, "sfb" + suffix);
        long outletId = jdbc.queryForObject(
                "INSERT INTO outlet (vendor_id, name, workspace_mode) VALUES (?, 'Main Street', 'AI_ONLY') RETURNING id",
                Long.class, vendorId);
        jdbc.update("UPDATE vendor SET outlet_id = ? WHERE id = ?", outletId, vendorId);
        ConnectorReadinessService readiness = new ConnectorReadinessService(jdbc);
        AiTrialService trials = new AiTrialService(jdbc, readiness);
        trials.createForAiSignup(outletId, vendorId, Instant.now());

        String barcodeA = "BR-A-" + suffix;
        String barcodeB = "BR-B-" + suffix;
        FakeCrawler gateway = new FakeCrawler(mapper, barcodeA, barcodeB);
        LocalDate firstSaleDay = LocalDate.now(MELBOURNE).minusDays(80);
        LocalDate secondSaleDay = LocalDate.now(MELBOURNE).minusDays(2);
        gateway.sales = List.of(
                sale(mapper, "sale-a", firstSaleDay, "ext-a", 2, "24.99", "49.98", "4.54"),
                sale(mapper, "sale-b", secondSaleDay, "ext-b", 3, "12.00", "36.00", "3.27"));

        ConnectorService connectors = new ConnectorService(jdbc, mapper,
                new ConnectorAdapterCatalog(mapper),
                new ConnectorSecretCipher("", "", "", ""), null);
        ConnectorCatalogImportService catalogImport = new ConnectorCatalogImportService(jdbc);
        ConnectorSalesImportService salesImport = new ConnectorSalesImportService(jdbc, timezone);
        ShopfrontAiConnectionService connection = new ShopfrontAiConnectionService(jdbc, gateway, timezone, readiness);
        ShopfrontAiSyncService sync = new ShopfrontAiSyncService(jdbc, mapper, connectors,
                catalogImport, salesImport, trials, timezone, gateway);

        Map<String, Object> connected = connection.saveAndConnect(vendorId, outletId, 1L,
                "owner@example.test", "test-only-password", "sca");
        assertTrue((Boolean) connected.get("connected"));
        long sourceId = ((Number) connected.get("sourceId")).longValue();
        assertEquals("ai-" + vendorId + "-" + outletId, connected.get("crawlerStoreKey"));
        assertEquals("sca", connected.get("shopfrontVendor"));
        assertEquals("ACTIVE", jdbc.queryForObject(
                "SELECT status FROM connector_source WHERE id = ?", String.class, sourceId));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_credential WHERE source_id = ?", Integer.class, sourceId));
        assertFalse((Boolean) connection.view(vendorId, outletId).get("pending"));

        // 1) initial complete product + inventory snapshot.
        sync.tickForVendor(vendorId);
        assertNotNull(jdbc.queryForObject(
                "SELECT pending_job_id FROM shopfront_ai_connection WHERE source_id = ?", Long.class, sourceId));
        sync.tickForVendor(vendorId);
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_product WHERE source_id = ?", Integer.class, sourceId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_inventory_observation WHERE source_id = ?", Integer.class, sourceId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_product_link WHERE source_id = ?", Integer.class, sourceId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM product WHERE outlet_id = ? AND status = 'ACTIVE'",
                Integer.class, outletId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_barcode WHERE outlet_id = ?", Integer.class, outletId));
        Map<String, Object> afterSnapshot = readiness.readiness(sourceId, vendorId, outletId);
        assertEquals("PARTIAL", ((ConnectorReadinessService.AdviceReadiness)
                afterSnapshot.get("inventoryAdvice")).level());
        Map<?, ?> progressAfterSnapshot = (Map<?, ?>) afterSnapshot.get("sync");
        assertEquals("backfilling", progressAfterSnapshot.get("stage"));
        assertEquals(Boolean.TRUE, progressAfterSnapshot.get("initialSnapshotDone"));
        assertEquals(Boolean.FALSE, progressAfterSnapshot.get("initialSalesDone"));
        assertTrue(progressAfterSnapshot.containsKey("pendingKind"));
        assertNotNull(progressAfterSnapshot.get("lastCompletedAt"));
        assertNotNull(progressAfterSnapshot.get("nextRunAt"));

        // 2) the queued 90-day sales backfill, followed by automatic promotion.
        sync.tickForVendor(vendorId);
        sync.tickForVendor(vendorId);
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sale WHERE outlet_id = ? AND source_system = ?
                """, Integer.class, outletId, "connector:" + sourceId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sale_payment p JOIN sale s ON s.id = p.sale_id
                 WHERE s.outlet_id = ? AND s.source_system = ?
                """, Integer.class, outletId, "connector:" + sourceId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM register_session WHERE outlet_id = ?
                """, Integer.class, outletId));
        Map<String, Object> state = connection.view(vendorId, outletId);
        assertEquals(Boolean.TRUE, state.get("initialSalesDone"));
        assertNotNull(state.get("lastSuccessAt"));
        assertNull(state.get("pendingJobId"));
        assertEquals("TRIAL", trials.describe(outletId, vendorId).status());

        Map<String, Object> ready = readiness.readiness(sourceId, vendorId, outletId);
        assertEquals("READY", ((ConnectorReadinessService.AdviceReadiness) ready.get("inventoryAdvice")).level());
        assertEquals("READY", ((ConnectorReadinessService.AdviceReadiness) ready.get("pricingAdvice")).level());
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ready.get("sales")).get("completeSalesSyncAvailable"));
        assertTrue(((Number) ((Map<?, ?>) ready.get("sales")).get("coverageDays")).intValue() >= 56);
        assertEquals(5, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_import_run WHERE source_id = ? AND status = 'COMPLETED'",
                Integer.class, sourceId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_barcode WHERE outlet_id = ? AND code = ?",
                Integer.class, outletId, barcodeA));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM connector_run WHERE source_id = ? AND status = 'SUCCEEDED'",
                Integer.class, sourceId));
    }

    private static ObjectNode sale(ObjectMapper mapper, String id, LocalDate day, String productId,
                                   int quantity, String unitPrice, String lineTotal, String tax) {
        ObjectNode sale = mapper.createObjectNode();
        sale.put("externalId", id);
        sale.put("occurredAt", day.atTime(12, 0).atZone(MELBOURNE).toOffsetDateTime().toString());
        sale.put("status", "COMPLETED");
        sale.put("total", lineTotal);
        sale.put("tax", tax);
        sale.put("currency", "AUD");
        ArrayNode lines = sale.putArray("lines");
        ObjectNode line = lines.addObject();
        line.put("lineKey", "line-" + id);
        line.put("externalProductId", productId);
        line.put("name", productId);
        line.put("quantity", quantity);
        line.put("unitPrice", unitPrice);
        line.put("lineTotal", lineTotal);
        line.put("tax", tax);
        return sale;
    }

    private static final class FakeCrawler implements ShopfrontCrawlerGateway {
        private final ObjectMapper mapper;
        private final String barcodeA;
        private final String barcodeB;
        private final AtomicLong jobs = new AtomicLong(7000);
        private long lastJob;
        private long lastJobId;
        private List<ObjectNode> sales = new ArrayList<>();

        private FakeCrawler(ObjectMapper mapper, String barcodeA, String barcodeB) {
            this.mapper = mapper;
            this.barcodeA = barcodeA;
            this.barcodeB = barcodeB;
        }

        @Override public void ensureAiStore(String storeKey, String timezone, String shopfrontVendor) {}
        @Override public void saveWebSession(String storeKey, String username, String password) {}
        @Override public JsonNode probeWebSession(String storeKey) {
            return mapper.createObjectNode().put("status", "ok").put("outlet_count", 1);
        }
        @Override public long triggerSourceOnlySync(String storeKey, LocalDate fromDate, LocalDate toDate,
                                                   boolean fullInventorySnapshot) {
            lastJob = jobs.incrementAndGet();
            return lastJob;
        }
        @Override public JsonNode syncStatus(String storeKey) {
            ObjectNode root = mapper.createObjectNode();
            ArrayNode data = root.putArray("data");
            ObjectNode job = data.addObject();
            job.put("id", lastJob);
            job.put("status", "completed");
            return root;
        }
        @Override public JsonNode exportProducts(String storeKey, int page, int size) {
            ObjectNode root = mapper.createObjectNode();
            ArrayNode data = root.putArray("data");
            if (page == 1) {
                data.add(product("ext-a", barcodeA, "24.99", "13.50"));
                data.add(product("ext-b", barcodeB, "12.00", "6.25"));
            }
            root.putObject("pagination").put("page", page).put("size", size).put("total", 2);
            return root;
        }
        @Override public JsonNode exportInventory(String storeKey) {
            ObjectNode root = mapper.createObjectNode();
            ArrayNode data = root.putArray("data");
            ObjectNode a = data.addObject();
            a.put("externalId", "ext-a"); a.put("outletExternalId", "main"); a.put("quantity", "7.5");
            ObjectNode b = data.addObject();
            b.put("externalId", "ext-b"); b.put("outletExternalId", "main"); b.put("quantity", "3");
            root.put("complete", true);
            return root;
        }
        @Override public JsonNode exportSales(String storeKey, LocalDate fromDate, LocalDate toDate,
                                              int page, int size) {
            ObjectNode root = mapper.createObjectNode();
            ArrayNode data = root.putArray("data");
            List<ObjectNode> matching = new ArrayList<>();
            for (ObjectNode item : sales) {
                LocalDate day = LocalDate.parse(item.get("occurredAt").asText().substring(0, 10));
                if (!day.isBefore(fromDate) && !day.isAfter(toDate)) matching.add(item);
            }
            if (page == 1) matching.forEach(data::add);
            root.putObject("pagination").put("page", page).put("size", size).put("total", matching.size());
            return root;
        }
        private ObjectNode product(String id, String barcode, String price, String cost) {
            return mapper.createObjectNode().put("externalId", id).put("sku", "SKU-" + id)
                    .put("barcode", barcode).put("name", id).put("price", price).put("cost", cost)
                    .put("taxRate", "10").put("currency", "AUD");
        }
    }
}
