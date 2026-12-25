package com.orithos.modules.ai.agent;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryAgentPendingStateTest {
    @Test
    void typedStateRemovesTheLooseMarkerFromPersistedSlotsAndRebuildsItOnlyOnDemand() {
        QueryAgentPendingState pending = QueryAgentPendingState.fromLegacySlots(
                "report_top_product_revenue",
                Map.of("limit", "5", "pending_clarification", "time"),
                1_000L, Duration.ofMinutes(10));

        assertEquals(QueryAgentPendingState.CURRENT_SCHEMA_VERSION, pending.schemaVersion());
        assertEquals("report_top_product_revenue", pending.capability());
        assertEquals("time", pending.missing());
        assertEquals(Map.of("limit", "5"), pending.slots());
        assertEquals(601_000L, pending.expiresAtEpochMs());
        assertEquals(Map.of("limit", "5", "pending_clarification", "time"), pending.legacySlots());
        assertFalse(pending.isExpired(600_999L));
        assertTrue(pending.isExpired(601_000L));
    }

    @Test
    void missingCapabilityOrMarkerProducesNoPendingState() {
        assertNull(QueryAgentPendingState.fromLegacySlots("", Map.of("pending_clarification", "time"),
                0L, Duration.ofMinutes(10)));
        assertNull(QueryAgentPendingState.fromLegacySlots("report_sales", Map.of(),
                0L, Duration.ofMinutes(10)));
    }
}
