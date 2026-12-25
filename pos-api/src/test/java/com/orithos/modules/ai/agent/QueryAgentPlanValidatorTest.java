package com.orithos.modules.ai.agent;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryAgentPlanValidatorTest {
    private final QueryAgentPlanValidator validator =
            new QueryAgentPlanValidator(new CapabilityRegistry());

    @Test
    void acceptsTypedReportPlanAndCarriesOnlyDeclaredSlots() {
        QueryAgentDecision decision = new QueryAgentDecision(
                "query", " report_top_product ", "2026-12-24", "2026-12-24",
                "啤酒", null, null, "5", null);

        QueryAgentPlanValidator.Validation result = validator.validate(decision);

        assertTrue(result.ok());
        assertEquals("report_top_product", result.capability());
        assertEquals(Map.of("from", "2026-12-24", "to", "2026-12-24",
                "category", "啤酒", "limit", "5"), result.slots());
    }

    @Test
    void clampsLimitAndIgnoresNonNumericHint() {
        QueryAgentDecision over = new QueryAgentDecision(
                "query", "report_top_product_revenue", null, null, null, null, null, "100", null);
        QueryAgentPlanValidator.Validation clamped = validator.validate(over);

        assertTrue(clamped.ok());
        assertEquals("report_top_product_revenue", clamped.capability());
        assertEquals("50", clamped.slots().get("limit"));

        QueryAgentDecision junk = new QueryAgentDecision(
                "query", "report_top_product", null, null, null, null, null, "five-ish", null);
        QueryAgentPlanValidator.Validation ignored = validator.validate(junk);
        assertTrue(ignored.ok());
        assertFalse(ignored.slots().containsKey("limit"));
    }

    @Test
    void rejectsAFilterInsteadOfSilentlyDroppingIt() {
        QueryAgentDecision decision = new QueryAgentDecision(
                "query", "report_aov", "2026-12-24", "2026-12-24",
                "啤酒", null, null, null, null);

        QueryAgentPlanValidator.Validation result = validator.validate(decision);

        assertFalse(result.ok());
        assertEquals("FILTER_NOT_SUPPORTED", result.reasonCode());
        assertTrue(result.slots().isEmpty());
    }

    @Test
    void stockWithoutAProductIsAClarificationNotAGuess() {
        QueryAgentPlanValidator.Validation result = validator.validate(
                new QueryAgentDecision("query", "report_stock", null, null, null, null, null, null, null));

        assertFalse(result.ok());
        assertEquals("product", result.missing());
        assertTrue(result.reasonCode().isBlank());
    }

    @Test
    void relativeTokensAreLeftForTheExistingStoreTimezoneResolver() {
        QueryAgentPlanValidator.Validation result = validator.validate(
                new QueryAgentDecision("query", "report_sales", "yesterday", "yesterday",
                        null, null, null, null, null));

        assertTrue(result.ok());
        assertFalse(result.slots().containsKey("from"));
        assertFalse(result.slots().containsKey("to"));
    }

    @Test
    void invalidDatesReversedRangesAndBadDaysNeedTimeClarification() {
        for (QueryAgentDecision decision : new QueryAgentDecision[]{
                new QueryAgentDecision("query", "report_sales", "next Friday", null, null, null, null, null, null),
                new QueryAgentDecision("query", "report_sales", "2026-12-25", "2026-12-24", null, null, null, null, null),
                new QueryAgentDecision("query", "report_dead_stock", null, null, null, null, "many", null, null)
        }) {
            QueryAgentPlanValidator.Validation result = validator.validate(decision);
            assertFalse(result.ok(), decision.toString());
            assertEquals("time", result.missing(), decision.toString());
        }
        QueryAgentPlanValidator.Validation days = validator.validate(
                new QueryAgentDecision("query", "report_dead_stock", null, null, null, null, "999", null, null));
        assertTrue(days.ok());
        assertEquals("365", days.slots().get("days"));
    }

    @Test
    void unknownOrUnsupportedCapabilityCannotBecomeAnExecutableReport() {
        for (String capability : new String[]{null, "", "report_fake", "report_adhoc", "customer.ranking"}) {
            QueryAgentPlanValidator.Validation result = validator.validate(
                    new QueryAgentDecision("query", capability, null, null, null, null, null, null, null));
            assertFalse(result.ok(), String.valueOf(capability));
            assertEquals("CAPABILITY_NOT_REGISTERED", result.reasonCode(), String.valueOf(capability));
        }
    }
}
