package com.orithos.modules.integration.shopfrontai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShopfrontAiSyncProgressTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void exposesRealInventoryCountsAndStageStartForAnEta() throws Exception {
        Map<String, Object> progress = read("""
                {"id":42,"status":"running","started_at":"2026-12-27T09:00:00Z",
                 "heartbeat_at":"2026-12-27T09:00:08Z","payload":{"progress":{
                   "stage":"inventory","processed":320,"total":1000,
                   "stage_started_at":"2026-12-27T09:00:02Z","updated_at":"2026-12-27T09:00:08Z"}}}
                """);

        assertEquals("inventory", progress.get("stage"));
        assertEquals(320L, progress.get("processed"));
        assertEquals(1000L, progress.get("total"));
        assertEquals("2026-12-27T09:00:02Z", progress.get("stageStartedAt"));
        assertEquals("2026-12-27T09:00:08Z", progress.get("updatedAt"));
    }

    @Test
    void completedCrawlerJobIsStillImportingIntoThePos() throws Exception {
        Map<String, Object> progress = read("""
                {"id":42,"status":"completed","finished_at":"2026-12-27T09:04:00Z"}
                """);

        assertEquals("pos_import", progress.get("stage"));
        assertEquals("2026-12-27T09:04:00Z", progress.get("stageStartedAt"));
        assertFalse(progress.containsKey("processed"));
    }

    @Test
    void queuedAndFailedJobsDoNotLookLikeActiveCrawlerStages() throws Exception {
        assertEquals("queued", read("{\"id\":42,\"status\":\"queued\"}").get("stage"));
        assertEquals("failed", read("""
                {"id":42,"status":"error","finished_at":"2026-12-27T09:04:00Z"}
                """).get("stage"));
    }

    @Test
    void oldJobsMapTheFormerProductsCallbackBackToInventory() throws Exception {
        Map<String, Object> progress = read("""
                {"id":42,"status":"running","phase":"products:fetched:17",
                 "started_at":"2026-12-27T09:00:00Z"}
                """);

        assertEquals("inventory", progress.get("stage"));
        assertEquals(17L, progress.get("processed"));
        assertFalse(progress.containsKey("total"));
        assertEquals("2026-12-27T09:00:00Z", progress.get("stageStartedAt"));
    }

    @Test
    void missingOrUntrustedProgressDoesNotInventCountsOrAStage() throws Exception {
        assertNull(ShopfrontAiSyncProgress.fromJob(null));
        Map<String, Object> invalid = read("""
                {"id":42,"status":"running","payload":{"progress":{
                   "stage":"arbitrary","processed":-4,"total":0}}}
                """);

        assertEquals("working", invalid.get("stage"));
        assertEquals(0L, invalid.get("processed"));
        assertFalse(invalid.containsKey("total"));
        assertEquals("starting", read("{\"id\":42,\"status\":\"running\",\"phase\":\"unknown\"}").get("stage"));
    }

    private Map<String, Object> read(String value) throws Exception {
        JsonNode job = json.readTree(value);
        return ShopfrontAiSyncProgress.fromJob(job);
    }
}
