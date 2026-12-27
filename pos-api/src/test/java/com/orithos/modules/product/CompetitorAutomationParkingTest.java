package com.orithos.modules.product;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitorAutomationParkingTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 0, 0);

    @Test
    void aRecentFailedMatchIsParked() {
        assertTrue(CompetitorAutomationService.parkedForRetry(NOW.minusHours(6), NOW, 7));
        assertTrue(CompetitorAutomationService.parkedForRetry(NOW.minusDays(6), NOW, 7));
        assertTrue(CompetitorAutomationService.lookupStopsRetry("UNMATCHED", NOW.minusHours(6), NOW, 7));
    }

    @Test
    void aRecentConfirmedNotFoundLookupIsParkedButAMatchedOneIsNot() {
        assertTrue(CompetitorAutomationService.lookupStopsRetry("NOT_FOUND", NOW.minusHours(6), NOW, 7));
        assertFalse(CompetitorAutomationService.lookupStopsRetry("MATCHED", NOW.minusHours(6), NOW, 7));
        assertFalse(CompetitorAutomationService.lookupStopsRetry(null, NOW.minusHours(6), NOW, 7));
    }

    @Test
    void anOldFailedMatchIsRetriedAgain() {
        assertFalse(CompetitorAutomationService.parkedForRetry(NOW.minusDays(8), NOW, 7));
        assertFalse(CompetitorAutomationService.parkedForRetry(null, NOW, 7));
        assertFalse(CompetitorAutomationService.lookupStopsRetry("NOT_FOUND", NOW.minusDays(8), NOW, 7));
    }

    @Test
    void parkingCanBeSwitchedOff() {
        assertFalse(CompetitorAutomationService.parkedForRetry(NOW.minusHours(1), NOW, 0));
    }
}
