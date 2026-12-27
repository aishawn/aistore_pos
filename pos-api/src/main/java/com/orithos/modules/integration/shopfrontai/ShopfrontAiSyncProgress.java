package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the crawler's additive progress evidence without changing its job API
 * or exposing raw crawler payloads to the browser.
 */
final class ShopfrontAiSyncProgress {
    private static final Set<String> CRAWLER_STAGES = Set.of(
            "sales", "sales_processing", "catalog", "products", "catalog_details", "inventory");
    private static final Pattern LEGACY_PHASE = Pattern.compile("^(sales|products):fetched:(\\d+)$");

    private ShopfrontAiSyncProgress() {}

    static Map<String, Object> fromJob(JsonNode job) {
        if (job == null || !job.isObject()) return null;
        String status = job.path("status").asText("").toLowerCase(Locale.ROOT);
        Map<String, Object> progress = new LinkedHashMap<>();
        if ("completed".equals(status)) {
            // The crawler has finished its read, but the bridge has not yet
            // exported and promoted the records. This is still useful work
            // and must not look like a stalled 100% crawler step.
            progress.put("stage", "pos_import");
            putTimestamp(progress, "stageStartedAt", job, "finished_at");
            putTimestamp(progress, "updatedAt", job, "finished_at");
            return progress;
        }
        if ("queued".equals(status)) {
            progress.put("stage", "queued");
            return progress;
        }
        if (!"running".equals(status)) {
            progress.put("stage", "failed");
            putTimestamp(progress, "stageStartedAt", job, "finished_at");
            putTimestamp(progress, "updatedAt", job, "finished_at");
            return progress;
        }

        JsonNode stored = job.path("payload").path("progress");
        if (stored.isObject()) {
            String rawStage = stored.path("stage").asText("");
            progress.put("stage", CRAWLER_STAGES.contains(rawStage) ? rawStage : "working");
            progress.put("processed", Math.max(0, stored.path("processed").asLong(0)));
            JsonNode total = stored.get("total");
            if (total != null && total.isNumber() && total.asLong() > 0) {
                progress.put("total", total.asLong());
            }
            putText(progress, "stageStartedAt", stored.get("stage_started_at"));
            putText(progress, "updatedAt", stored.get("updated_at"));
            if (!progress.containsKey("stageStartedAt")) {
                putTimestamp(progress, "stageStartedAt", job, "started_at");
            }
            if (!progress.containsKey("updatedAt")) {
                putTimestamp(progress, "updatedAt", job, "heartbeat_at");
            }
            return progress;
        }

        // Jobs started by the previous crawler version have only a flat
        // phase. Keep the card informative until that running job finishes.
        String phase = job.path("phase").asText("");
        Matcher legacy = LEGACY_PHASE.matcher(phase);
        if (legacy.matches()) {
            progress.put("stage", "products".equals(legacy.group(1)) ? "inventory" : "sales");
            try {
                progress.put("processed", Long.parseLong(legacy.group(2)));
            } catch (NumberFormatException ignored) {
                // An exceptional value should not turn a healthy job into a 500.
            }
        } else if ("pos_import".equals(phase)) {
            progress.put("stage", "pos_import");
        } else {
            progress.put("stage", "starting");
        }
        putTimestamp(progress, "stageStartedAt", job, "started_at");
        putTimestamp(progress, "updatedAt", job, "heartbeat_at");
        return progress;
    }

    private static void putTimestamp(Map<String, Object> target, String key, JsonNode source, String field) {
        putText(target, key, source.get(field));
    }

    private static void putText(Map<String, Object> target, String key, JsonNode value) {
        if (value != null && value.isTextual() && !value.asText().isBlank()) {
            target.put(key, value.asText());
        }
    }
}
