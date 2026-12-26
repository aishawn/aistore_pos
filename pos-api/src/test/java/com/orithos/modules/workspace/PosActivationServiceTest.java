package com.orithos.modules.workspace;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PosActivationServiceTest {
    private static final PosActivationService.SnapshotRun RUN =
            new PosActivationService.SnapshotRun(99L, Instant.parse("2026-10-01T08:00:00Z"));
    private static final List<PosActivationService.LinkRow> LINKS = List.of(
            new PosActivationService.LinkRow("ext-a", 11L, "Beer A"),
            new PosActivationService.LinkRow("ext-b", 12L, "Beer B"));
    private static final Map<String, List<PosActivationService.ObsRow>> OBS = Map.of(
            "ext-a", List.of(new PosActivationService.ObsRow("main", new BigDecimal("7.5"))),
            "ext-b", List.of(new PosActivationService.ObsRow("main", new BigDecimal("3"))));

    @Test
    void openingStockComesOnlyFromTheFinalCompleteSnapshot() {
        var snapshot = PosActivationService.evaluateSnapshot(LINKS, RUN, OBS, 2, 2, 1, 2);
        assertTrue(snapshot.blockers().isEmpty());
        assertEquals(2, snapshot.opening().size());
        assertEquals(new BigDecimal("7.5000"), snapshot.opening().getFirst().quantity());
        assertEquals(12L, snapshot.opening().get(1).productId());
        assertEquals(99L, snapshot.inventoryRunId());
        assertTrue(snapshot.warnings().isEmpty());
    }

    @Test
    void missingMappedProductOrMultipleLocationsBlocksInsteadOfInventingZero() {
        var missing = PosActivationService.evaluateSnapshot(
                LINKS, RUN, Map.of("ext-a", OBS.get("ext-a")), 2, 2, 1, 2);
        assertFalse(missing.blockers().isEmpty());
        assertTrue(missing.blockers().stream().anyMatch(b -> b.contains("1 mapped product")));
        assertEquals(1, missing.opening().size());

        var ambiguous = PosActivationService.evaluateSnapshot(
                LINKS, RUN, Map.of(
                        "ext-a", List.of(new PosActivationService.ObsRow("main", BigDecimal.ONE),
                                new PosActivationService.ObsRow("back", BigDecimal.TEN)),
                        "ext-b", OBS.get("ext-b")), 3, 2, 1, 2);
        assertFalse(ambiguous.blockers().isEmpty());
        assertTrue(ambiguous.blockers().stream().anyMatch(b -> b.contains("multiple external stock locations")));
    }

    @Test
    void absenceOfMappingsOrSnapshotBlocksAndWarnsAboutIncompleteCheckoutSetup() {
        var empty = PosActivationService.evaluateSnapshot(List.of(), null, Map.of(), 0, 0, 0, 0);
        assertEquals(3, empty.blockers().size());
        assertEquals(2, empty.warnings().size());
        assertTrue(empty.opening().isEmpty());
    }

    @Test
    void negativeSnapshotQuantityIsNotAcceptedAsOpeningStock() {
        var negative = PosActivationService.evaluateSnapshot(LINKS, RUN, Map.of(
                "ext-a", List.of(new PosActivationService.ObsRow("main", new BigDecimal("-1"))),
                "ext-b", OBS.get("ext-b")), 2, 2, 1, 2);
        assertFalse(negative.blockers().isEmpty());
        assertEquals(1, negative.opening().size());
    }

    @Test
    void undoIsOnlySafeBeforeAnyNativeSaleOrStockChange() {
        assertEquals(null, PosActivationService.undoBlocker(0, 0));
        assertTrue(PosActivationService.undoBlocker(1, 0).contains("native sales"));
        assertTrue(PosActivationService.undoBlocker(0, 1).contains("Stock has changed"));
        assertTrue(PosActivationService.undoBlocker(1, 1).contains("native sales"));
    }

    @Test
    void undoStatusIsAvailableOnlyForALiveNativeCutoverBeforeAnyNativeSaleOrStockChange() {
        var available = PosActivationService.evaluateUndoStatus(true, "LIVE", true, 0, 0);
        assertTrue(available.available());
        assertEquals(null, available.reason());

        var sold = PosActivationService.evaluateUndoStatus(true, "LIVE", true, 1, 0);
        assertFalse(sold.available());
        assertTrue(sold.reason().contains("native sales"));

        var stockChanged = PosActivationService.evaluateUndoStatus(true, "LIVE", true, 0, 1);
        assertFalse(stockChanged.available());
        assertTrue(stockChanged.reason().contains("Stock has changed"));

        var wrongAuthority = PosActivationService.evaluateUndoStatus(true, "LIVE", false, 0, 0);
        assertFalse(wrongAuthority.available());
        assertTrue(wrongAuthority.reason().contains("authority"));

        var alreadyUndone = PosActivationService.evaluateUndoStatus(true, "UNDONE", true, 0, 0);
        assertFalse(alreadyUndone.available());
        assertTrue(alreadyUndone.reason().contains("live cutover"));

        var notNative = PosActivationService.evaluateUndoStatus(false, "LIVE", true, 0, 0);
        assertFalse(notNative.available());
    }

    @Test
    void scheduledTimeMustBeInTheFutureWithinFourteenDays() {
        Instant now = Instant.parse("2026-10-01T00:00:00Z");
        assertEquals(null, PosActivationService.validateScheduleTime(now.plusSeconds(60), now));
        assertTrue(PosActivationService.validateScheduleTime(null, now).contains("required"));
        assertTrue(PosActivationService.validateScheduleTime(now.plusSeconds(10), now).contains("20 seconds"));
        assertTrue(PosActivationService.validateScheduleTime(now.plus(15, java.time.temporal.ChronoUnit.DAYS), now)
                .contains("14 days"));
    }
}
