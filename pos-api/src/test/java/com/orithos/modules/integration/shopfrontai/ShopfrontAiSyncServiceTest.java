package com.orithos.modules.integration.shopfrontai;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ShopfrontAiSyncServiceTest {
    @Test
    void initialSnapshotUsesTheLastCompletedBusinessDayAfterMidnight() {
        LocalDate justAfterMidnight = LocalDate.of(2026, 12, 27);

        LocalDate snapshotDate = ShopfrontAiSyncService.initialSnapshotBusinessDate(justAfterMidnight);

        assertEquals(LocalDate.of(2026, 12, 26), snapshotDate);
        assertNotEquals(justAfterMidnight, snapshotDate);
    }
}
