package com.orithos.modules.ai;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class PosAssistantGraphServiceAnswerProvenanceTest {

    @Test
    void reportAnswerCarriesAnswerAndProvenance() {
        Map<String, Object> data = Map.of(
                "report_data_as_of", "2026-12-29T02:30:00Z",
                "report_data_source", "orithos_ledger",
                "report_data_status", "available",
                "report_period_from", "2026-12-29",
                "report_period_to", "2026-12-29",
                "report_time_zone", "Australia/Melbourne");

        Map<String, String> slots = PosAssistantGraphService.withAnswerProvenance(
                Map.of("days", "1"), "Yesterday sales were A$3,982.76.", data);

        assertEquals("Yesterday sales were A$3,982.76.", slots.get("ctx_answer"));
        assertEquals("2026-12-29T02:30:00Z", slots.get("ctx_data_as_of"));
        assertEquals("orithos_ledger", slots.get("ctx_data_source"));
        assertEquals("available", slots.get("ctx_data_status"));
        assertEquals("Australia/Melbourne", slots.get("ctx_time_zone"));
        assertEquals("1", slots.get("days"));
    }

    @Test
    void nonReportAnswerClearsStaleProvenanceFromThePreviousAnswer() {
        Map<String, String> previous = Map.of(
                "ctx_answer", "old answer",
                "ctx_data_as_of", "2026-12-29T02:30:00Z",
                "ctx_data_source", "orithos_ledger",
                "ctx_period_from", "2026-12-29");

        Map<String, String> slots = PosAssistantGraphService.withAnswerProvenance(
                previous, "Product #5084 has 3 on hand.", Map.of());

        assertEquals("Product #5084 has 3 on hand.", slots.get("ctx_answer"));
        assertNull(slots.get("ctx_data_as_of"));
        assertNull(slots.get("ctx_data_source"));
        assertNull(slots.get("ctx_period_from"));
    }

    @Test
    void formatRewriteKeepsThePreviousAnswersProvenance() {
        Map<String, String> previous = Map.of(
                "answer_rewrite_mode", "english",
                "ctx_answer", "旧的回答",
                "ctx_data_as_of", "2026-12-29T02:30:00Z",
                "ctx_data_source", "orithos_ledger");

        Map<String, String> slots = PosAssistantGraphService.withAnswerProvenance(
                previous, "The previous answer in English.", Map.of());

        assertEquals("The previous answer in English.", slots.get("ctx_answer"));
        assertEquals("2026-12-29T02:30:00Z", slots.get("ctx_data_as_of"));
        assertEquals("orithos_ledger", slots.get("ctx_data_source"));
    }

    @Test
    void blankAnswerDoesNotLeaveAnOlderAnswerRewriteable() {
        Map<String, String> previous = Map.of("ctx_answer", "old answer");

        Map<String, String> slots = PosAssistantGraphService.withAnswerProvenance(
                previous, "  ", Map.of());

        assertFalse(slots.containsKey("ctx_answer"));
        assertNull(slots.get("ctx_answer"));
    }
}
