package com.orithos.modules.ai.replenishment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.report.ReportQueryService;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins the assistant/page replenishment contract against one shared fixture.
 *
 * <p>The same JSON fixture is consumed by the Node test
 * {@code pos-ui/src/lib/replenishment-assistant-alignment.test.ts}, which builds
 * the workspace page payload and the assistant preview payload from it and
 * asserts both surfaces report identical headline numbers. If either side drifts
 * from the canonical snapshot, one of the two tests fails.</p>
 */
class AssistantReplenishmentAlignmentContractTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .findAndAddModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();
    private static final TenantContext TENANT = new TenantContext(
            9L, 3L, 21L, List.of(21L), Set.of(TenantContext.PERM_QUERY));

    private static JsonNode fixture() throws Exception {
        try (InputStream in = AssistantReplenishmentAlignmentContractTest.class
                .getResourceAsStream("/assistant/replenishment-alignment-fixture.json")) {
            assertNotNull(in, "shared replenishment alignment fixture must exist");
            return MAPPER.readTree(in);
        }
    }

    private static ReplenishmentPlan planFromFixture(JsonNode node) {
        List<ReplenishmentSuggestion> top = new ArrayList<>();
        for (JsonNode item : node.get("top")) {
            top.add(new ReplenishmentSuggestion(
                    item.get("productId").asLong(),
                    item.get("name").asText(),
                    item.get("unit").asText(),
                    item.get("suggestedQuantity").asDouble(),
                    item.get("daysOfStock").isNull() ? null : item.get("daysOfStock").asDouble(),
                    item.get("unitsPerDay").asDouble(),
                    item.get("onHand").isNull() ? null : item.get("onHand").asDouble(),
                    item.get("forecastAvailable").isNull() ? null : item.get("forecastAvailable").asDouble(),
                    item.get("leadTimeDays").isNull() ? null : item.get("leadTimeDays").asInt(),
                    item.get("caseQuantity").isNull() ? null : item.get("caseQuantity").asDouble()));
        }
        List<String> gaps = new ArrayList<>();
        for (JsonNode gap : node.get("dataGaps")) gaps.add(gap.asText());
        Map<String, Integer> issues = new LinkedHashMap<>();
        node.get("reviewIssueCounts").fields()
                .forEachRemaining(entry -> issues.put(entry.getKey(), entry.getValue().asInt()));
        return new ReplenishmentPlan(
                node.get("coverageDays").asInt(),
                node.get("itemsNeedingOrder").asInt(),
                top,
                node.get("dataQualityStatus").asText(),
                gaps,
                Instant.parse(node.get("dataAsOf").asText()),
                node.get("dataGapCount").asInt(),
                node.get("inventoryGapCount").asInt(),
                node.get("supplierGapCount").asInt(),
                node.get("costGapCount").asInt(),
                LocalDate.parse(node.get("periodFrom").asText()),
                LocalDate.parse(node.get("periodTo").asText()),
                node.get("timeZone").asText(),
                Instant.parse(node.get("salesDataAsOf").asText()),
                Instant.parse(node.get("inventoryDataAsOf").asText()),
                node.get("toOrderUnits").asDouble(),
                node.get("urgentStockoutCount").asInt(),
                node.get("recentDemandGapCount").asInt(),
                issues,
                node.get("inventoryStatus").asText());
    }

    @Test
    void previewResponseEqualsTheSharedAlignmentContractFixture() throws Exception {
        JsonNode fixture = fixture();
        ReplenishmentPlan plan = planFromFixture(fixture.get("plan"));

        AssistantReplenishmentPreviewResponse preview = AssistantReplenishmentPreviewResponse.from(plan);
        JsonNode actual = MAPPER.valueToTree(preview);

        assertEquals(canonical(fixture.get("preview")), canonical(actual),
                "assistant replenishment preview must expose exactly the canonical snapshot counters");
    }

    private static String canonical(JsonNode node) throws Exception {
        Object value = MAPPER.treeToValue(node, Object.class);
        return MAPPER.writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(value);
    }

    @Test
    void chatBriefReportsTheSameCanonicalSnapshotNumbers() throws Exception {
        ReplenishmentPlan plan = planFromFixture(fixture().get("plan"));
        ReplenishmentWorkspaceService workspace = mock(ReplenishmentWorkspaceService.class);
        when(workspace.replenishmentSnapshot(TENANT, 21, 3, false)).thenReturn(plan);

        String text = new ReplenishmentChatBrief(workspace).brief("哪些商品需要补货？", TENANT);

        assertTrue(text.contains("建议补货（覆盖 21 天）：2 个商品需要补货。"), text);
        assertTrue(text.contains("VB Cans"), text);
        assertTrue(text.contains("Shiraz"), text);
        assertTrue(text.contains("负库存待核对 1 项"), text);
        assertTrue(text.contains("供应商资料不完整 1 项"), text);
        assertTrue(text.contains("缺少有效采购成本 1 项"), text);
        assertTrue(text.contains("近期无销量但此前有销量 1 项"), text);
        verify(workspace).replenishmentSnapshot(TENANT, 21, 3, false);
    }

    @Test
    void storeOpportunitiesBriefCarriesTheSameCanonicalReplenishmentSection() throws Exception {
        JsonNode fixture = fixture();
        ReplenishmentPlan plan = planFromFixture(fixture.get("plan"));
        AssistantReplenishmentPreviewResponse preview = AssistantReplenishmentPreviewResponse.from(plan);
        LocalDate today = LocalDate.parse("2026-12-01");
        LocalDate weekStart = LocalDate.parse("2026-11-30");

        ReportQueryService reports = mock(ReportQueryService.class);
        ReplenishmentWorkspaceService workspace = mock(ReplenishmentWorkspaceService.class);
        when(workspace.replenishmentSnapshot(TENANT)).thenReturn(plan);
        when(reports.weekStart(today, 9L)).thenReturn(weekStart);
        when(reports.nativeOverview(9L, 21L, weekStart, today)).thenReturn(Map.of(
                "revenue", "$1,240.00",
                "transactions", 42L,
                "reportDataStatus", "available",
                "dataAsOf", "2026-12-01T00:00:00Z"));

        AssistantStoreOpportunitiesBriefResponse brief =
                new StoreOpportunitiesBriefService(reports, workspace).build(TENANT);
        AssistantStoreOpportunitiesBriefResponse.OpportunitiesReplenishmentSection section = brief.replenishment();

        assertEquals(preview.coverageDays(), section.coverageDays());
        assertEquals(preview.itemsNeedingOrder(), section.itemsNeedingOrder());
        assertEquals(preview.actionableItemCount(), section.actionableItemCount());
        assertEquals(preview.dataGapCount(), section.dataGapCount());
        assertEquals(preview.inventoryGapCount(), section.inventoryGapCount());
        assertEquals(preview.supplierGapCount(), section.supplierGapCount());
        assertEquals(preview.costGapCount(), section.costGapCount());
        assertEquals(preview.toOrderUnits(), section.toOrderUnits());
        assertEquals(preview.urgentStockoutCount(), section.urgentStockoutCount());
        assertEquals(preview.recentDemandGapCount(), section.recentDemandGapCount());
        assertEquals(preview.reviewIssueCounts(), section.reviewIssueCounts());
        assertEquals(preview.inventoryStatus(), section.inventoryStatus());
        assertEquals(preview.top(), section.top());
        assertEquals(preview.reportDataStatus(), section.reportDataStatus());
        assertEquals(preview.dataAsOf(), section.dataAsOf());
        assertEquals(preview.reportPeriodFrom(), section.reportPeriodFrom());
        assertEquals(preview.reportPeriodTo(), section.reportPeriodTo());
        assertEquals(preview.reportTimeZone(), section.reportTimeZone());
    }

    @Test
    void fixtureProductsDeriveTheSameHeadlineCountersAsTheCanonicalSnapshot() throws Exception {
        JsonNode fixture = fixture();
        JsonNode planNode = fixture.get("plan");
        JsonNode products = fixture.get("pageProducts");

        int orderReadyLines = 0;
        double orderReadyUnits = 0d;
        int urgent = 0;
        int reviewLines = 0;
        Map<String, Integer> issues = new LinkedHashMap<>();
        for (JsonNode product : products) {
            int quantity = product.get("suggestedQuantity").asInt();
            String status = product.get("recommendationStatus").asText();
            if (quantity > 0 && "READY".equals(status)) {
                orderReadyLines++;
                orderReadyUnits += quantity;
            }
            if ("HIGH".equals(product.get("risk").asText())
                    || (product.get("onHand").asDouble() <= 0 && product.get("soldUnits").asInt() > 0)) {
                urgent++;
            }
            if ("REVIEW_DATA".equals(status)) {
                reviewLines++;
                for (JsonNode issue : product.get("dataIssues")) {
                    issues.merge(issue.asText(), 1, Integer::sum);
                }
            }
        }

        assertEquals(planNode.get("itemsNeedingOrder").asInt(), orderReadyLines);
        assertEquals(planNode.get("toOrderUnits").asDouble(), orderReadyUnits);
        assertEquals(planNode.get("urgentStockoutCount").asInt(), urgent);
        assertEquals(planNode.get("dataGapCount").asInt(), reviewLines);
        ObjectNode planIssues = (ObjectNode) planNode.get("reviewIssueCounts");
        assertEquals(planIssues.size(), issues.size());
        var fields = planIssues.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            String issue = entry.getKey();
            Integer planCount = entry.getValue().asInt();
            Integer issueCount = issues.getOrDefault(issue, 0);
            assertEquals(planCount, issueCount, "issue count mismatch for " + issue);
        }
        assertEquals(planIssues.get("NEGATIVE_STOCK").asInt(), (int) issues.getOrDefault("NEGATIVE_STOCK", 0));
    }
}
