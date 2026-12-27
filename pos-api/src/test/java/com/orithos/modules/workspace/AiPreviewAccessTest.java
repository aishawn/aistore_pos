package com.orithos.modules.workspace;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiPreviewAccessTest {

    @Test
    void quickSnapshotUnlocksOnlyAfterMappedProductsStockAndSalesExist() {
        Map<String, Object> ready = Map.of(
                "products", Map.of("mapped", 2),
                "inventory", Map.of("imported", true, "stockRows", 2),
                "sales", Map.of("importedSales", 5, "coverageDays", 1));
        assertTrue(AiTrialService.hasBasicFacts(ready));

        assertFalse(AiTrialService.hasBasicFacts(Map.of(
                "products", Map.of("mapped", 2),
                "inventory", Map.of("imported", false, "stockRows", 0),
                "sales", Map.of("importedSales", 5, "coverageDays", 1))));
        assertFalse(AiTrialService.hasBasicFacts(Map.of(
                "products", Map.of("mapped", 2),
                "inventory", Map.of("imported", true, "stockRows", 2),
                "sales", Map.of("importedSales", 0, "coverageDays", 0))));
    }

    @Test
    void previewAllowsOnlyTheReadOnlyAssistantAndNotDeepBriefs() {
        assertTrue(AiTrialAccessPolicy.previewAllows("POST", "/api/ai/assistant"));
        assertTrue(AiTrialAccessPolicy.previewAllows("POST", "/api/ai/transcribe"));
        assertFalse(AiTrialAccessPolicy.previewAllows("POST", "/api/ai/manager/daily-brief/refresh"));
        assertFalse(AiTrialAccessPolicy.previewAllows("POST", "/api/ai/decisions/12/accept"));
        assertFalse(AiTrialAccessPolicy.previewAllows("GET", "/api/ai/assistant"));
    }

    @Test
    void assistantVoiceInputFollowsTheSameTrialGateAsAssistantQuestions() {
        assertTrue(AiTrialAccessPolicy.requiresActiveTrial("POST", "/api/ai/transcribe"));
        assertFalse(AiTrialAccessPolicy.requiresActiveTrial("GET", "/api/ai/transcribe"));
    }
}
