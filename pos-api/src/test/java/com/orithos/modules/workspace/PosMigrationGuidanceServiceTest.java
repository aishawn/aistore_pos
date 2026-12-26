package com.orithos.modules.workspace;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PosMigrationGuidanceServiceTest {

    @Test
    void recommendsAPreviewOnlyAfterFullDataAndThreeAnswers() {
        AiTrialService.TrialView trial = new AiTrialService.TrialView(
                "TRIAL", null, null, null, 13L, true, false, true, "FULL");
        Map<String, Object> result = PosMigrationGuidanceService.evaluateAiOnly(trial, true, 90, 3);
        assertEquals(true, result.get("recommended"));
        assertEquals(3, result.get("answersReceived"));
        assertEquals(true, result.get("deepDataReady"));
        assertEquals(90L, result.get("coverageDays"));
        assertTrue(((List<?>) result.get("why")).isEmpty());
    }

    @Test
    void neverRecommendsWhileStillInPreviewEvenWithAnswers() {
        AiTrialService.TrialView trial = new AiTrialService.TrialView(
                "NOT_STARTED", null, null, null, null, true, true, true, "PREVIEW");
        Map<String, Object> result = PosMigrationGuidanceService.evaluateAiOnly(trial, false, 7, 8);
        assertFalse((Boolean) result.get("recommended"));
        assertEquals(7L, result.get("coverageDays"));
        assertFalse(((List<?>) result.get("why")).isEmpty());
    }
}
