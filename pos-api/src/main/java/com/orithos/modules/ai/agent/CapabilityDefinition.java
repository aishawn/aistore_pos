package com.orithos.modules.ai.agent;

import java.util.Objects;
import java.util.Set;

/**
 * One answerable read-only business question: its semantics, argument
 * contract and the existing report handler that owns its numbers.
 */
public record CapabilityDefinition(
        String id,
        String title,
        String description,
        String notFor,
        Set<String> allowedSlots,
        Set<String> requiredSlots,
        Integer maxLimit,
        boolean agentExposed,
        boolean requiresPeriod
) {
    /** Convenience for tests/definitions that do not ask for a time period. */
    public CapabilityDefinition(String id, String title, String description, String notFor,
                                Set<String> allowedSlots, Set<String> requiredSlots,
                                Integer maxLimit, boolean agentExposed) {
        this(id, title, description, notFor, allowedSlots, requiredSlots, maxLimit, agentExposed, false);
    }

    public CapabilityDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(notFor, "notFor");
        if (id.isBlank()) throw new IllegalArgumentException("capability id is required");
        allowedSlots = allowedSlots == null ? Set.of() : Set.copyOf(allowedSlots);
        requiredSlots = requiredSlots == null ? Set.of() : Set.copyOf(requiredSlots);
        if (!allowedSlots.containsAll(requiredSlots)) {
            throw new IllegalArgumentException("required slots must be allowed: " + id);
        }
        if (maxLimit != null && maxLimit < 1) {
            throw new IllegalArgumentException("maxLimit must be positive: " + id);
        }
    }
}
