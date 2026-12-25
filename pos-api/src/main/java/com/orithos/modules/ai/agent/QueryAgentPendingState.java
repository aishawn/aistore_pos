package com.orithos.modules.ai.agent;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Versioned, typed description of an outstanding clarification. It is still
 * stored inside the existing per-thread conversation memory so no database
 * migration or new graph is needed, but callers no longer have to interpret a
 * loose "pending_clarification" string in the report slots.
 */
public record QueryAgentPendingState(
        int schemaVersion,
        String capability,
        String missing,
        Map<String, String> slots,
        long createdAtEpochMs,
        long expiresAtEpochMs
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String LEGACY_MARKER = "pending_clarification";

    public QueryAgentPendingState {
        capability = capability == null ? "" : capability.trim();
        missing = missing == null ? "" : missing.trim();
        slots = slots == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(slots));
    }

    /** Build from the transitional slots representation; returns null when no clarification is pending. */
    public static QueryAgentPendingState fromLegacySlots(String capability, Map<String, String> legacySlots,
                                                          long nowMillis, Duration ttl) {
        if (capability == null || capability.isBlank() || legacySlots == null) return null;
        String missing = legacySlots.get(LEGACY_MARKER);
        if (missing == null || missing.isBlank()) return null;
        Map<String, String> slots = new LinkedHashMap<>(legacySlots);
        slots.remove(LEGACY_MARKER);
        long ttlMillis = Math.max(1, ttl == null ? 0 : ttl.toMillis());
        return new QueryAgentPendingState(CURRENT_SCHEMA_VERSION, capability, missing, slots,
                nowMillis, nowMillis + ttlMillis);
    }

    public boolean isExpired(long nowMillis) {
        return schemaVersion != CURRENT_SCHEMA_VERSION || expiresAtEpochMs <= nowMillis;
    }

    /** Transitional view used by the existing planner prompt and legacy follow-up rules. */
    public Map<String, String> legacySlots() {
        Map<String, String> merged = new LinkedHashMap<>(slots);
        merged.put(LEGACY_MARKER, missing);
        return Map.copyOf(merged);
    }
}
