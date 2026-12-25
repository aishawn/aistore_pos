package com.orithos.modules.ai;

import com.orithos.modules.ai.dto.AssistantAnswerPart;
import com.orithos.modules.ai.dto.QueryAgentEvidence;
import com.orithos.modules.ai.dto.ReportTable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssistantCompoundAnswerTest {

    @Test
    void numbersEveryIndependentAnswerWithoutChangingItsReportText() {
        var parts = List.of(
                part(1, "昨天销量整体如何", "report_sales", "2026-12-24营业额 AUD 3057.33。", false),
                part(2, "卖的最好的是哪一个", "report_top_product", "2026-12-24单品销量排名：C/DRY CAN 375ML。", false));

        String answer = PosAssistantGraphService.combineAnswers(parts, false, true);

        assertEquals("1. 昨天销量整体如何\n2026-12-24营业额 AUD 3057.33。\n\n"
                + "2. 卖的最好的是哪一个\n2026-12-24单品销量排名：C/DRY CAN 375ML。", answer);
    }

    @Test
    void keepsSuccessfulAnswersWhenOneClauseFailsAndDeclaresTruncation() {
        var parts = List.of(
                part(1, "昨天营业额多少", "report_sales", "昨天营业额 AUD 10.00。", false),
                part(2, "现在库存多少", "unavailable", "这个问题暂时无法查询，请稍后单独重试。", true));

        String answer = PosAssistantGraphService.combineAnswers(parts, true, true);

        assertTrue(answer.contains("1. 昨天营业额多少\n昨天营业额 AUD 10.00。"));
        assertTrue(answer.contains("2. 现在库存多少\n这个问题暂时无法查询"));
        assertTrue(answer.contains("一次最多回答 " + AssistantQuestionDecomposer.MAX_QUESTIONS + " 个问题"));
    }

    @Test
    void everyCompoundClauseCarriesItsOwnEvidenceEnvelope() {
        ReportTable table = new ReportTable(List.of("name"), List.of(Map.of("name", "Peroni")));
        PosAssistantGraphService.AssistantResult result = new PosAssistantGraphService.AssistantResult(
                "thread", "report_top_product_revenue", "商品销售额排行", "answer", Map.of(), null,
                table, 901L, List.of(), List.of(), "query_agent", "query_agent", false, "2026-12-25T00:00:00Z",
                "native_report", "current_authenticated_store", "2026-12-24", "2026-12-24",
                "Australia/Melbourne", "available", List.of(), "report_top_product_revenue");

        AssistantAnswerPart part = PosAssistantGraphService.partFrom(2, "销售额最高的商品", result);

        QueryAgentEvidence evidence = part.evidence();
        assertNotNull(evidence);
        assertEquals("answered", evidence.outcome());
        assertEquals("report_top_product_revenue", evidence.capability());
        assertEquals(901L, evidence.reportId());
        assertEquals(1, evidence.rowCount());
        assertTrue(evidence.coverage().complete());
        assertEquals(List.of("name"), part.table().columns());
        assertEquals(2, part.index());
        assertNull(part(1, "q", "report_sales", "a", false).evidence());
    }

    private static AssistantAnswerPart part(int index, String question, String intent, String answer, boolean failed) {
        return new AssistantAnswerPart(index, question, intent, intent, answer, Map.of(), List.of(),
                null, null, intent, failed ? "unavailable" : "deterministic", false, failed,
                null, failed ? null : "orithos_ledger", failed ? null : "current_authenticated_store",
                null, null, null, failed ? "unavailable" : "available");
    }
}
