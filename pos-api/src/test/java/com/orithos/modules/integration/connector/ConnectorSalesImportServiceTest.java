package com.orithos.modules.integration.connector;

import com.orithos.modules.integration.connector.ConnectorSalesImportService.StagedLine;
import com.orithos.modules.integration.connector.ConnectorSalesImportService.StagedSale;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorSalesImportServiceTest {
    private static final ZoneId MELBOURNE = ZoneId.of("Australia/Melbourne");
    private final ConnectorSalesImportService service = new ConnectorSalesImportService(null, null);

    @Test
    void mapsTheSameSaleStatusesAsTheNativeShopfrontImporter() {
        assertEquals("COMPLETED", ConnectorSalesImportService.mapStatus("paid"));
        assertEquals("COMPLETED", ConnectorSalesImportService.mapStatus("FINALISED"));
        assertEquals("VOIDED", ConnectorSalesImportService.mapStatus("cancelled"));
        assertEquals("PARKED", ConnectorSalesImportService.mapStatus("open"));
        assertEquals("PARKED", ConnectorSalesImportService.mapStatus("saved"));
        assertEquals("INCOMPLETE", ConnectorSalesImportService.mapStatus("incomplete"));
        assertEquals("REFUNDED", ConnectorSalesImportService.mapStatus("refunded"));
        assertNull(ConnectorSalesImportService.mapStatus("unknown"));
        assertNull(ConnectorSalesImportService.mapStatus(null));
    }

    @Test
    void importsRefundSalesWithNegativeLinesAndPositiveUnitCount() {
        StagedSale sale = new StagedSale("s-refund", "2026-10-01T10:30:00+10:00", "REFUNDED",
                new BigDecimal("-15.00"), new BigDecimal("-1.36"), "AUD");
        List<StagedLine> lines = List.of(
                new StagedLine("1", "ext-a", "Beer A", new BigDecimal("-1"), BigDecimal.ZERO,
                        new BigDecimal("-15.00"), new BigDecimal("-1.36")));

        var decision = service.decide(sale, lines, Map.of("ext-a", 11L), MELBOURNE);

        assertEquals(ConnectorSalesImportService.DecisionStatus.OK, decision.status());
        var valid = decision.sale();
        assertEquals("REFUNDED", valid.status());
        assertEquals(new BigDecimal("-15.00"), valid.totalPrice());
        assertEquals(1, valid.totalQuantity());
        assertEquals(new BigDecimal("-1.0000"), valid.lines().getFirst().quantity());
    }

    @Test
    void parsesOffsetsLocalTimesAndDatesIntoStoreBusinessDate() {
        var offset = ConnectorSalesImportService.parseOccurredAt("2026-10-01T10:30:00+10:00", MELBOURNE);
        assertEquals(LocalDate.of(2026, 10, 1), offset.businessDate());
        assertEquals(Instant.parse("2026-10-01T00:30:00Z"), offset.instant());

        var local = ConnectorSalesImportService.parseOccurredAt("2026-10-02 09:15:00", MELBOURNE);
        assertEquals(LocalDate.of(2026, 10, 2), local.businessDate());
        assertEquals(Instant.parse("2026-10-01T23:15:00Z"), local.instant());

        var dateOnly = ConnectorSalesImportService.parseOccurredAt("2026-10-03", MELBOURNE);
        assertEquals(LocalDate.of(2026, 10, 3), dateOnly.businessDate());
        assertNull(ConnectorSalesImportService.parseOccurredAt("not-a-date", MELBOURNE));
    }

    @Test
    void importsACompleteMappedSaleWithDecimalMoneyAndAllLines() {
        StagedSale sale = new StagedSale("s-100", "2026-10-01T10:30:00+10:00", "PAID",
                new BigDecimal("42.5"), new BigDecimal("3.86"), "AUD");
        List<StagedLine> lines = List.of(
                new StagedLine("1", "ext-a", "Beer A", new BigDecimal("2"), new BigDecimal("15.00"),
                        new BigDecimal("30.00"), new BigDecimal("2.73")),
                new StagedLine("2", "ext-b", "Beer B", new BigDecimal("1"), null,
                        new BigDecimal("12.50"), new BigDecimal("1.13")));

        var decision = service.decide(sale, lines, Map.of("ext-a", 11L, "ext-b", 12L), MELBOURNE);

        assertEquals(ConnectorSalesImportService.DecisionStatus.OK, decision.status());
        var valid = decision.sale();
        assertEquals("COMPLETED", valid.status());
        assertEquals(new BigDecimal("42.50"), valid.totalPrice());
        assertEquals(3, valid.totalQuantity());
        assertEquals(LocalDate.of(2026, 10, 1), valid.soldAt().businessDate());
        assertEquals(2, valid.lines().size());
        assertEquals(12L, valid.lines().get(1).productId());
        // unit price derived from line total / quantity when the source omitted it
        assertEquals(new BigDecimal("12.5000"), valid.lines().get(1).unitPrice());
    }

    @Test
    void unmappedOrMissingLinesExcludeTheWholeSaleInsteadOfPartialDemand() {
        StagedSale sale = new StagedSale("s-101", "2026-10-01T10:30:00+10:00", "COMPLETED",
                new BigDecimal("30.00"), null, "AUD");
        List<StagedLine> lines = List.of(
                new StagedLine("1", "ext-a", "Mapped", new BigDecimal("2"), new BigDecimal("15.00"),
                        new BigDecimal("30.00"), null),
                new StagedLine("2", "ext-unknown", "Unmapped", new BigDecimal("1"), new BigDecimal("5.00"),
                        new BigDecimal("5.00"), null));

        var decision = service.decide(sale, lines, Map.of("ext-a", 11L), MELBOURNE);
        assertEquals(ConnectorSalesImportService.DecisionStatus.UNMATCHED, decision.status());

        var noLines = service.decide(sale, List.of(), Map.of("ext-a", 11L), MELBOURNE);
        assertEquals(ConnectorSalesImportService.DecisionStatus.SKIPPED, noLines.status());
    }

    @Test
    void refusesUnusableOrNonAudSalesAndNeverInventsMissingValues() {
        var zone = MELBOURNE;
        var line = new StagedLine("1", "ext-a", "Beer A", BigDecimal.ONE, BigDecimal.TEN,
                BigDecimal.TEN, null);
        var map = Map.of("ext-a", 11L);

        assertSkipped(new StagedSale("s-1", "2026-10-01T10:30:00+10:00", "UNKNOWN",
                BigDecimal.TEN, null, "AUD"), List.of(line), map, zone);
        assertSkipped(new StagedSale("s-2", "bad-date", "COMPLETED",
                BigDecimal.TEN, null, "AUD"), List.of(line), map, zone);
        assertSkipped(new StagedSale("s-3", "2026-10-01T10:30:00+10:00", "COMPLETED",
                null, null, "AUD"), List.of(line), map, zone);
        assertSkipped(new StagedSale("s-4", "2026-10-01T10:30:00+10:00", "COMPLETED",
                BigDecimal.TEN, null, "USD"), List.of(line), map, zone);
        assertSkipped(new StagedSale("s-5", "2026-10-01T10:30:00+10:00", "COMPLETED",
                BigDecimal.TEN, null, "AUD"),
                List.of(new StagedLine("1", "ext-a", "Beer A", BigDecimal.ZERO, BigDecimal.TEN,
                        BigDecimal.ZERO, null)), map, zone);
        assertSkipped(new StagedSale("s-6", "2026-10-01T10:30:00+10:00", "COMPLETED",
                new BigDecimal("-10"), null, "AUD"), List.of(line), map, zone);
    }

    private void assertSkipped(StagedSale sale, List<StagedLine> lines, Map<String, Long> map, ZoneId zone) {
        var decision = service.decide(sale, lines, map, zone);
        assertEquals(ConnectorSalesImportService.DecisionStatus.SKIPPED, decision.status());
        assertTrue(decision.sale() == null);
    }
}
