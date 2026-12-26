package com.orithos.modules.ai.sommelier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SommelierBlindEvalFixtureTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void blindEvalTemplateHasUniqueIdsAndReviewerSlots() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/sommelier/blind-eval-scenarios.json")) {
            assertNotNull(in, "blind-eval-scenarios.json missing");
            JsonNode root = MAPPER.readTree(in);
            assertTrue(root.path("schema_version").asInt() > 0);
            JsonNode scenarios = root.path("scenarios");
            assertTrue(scenarios.isArray() && scenarios.size() >= 24);

            Set<String> ids = new HashSet<>();
            for (JsonNode scenario : scenarios) {
                String id = scenario.path("id").asText("");
                assertFalse(id.isBlank());
                assertTrue(ids.add(id), "duplicate id: " + id);
                assertFalse(scenario.path("question").asText("").isBlank());
                assertFalse(scenario.path("category").asText("").isBlank());
                JsonNode review = scenario.path("review");
                assertTrue(review.isArray() && !review.isEmpty());
            }
        }
    }
}