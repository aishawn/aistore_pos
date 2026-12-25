package com.orithos.modules.ai;

import com.orithos.modules.ai.dto.AssistantAnswerPart;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    private static AssistantAnswerPart part(int index, String question, String intent, String answer, boolean failed) {
        return new AssistantAnswerPart(index, question, intent, intent, answer, Map.of(), List.of(),
                null, null, intent, failed ? "unavailable" : "deterministic", false, failed,
                null, failed ? null : "orithos_ledger", failed ? null : "current_authenticated_store",
                null, null, null, failed ? "unavailable" : "available");
    }
}
