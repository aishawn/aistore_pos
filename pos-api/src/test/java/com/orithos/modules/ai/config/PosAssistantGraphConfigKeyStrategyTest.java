package com.orithos.modules.ai.config;

import com.alibaba.cloud.ai.graph.KeyStrategy;
import com.alibaba.cloud.ai.graph.KeyStrategyFactory;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PosAssistantGraphConfigKeyStrategyTest {
    @Test
    void continuityAndReportGateDiagnosticsAreRetainedGraphState() {
        KeyStrategyFactory factory = new PosAssistantGraphConfig().posAssistantKeyStrategyFactory();
        Map<String, KeyStrategy> strategies = factory.apply();

        assertTrue(strategies.containsKey("continuity_intent"),
                "a clarification would otherwise lose its tentative capability at the next checkpoint");
        assertTrue(strategies.containsKey("report_plan_error"));
        assertTrue(strategies.containsKey("query_agent_pending"));
    }
}
