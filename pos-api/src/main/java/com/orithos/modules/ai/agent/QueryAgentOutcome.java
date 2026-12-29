package com.orithos.modules.ai.agent;

import java.util.Map;

/** Validated, user-visible consequence of a query-agent planning attempt. */
public record QueryAgentOutcome(
        Status status,
        String intent,
        Map<String, String> slots,
        String message,
        String reasonCode
) {
    public enum Status { PLAN, CLARIFY, UNSUPPORTED, ANSWER, UNAVAILABLE, NOT_APPLICABLE }

    public QueryAgentOutcome {
        slots = slots == null ? Map.of() : Map.copyOf(slots);
    }

    public static QueryAgentOutcome notApplicable() {
        return new QueryAgentOutcome(Status.NOT_APPLICABLE, "", Map.of(), "", "");
    }

    public static QueryAgentOutcome plan(String intent, Map<String, String> slots) {
        return new QueryAgentOutcome(Status.PLAN, intent, slots, "", "");
    }

    public static QueryAgentOutcome clarify(String message, String missing) {
        return clarify(message, missing, "");
    }

    /**
     * A clarification can carry the capability it is trying to plan. The
     * caller persists this as the continuity intent so the answer to "which
     * period / product?" is not treated as an unrelated first question.
     */
    public static QueryAgentOutcome clarify(String message, String missing, String tentativeIntent) {
        return clarify(message, missing, tentativeIntent, Map.of());
    }

    /** A source-backed system-knowledge answer produced by the server, not by the planner model. */
    public static QueryAgentOutcome answer(String message, String topicId) {
        return new QueryAgentOutcome(Status.ANSWER, "", Map.of(), message, topicId == null ? "" : topicId);
    }

    /**
     * Keep the already validated part of a tentative plan (for example
     * limit=5) so a one-word answer to the clarification does not lose it.
     */
    public static QueryAgentOutcome clarify(String message, String missing, String tentativeIntent,
                                             Map<String, String> tentativeSlots) {
        return new QueryAgentOutcome(Status.CLARIFY,
                tentativeIntent == null ? "" : tentativeIntent,
                tentativeSlots == null ? Map.of() : tentativeSlots, message, missing);
    }

    public static QueryAgentOutcome unsupported(String message, String reasonCode) {
        return new QueryAgentOutcome(Status.UNSUPPORTED, "", Map.of(), message, reasonCode);
    }

    public static QueryAgentOutcome unavailable(String message, String reasonCode) {
        return new QueryAgentOutcome(Status.UNAVAILABLE, "", Map.of(), message, reasonCode);
    }
}
