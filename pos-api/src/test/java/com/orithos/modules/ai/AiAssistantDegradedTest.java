package com.orithos.modules.ai;

import com.orithos.modules.ai.dto.UiAction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAssistantDegradedTest {

    @Test
    void marksProviderClassifyFallbackAsDegraded() {
        var result = new PosAssistantGraphService.AssistantResult(
                "1", "qa", "summary", "answer", Map.of(), new UiAction(null, null, null, null),
                null, null, List.of(), List.of(), "classify_provider_degraded", "deterministic", true,
                null, null, null, null, null, null, null, List.of());
        assertTrue(AiAssistantDegraded.isDegraded(result));
    }

    @Test
    void deterministicFastPathIsNotDegraded() {
        var result = new PosAssistantGraphService.AssistantResult(
                "1", "report_sales", "summary", "answer", Map.of(), new UiAction(null, null, null, null),
                null, null, List.of(), List.of(), "report_sales", "deterministic", false,
                null, null, null, null, null, null, null, List.of());
        assertFalse(AiAssistantDegraded.isDegraded(result));
    }
}
