package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkuDemandShadowModelTest {
    @Test
    void frozenTreeArtifactMatchesThePythonTrainerOnEveryStoreAndHorizon() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode fixtures = mapper.readTree(new ClassPathResource("ai/sku-demand-shadow-v2-fixture.json").getInputStream());
        SkuDemandShadowModel model = new SkuDemandShadowModel(mapper);
        assertEquals(4, fixtures.size());
        for (JsonNode fixture : fixtures) {
            var loaded = model.model(fixture.path("outlet").asLong(), fixture.path("horizonDays").asInt());
            assertNotNull(loaded);
            assertEquals(180, loaded.treeCount());
            for (JsonNode sample : fixture.path("samples")) {
                double[] values = new double[44];
                for (int i = 0; i < values.length; i++) values[i] = sample.path("features").get(i).asDouble();
                var correction = loaded.correction(values);
                assertEquals(sample.path("modelMultiplier").asDouble(), correction.modelMultiplier(), 1e-10);
                assertEquals(sample.path("blendedMultiplier").asDouble(), correction.blendedMultiplier(), 1e-10);
                assertTrue(correction.modelMultiplier() >= 0.5 && correction.modelMultiplier() <= 1.5);
                assertTrue(correction.blendedMultiplier() >= 0.875 && correction.blendedMultiplier() <= 1.125);
            }
        }
    }
}
