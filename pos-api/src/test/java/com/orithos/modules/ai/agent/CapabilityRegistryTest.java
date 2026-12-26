package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.report.ReportTemplateRegistry;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilityRegistryTest {
    private final CapabilityRegistry registry = new CapabilityRegistry();

    @Test
    void everyRegisteredCapabilityHasAnExistingReportTemplateHandler() {
        Set<String> ids = new HashSet<>();
        for (CapabilityDefinition definition : registry.definitions()) {
            assertTrue(ids.add(definition.id()), "duplicate " + definition.id());
            assertTrue(ReportTemplateRegistry.TEMPLATE_INTENTS.contains(definition.id()), definition.id());
            assertFalse(definition.description().isBlank());
            assertFalse(definition.notFor().isBlank());
        }
        assertEquals(ReportTemplateRegistry.TEMPLATE_INTENTS, ids);
        assertEquals(15, registry.agentCapabilities().size());
    }

    @Test
    void manifestKeepsAdjacentMetricAndDimensionBoundariesVisible() {
        String manifest = registry.promptManifest();
        assertTrue(manifest.contains("report_top_product："));
        assertTrue(manifest.contains("report_top_product_revenue："));
        assertTrue(manifest.contains("不是按销售额排名"));
        assertTrue(manifest.contains("不是按售出件数排名"));
        assertTrue(manifest.contains("report_top_category："));
        assertTrue(manifest.contains("report_stock_summary："));
        assertTrue(manifest.contains("零库存或缺货商品数"));
        assertFalse(manifest.contains("report_adhoc"));
    }

    @Test
    void registryRejectsDuplicateOrHandlerlessCapabilityDefinitions() {
        CapabilityDefinition a = new CapabilityDefinition(
                "report_sales", "a", "a", "a", Set.of("from", "to"), Set.of(), null, true);
        assertThrows(IllegalArgumentException.class, () -> new CapabilityRegistry(List.of(a, a)));
        CapabilityDefinition noHandler = new CapabilityDefinition(
                "report_fake", "a", "a", "a", Set.of(), Set.of(), null, true);
        assertThrows(IllegalArgumentException.class, () -> new CapabilityRegistry(List.of(noHandler)));
    }
}
