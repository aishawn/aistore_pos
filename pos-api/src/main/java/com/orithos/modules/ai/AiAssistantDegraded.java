package com.orithos.modules.ai;

/** Detects when the assistant answered without the full AI provider path. */
public final class AiAssistantDegraded {

    private AiAssistantDegraded() {}

    public static boolean isDegraded(PosAssistantGraphService.AssistantResult result) {
        if (result == null) {
            return false;
        }
        if (result.llmFallback()) {
            return true;
        }
        String fastPathId = result.fastPathId();
        if (fastPathId == null || fastPathId.isBlank()) {
            return false;
        }
        return fastPathId.contains("provider_degraded") || "classify_provider_degraded".equals(fastPathId);
    }
}