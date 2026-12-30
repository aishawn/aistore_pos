package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerLengthPreferenceTest {

    private static final String SALES_ANSWER =
            "2026-12-29营业额 AUD 3982.76，毛利 AUD 922.38（税前营业额减成本）。数据来源：Orithos POS 报表。";

    @Test
    void standardAndMissingPreferenceLeaveTemplateUnchanged() {
        assertEquals(SALES_ANSWER, AnswerLengthPreference.apply(SALES_ANSWER, "standard", true, Map.of()));
        assertEquals(SALES_ANSWER, AnswerLengthPreference.apply(SALES_ANSWER, null, true, Map.of()));
        assertEquals(SALES_ANSWER, AnswerLengthPreference.apply(SALES_ANSWER, "  ", true, Map.of()));
    }

    @Test
    void conciseDropsPureProvenanceFromDeterministicSalesAnswer() {
        String concise = AnswerLengthPreference.apply(SALES_ANSWER, "concise", true, Map.of());

        assertEquals("2026-12-29营业额 AUD 3982.76，毛利 AUD 922.38（税前营业额减成本）。", concise);
        assertFalse(concise.contains("数据来源"));
    }

    @Test
    void conciseDropsEnglishProvenanceSentence() {
        String answer = "Sales for 2026-12-29 were AUD 3982.76. Source: Orithos POS report.";

        assertEquals("Sales for 2026-12-29 were AUD 3982.76.",
                AnswerLengthPreference.apply(answer, "concise", false, Map.of()));
    }

    @Test
    void conciseKeepsCaveatBearingProvenance() {
        String caveat = "当前有正库存 10 件，涉及 3 个商品；1 个商品库存为负。负库存属于数据异常，建议核查库存记录。"
                + "数据来源：Orithos POS 当前门店库存；库存更新时间未提供，建议核实。";

        assertEquals(caveat.trim(), AnswerLengthPreference.apply(caveat, "concise", true, Map.of()));
    }

    @Test
    void conciseKeepsProvenanceLineWhenItCarriesBasisWarning() {
        String answer = "所选期间未发现符合条件的滞销商品。数据来源：Orithos POS 报表；销售数据更新时间无法确认，需核实。";

        assertTrue(AnswerLengthPreference.apply(answer, "concise", true, Map.of()).contains("无法确认"));
    }

    @Test
    void conciseCapsLongRankingListsToTopThree() {
        String answer = "2026-12-29「啤酒」类商品销量排名（按售出件数，前 5 名）：\n"
                + "1. Beer A：售出 10 件，销售额 AUD 50.00\n"
                + "2. Beer B：售出 8 件，销售额 AUD 40.00\n"
                + "3. Beer C：售出 6 件，销售额 AUD 30.00\n"
                + "4. Beer D：售出 4 件，销售额 AUD 20.00\n"
                + "5. Beer E：售出 2 件，销售额 AUD 10.00\n"
                + "数据来源：Orithos POS 已完成销售记录；按销量排序，销售额含 GST。";

        String concise = AnswerLengthPreference.apply(answer, "concise", true, Map.of());

        assertTrue(concise.contains("1. Beer A"));
        assertTrue(concise.contains("3. Beer C"));
        assertFalse(concise.contains("4. Beer D"));
        assertFalse(concise.contains("5. Beer E"));
        assertTrue(concise.contains("仅显示前 3 项，共 5 项"));
        assertFalse(concise.contains("数据来源"));
    }

    @Test
    void conciseDoesNotCapNonRankingNumberedInstructions() {
        String answer = "请按以下步骤处理：\n1. 核对现金\n2. 核对刷卡\n3. 核对凭证\n4. 确认关班\n5. 打印小票";

        assertEquals(answer, AnswerLengthPreference.apply(answer, "concise", true, Map.of()));
    }

    @Test
    void detailedAppendsRecordedProvenance() {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("report_period_from", "2026-12-29");
        evidence.put("report_period_to", "2026-12-29");
        evidence.put("report_time_zone", "Australia/Melbourne");
        evidence.put("report_store_scope", "current_authenticated_store");
        evidence.put("report_data_source", "orithos_ledger");
        evidence.put("report_data_as_of", "2026-12-29T02:30:00Z");
        evidence.put("report_data_status", "available");
        String answer = "2026-12-29营业额 AUD 3982.76。";

        String detailed = AnswerLengthPreference.apply(answer, "detailed", true, evidence);

        assertTrue(detailed.startsWith(answer + "\n\n明细口径："));
        assertTrue(detailed.contains("统计区间：2026-12-29"));
        assertTrue(detailed.contains("时区 Australia/Melbourne"));
        assertTrue(detailed.contains("门店范围：当前登录门店"));
        assertTrue(detailed.contains("数据来源：Orithos POS 账本"));
        assertTrue(detailed.contains("数据截至：2026-12-29T02:30:00Z"));
        assertTrue(detailed.contains("数据状态：可用"));
        assertTrue(detailed.length() > answer.length());
    }

    @Test
    void detailedEnglishUsesEnglishLabels() {
        Map<String, Object> evidence = Map.of(
                "report_period_from", "2026-12-21",
                "report_period_to", "2026-12-27",
                "report_time_zone", "Australia/Melbourne",
                "report_store_scope", "current_authenticated_store",
                "report_data_source", "orithos_ledger",
                "report_data_status", "incomplete");
        String answer = "Sales for last week were AUD 34316.76.";

        String detailed = AnswerLengthPreference.apply(answer, "detailed", false, evidence);

        assertTrue(detailed.contains("Details: Period: 2026-12-21 to 2026-12-27 (Australia/Melbourne)"));
        assertTrue(detailed.contains("Scope: current signed-in store"));
        assertTrue(detailed.contains("Source: Orithos POS ledger"));
        assertTrue(detailed.contains("Data status: incomplete"));
    }

    @Test
    void detailedWithoutEvidenceLeavesAnswerUnchanged() {
        String answer = "2026-12-29营业额 AUD 3982.76。";

        assertEquals(answer, AnswerLengthPreference.apply(answer, "detailed", true, Map.of()));
        assertEquals(answer, AnswerLengthPreference.apply(answer, "detailed", true, null));
    }

    @Test
    void blankAnswerIsReturnedAsIs() {
        assertEquals("", AnswerLengthPreference.apply("", "concise", true, Map.of()));
        assertEquals("  ", AnswerLengthPreference.apply("  ", "detailed", true, Map.of()));
        assertEquals(null, AnswerLengthPreference.apply(null, "concise", true, Map.of()));
    }
}
