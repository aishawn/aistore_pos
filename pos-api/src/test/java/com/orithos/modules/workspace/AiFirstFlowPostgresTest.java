package com.orithos.modules.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.integration.connector.ConnectorCatalogImportService;
import com.orithos.modules.integration.connector.ConnectorReadinessService;
import com.orithos.modules.integration.connector.ConnectorSalesImportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL service-level check for the AI-first -> cutover flow.
 * Disabled unless ORITHOS_PG_TEST_URL points to a disposable local database
 * that already has schema.sql and the workspace migrations loaded.
 */
@EnabledIfEnvironmentVariable(named = "ORITHOS_PG_TEST_URL", matches = ".+")
class AiFirstFlowPostgresTest {
    private static final ZoneId MELBOURNE = ZoneId.of("Australia/Melbourne");
    private static final String SOURCE_ADAPTER = "generic-portal";

    @Test
    void authorizedImportReadinessTrialPreviewCutoverAndUndoWorkAgainstPostgres() {
        String url = System.getenv("ORITHOS_PG_TEST_URL");
        String user = System.getenv().getOrDefault("ORITHOS_PG_TEST_USER", "postgres");
        String password = System.getenv().getOrDefault("ORITHOS_PG_TEST_PASSWORD", "postgres");
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        // The scheduler scans all due activations in the disposable test database.
        // Cancel leftovers from an interrupted earlier test run so due counts stay deterministic.
        jdbc.update("""
                UPDATE pos_activation SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP
                 WHERE status IN ('PREVIEWED', 'SCHEDULED')
                """);
        ConnectorCatalogImportService catalog = new ConnectorCatalogImportService(jdbc);
        ConnectorReadinessService readiness = new ConnectorReadinessService(jdbc);
        AiTrialService trials = new AiTrialService(jdbc, readiness);
        AuthorityEpochService authority = new AuthorityEpochService(jdbc);
        PosActivationService activation = new PosActivationService(jdbc, authority, new ObjectMapper().findAndRegisterModules());
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.zoneForVendor(org.mockito.ArgumentMatchers.any())).thenReturn(MELBOURNE);
        ConnectorSalesImportService salesImport = new ConnectorSalesImportService(jdbc, timezone);

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long vendorId = jdbc.queryForObject(
                "INSERT INTO vendor (name, subdomain, status) VALUES (?, ?, 'trial') RETURNING id",
                Long.class, "AI First Flow " + suffix, "aif" + suffix);
        long outletId = jdbc.queryForObject(
                "INSERT INTO outlet (vendor_id, name, workspace_mode) VALUES (?, 'Main Street', 'AI_ONLY') RETURNING id",
                Long.class, vendorId);
        jdbc.update("UPDATE vendor SET outlet_id = ? WHERE id = ?", outletId, vendorId);
        Instant now = Instant.now();
        trials.createForAiSignup(outletId, vendorId, now);
        assertEquals("NOT_STARTED", trials.describe(outletId, vendorId).status());

        long sourceId = insertSource(jdbc, vendorId, outletId, "Test POS");
        long otherSourceId = insertSource(jdbc, vendorId, outletId, "Second POS");
        long productA = insertProduct(jdbc, outletId, "Test Beer A " + suffix);
        long productB = insertProduct(jdbc, outletId, "Test Beer B " + suffix);
        Timestamp nowTs = Timestamp.from(now);
        LocalDate firstDay = LocalDate.now(MELBOURNE).minusDays(70);
        LocalDate lastDay = LocalDate.now(MELBOURNE).minusDays(1);

        long runId = jdbc.queryForObject("""
                INSERT INTO connector_run (source_id, vendor_id, outlet_id, run_trigger, status, attempt,
                    available_at, started_at, finished_at, created_at, updated_at, summary)
                VALUES (?, ?, ?, 'MANUAL', 'SUCCEEDED', 1, ?, ?, ?, ?, ?, ?::jsonb)
                RETURNING id
                """, Long.class, sourceId, vendorId, outletId, nowTs, nowTs, nowTs, nowTs, nowTs,
                "{\"products\":{\"records\":2,\"complete\":true},\"inventory\":{\"records\":2,\"complete\":true},\"sales\":{\"records\":2,\"complete\":true}}");
        insertStagedProduct(jdbc, sourceId, runId, productA, "ext-a", "24.99", "13.50", "10", nowTs);
        insertStagedProduct(jdbc, sourceId, runId, productB, "ext-b", "12.00", "6.25", "10", nowTs);
        jdbc.update("""
                INSERT INTO connector_inventory_observation (source_id, external_product_id, outlet_external_id,
                    quantity, observed_at_raw, run_id, fetched_at, updated_at)
                VALUES (?, 'ext-a', 'main', 7.5, ?, ?, ?, ?), (?, 'ext-b', 'main', 3, ?, ?, ?, ?)
                """, sourceId, firstDay.toString(), runId, nowTs, nowTs,
                sourceId, firstDay.toString(), runId, nowTs, nowTs);
        jdbc.update("""
                INSERT INTO connector_sale (source_id, external_id, occurred_at_raw, status, total, tax, currency,
                    run_id, fetched_at, created_at, updated_at)
                VALUES (?, 'sale-1', ?, 'PAID', 48.00, 4.36, 'AUD', ?, ?, ?, ?), (?, 'sale-2', ?, 'COMPLETED', 36.00, 3.27, 'AUD', ?, ?, ?, ?)
                """, sourceId, firstDay + "T12:00:00+10:00", runId, nowTs, nowTs, nowTs,
                sourceId, lastDay + "T12:00:00+11:00", runId, nowTs, nowTs, nowTs);
        jdbc.update("""
                INSERT INTO connector_sale_line (source_id, sale_external_id, line_key, external_product_id, name,
                    quantity, unit_price, line_total, tax, run_id, fetched_at)
                VALUES (?, 'sale-1', '1', 'ext-a', 'Test Beer A', 2, 24.99, 48.00, 4.36, ?, ?),
                       (?, 'sale-2', '1', 'ext-b', 'Test Beer B', 3, 12.00, 36.00, 3.27, ?, ?)
                """, sourceId, runId, nowTs, sourceId, runId, nowTs);
        jdbc.update("""
                INSERT INTO connector_import_run (source_id, vendor_id, outlet_id, dataset, source_run_id,
                    status, matched, applied, unmatched, skipped, created_at, finished_at)
                VALUES (?, ?, ?, 'inventory', ?, 'COMPLETED', 2, 2, 0, 0, ?, ?)
                """, sourceId, vendorId, outletId, runId, nowTs, nowTs);
        jdbc.update("""
                INSERT INTO product_inventory (product_id, outlet_id, quantity) VALUES (?, ?, 999), (?, ?, 999)
                """, productA, outletId, productB, outletId);

        AuthorityEpochService.EpochView external = authority.claimExternalAuthority(vendorId, outletId, sourceId);
        assertEquals("EXTERNAL_POS", external.kind());
        BusinessException secondSource = assertThrows(BusinessException.class,
                () -> authority.claimExternalAuthority(vendorId, outletId, otherSourceId));
        assertTrue(secondSource.getMessage().contains("single active system of record"));
        assertEquals(sourceId, authority.activeForOutlet(vendorId, outletId).connectorSourceId());

        Map<String, Object> catalogResult = catalog.importProducts(sourceId, vendorId, outletId, null);
        assertEquals(2, ((Number) catalogResult.get("applied")).intValue());
        assertEquals(2, ((Number) catalogResult.get("activated")).intValue());
        Map<String, Object> productRow = jdbc.queryForMap(
                "SELECT cost, tax_rate_id, status FROM product WHERE id = ?", productA);
        assertEquals(0, new BigDecimal("13.50").compareTo((BigDecimal) productRow.get("cost")));
        assertNotNull(productRow.get("tax_rate_id"));
        assertEquals("ACTIVE", productRow.get("status"));
        assertEquals(0, new BigDecimal("24.99").compareTo(jdbc.queryForObject(
                "SELECT price FROM product_price WHERE product_id = ? AND outlet_id = ?", BigDecimal.class, productA, outletId)));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM tax_rate WHERE outlet_id = ? AND amount = 10.0000", Integer.class, outletId));
        Map<String, Object> catalogRerun = catalog.importProducts(sourceId, vendorId, outletId, null);
        assertEquals(2, ((Number) catalogRerun.get("applied")).intValue());
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_price WHERE outlet_id = ?", Integer.class, outletId));

        Map<String, Object> salesResult = salesImport.importSales(sourceId, vendorId, outletId, null);
        assertEquals(2, ((Number) salesResult.get("applied")).intValue());
        assertEquals(2, ((Number) salesResult.get("created")).intValue());
        assertEquals(0, ((Number) salesResult.get("updated")).intValue());
        String sourceSystem = "connector:" + sourceId;
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM sale WHERE outlet_id = ? AND source_system = ?", Integer.class, outletId, sourceSystem));
        Map<String, Object> salesRerun = salesImport.importSales(sourceId, vendorId, outletId, null);
        assertEquals(0, ((Number) salesRerun.get("created")).intValue());
        assertEquals(2, ((Number) salesRerun.get("updated")).intValue());
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM sale WHERE outlet_id = ? AND source_system = ?", Integer.class, outletId, sourceSystem));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM sale_payment sp JOIN sale s ON s.id = sp.sale_id WHERE s.outlet_id = ? AND s.source_system = ?",
                Integer.class, outletId, sourceSystem));
        assertEquals(0, new BigDecimal("999").compareTo(jdbc.queryForObject(
                "SELECT quantity FROM product_inventory WHERE product_id = ? AND outlet_id = ?", BigDecimal.class, productA, outletId)));

        Map<String, Object> readinessMap = readiness.readiness(sourceId, vendorId, outletId);
        ConnectorReadinessService.AdviceReadiness inventoryAdvice =
                (ConnectorReadinessService.AdviceReadiness) readinessMap.get("inventoryAdvice");
        ConnectorReadinessService.AdviceReadiness pricingAdvice =
                (ConnectorReadinessService.AdviceReadiness) readinessMap.get("pricingAdvice");
        assertTrue(inventoryAdvice.ready(), inventoryAdvice.reasons().toString());
        assertTrue(pricingAdvice.ready(), pricingAdvice.reasons().toString());
        trials.maybeStartTrial(outletId, vendorId);
        AiTrialService.TrialView trial = trials.describe(outletId, vendorId);
        assertEquals("TRIAL", trial.status());
        assertTrue(trial.canUseAi());
        assertNotNull(trial.trialEndsAt());
        assertTrue(trial.daysRemaining() > 0);

        Map<String, Object> preview = activation.preview(vendorId, outletId, null);
        long activationId = ((Number) preview.get("id")).longValue();
        Map<?, ?> preflight = (Map<?, ?>) preview.get("preflight");
        assertEquals(true, preflight.get("canExecute"), String.valueOf(preflight.get("blockers")));
        assertEquals(2, ((Number) preflight.get("openingStockProducts")).intValue());

        Instant scheduledFor = Instant.now().plusSeconds(60);
        Map<String, Object> scheduled = activation.schedule(activationId, vendorId, outletId, scheduledFor);
        assertEquals("SCHEDULED", scheduled.get("status"));
        assertNotNull(scheduled.get("scheduledFor"));
        assertTrue(activation.dueScheduled(scheduledFor.plusSeconds(1), 20).stream()
                .anyMatch(item -> item.id() == activationId));
        PosActivationScheduler scheduler = new PosActivationScheduler(activation, true);
        PosActivationScheduler.Result firstRun = scheduler.executeDue(scheduledFor.plusSeconds(1));
        assertEquals(1, firstRun.live());
        assertEquals(0, firstRun.failed());
        Map<String, Object> live = activation.get(activationId, vendorId, outletId);
        assertEquals("LIVE", live.get("status"));
        assertEquals("POS_ENABLED", jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ?", String.class, outletId));
        assertEquals("ORITHOS_NATIVE", authority.activeForOutlet(vendorId, outletId).kind());
        assertEquals("ORITHOS_NATIVE", authority.requireNativeAuthority(vendorId, outletId).kind());
        assertEquals("PAUSED", jdbc.queryForObject("SELECT status FROM connector_source WHERE id = ?", String.class, sourceId));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM pos_opening_stock WHERE activation_id = ?", Integer.class, activationId));
        assertEquals(0, new BigDecimal("7.5").compareTo(jdbc.queryForObject(
                "SELECT quantity FROM product_inventory WHERE product_id = ? AND outlet_id = ?", BigDecimal.class, productA, outletId)));
        assertEquals(0, new BigDecimal("3").compareTo(jdbc.queryForObject(
                "SELECT quantity FROM product_inventory WHERE product_id = ? AND outlet_id = ?", BigDecimal.class, productB, outletId)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM register WHERE outlet_id = ? AND deleted_at IS NULL", Integer.class, outletId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payment_method WHERE outlet_id = ? AND deleted_at IS NULL", Integer.class, outletId));
        PosActivationService.UndoStatus undoStatus = activation.undoStatus(vendorId, outletId);
        assertTrue(undoStatus.available(), String.valueOf(undoStatus.reason()));
        assertEquals(null, undoStatus.reason());

        Map<String, Object> undone = activation.undo(activationId, vendorId, outletId, null);
        assertEquals("UNDONE", undone.get("status"));
        assertEquals("AI_ONLY", jdbc.queryForObject("SELECT workspace_mode FROM outlet WHERE id = ?", String.class, outletId));
        assertEquals("EXTERNAL_POS", authority.activeForOutlet(vendorId, outletId).kind());
        assertEquals(sourceId, authority.activeForOutlet(vendorId, outletId).connectorSourceId());
        assertThrows(BusinessException.class, () -> authority.requireNativeAuthority(vendorId, outletId));
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM connector_source WHERE id = ?", String.class, sourceId));
        assertFalse(activation.undoStatus(vendorId, outletId).available());

        // A scheduled cutover that becomes stale before it runs must fail closed and record why.
        Map<String, Object> stalePreview = activation.preview(vendorId, outletId, null);
        long staleActivationId = ((Number) stalePreview.get("id")).longValue();
        Instant staleDue = Instant.now().plusSeconds(60);
        activation.schedule(staleActivationId, vendorId, outletId, staleDue);
        Timestamp refreshTs = Timestamp.from(Instant.now());
        long refreshedRunId = jdbc.queryForObject("""
                INSERT INTO connector_run (source_id, vendor_id, outlet_id, run_trigger, status, attempt,
                    available_at, started_at, finished_at, created_at, updated_at, summary)
                VALUES (?, ?, ?, 'SCHEDULED', 'SUCCEEDED', 1, ?, ?, ?, ?, ?, ?::jsonb)
                RETURNING id
                """, Long.class, sourceId, vendorId, outletId, refreshTs, refreshTs, refreshTs, refreshTs, refreshTs,
                "{\"inventory\":{\"records\":2,\"complete\":true}}");
        // Observed staging holds the latest snapshot per source+product+location, so the new
        // complete run replaces run_id on those rows rather than adding duplicate rows.
        jdbc.update("""
                UPDATE connector_inventory_observation
                   SET run_id = ?, fetched_at = ?, updated_at = ?
                 WHERE source_id = ? AND run_id = ?
                """, refreshedRunId, refreshTs, refreshTs, sourceId, runId);
        PosActivationScheduler.Result staleRun = scheduler.executeDue(staleDue.plusSeconds(1));
        assertEquals(1, staleRun.failed());
        assertEquals(0, staleRun.live());
        Map<String, Object> failedView = activation.get(staleActivationId, vendorId, outletId);
        assertEquals("FAILED", failedView.get("status"));
        assertTrue(String.valueOf(failedView.get("failureMessage")).contains("Stock has been refreshed"));
        assertEquals("AI_ONLY", jdbc.queryForObject("SELECT workspace_mode FROM outlet WHERE id = ?", String.class, outletId));

        Map<String, Object> secondPreview = activation.preview(vendorId, outletId, null);
        long secondActivationId = ((Number) secondPreview.get("id")).longValue();
        Map<String, Object> previewPreflight = (Map<String, Object>) secondPreview.get("preflight");
        assertEquals(Boolean.TRUE, previewPreflight.get("canExecute"), String.valueOf(previewPreflight.get("blockers")));
        activation.execute(secondActivationId, vendorId, outletId, null);
        jdbc.update("""
                INSERT INTO sale (outlet_id, status, total_price, total_quantity, created_at, updated_at)
                VALUES (?, 'COMPLETED', 24.99, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, outletId);
        BusinessException blockedUndo = assertThrows(BusinessException.class,
                () -> activation.undo(secondActivationId, vendorId, outletId, null));
        assertTrue(blockedUndo.getMessage().contains("native sales"));
        assertEquals("POS_ENABLED", jdbc.queryForObject("SELECT workspace_mode FROM outlet WHERE id = ?", String.class, outletId));
        PosActivationService.UndoStatus afterSale = activation.undoStatus(vendorId, outletId);
        assertFalse(afterSale.available());
        assertTrue(afterSale.reason().contains("native sales"));
    }

    private long insertSource(JdbcTemplate jdbc, long vendorId, long outletId, String name) {
        return jdbc.queryForObject("""
                INSERT INTO connector_source (vendor_id, outlet_id, name, adapter_key, adapter_version, strategy,
                    base_url, datasets, interval_minutes, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, 1, 'http-session', 'https://example.invalid', '["products","inventory","sales"]'::jsonb,
                    60, 'DRAFT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class, vendorId, outletId, name, SOURCE_ADAPTER);
    }

    private long insertProduct(JdbcTemplate jdbc, long outletId, String name) {
        return jdbc.queryForObject("""
                INSERT INTO product (name, type, status, case_quantity, track_inventory, outlet_id)
                VALUES (?, 'NORMAL', 'NOT_ACTIVE', 1, 1, ?) RETURNING id
                """, Long.class, name, outletId);
    }

    private void insertStagedProduct(JdbcTemplate jdbc, long sourceId, long runId, long productId,
                                     String externalId, String price, String cost, String taxRate, Timestamp now) {
        jdbc.update("""
                INSERT INTO connector_product (source_id, external_id, name, price, cost, tax_rate, currency,
                    raw_payload, run_id, fetched_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'AUD', '{}'::jsonb, ?, ?, ?, ?)
                """, sourceId, externalId, "Staged " + externalId, new BigDecimal(price), new BigDecimal(cost),
                new BigDecimal(taxRate), runId, now, now, now);
        jdbc.update("""
                INSERT INTO connector_product_link (source_id, external_product_id, product_id, confirmed_at)
                VALUES (?, ?, ?, ?)
                """, sourceId, externalId, productId, now);
    }
}
