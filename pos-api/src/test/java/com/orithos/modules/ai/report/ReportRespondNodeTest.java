package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReportRespondNodeTest {

    private final AiReportAuditService auditService = mock(AiReportAuditService.class);
    private final ReportRespondNode node = new ReportRespondNode(auditService);

    @Test
    void revenueRankingDisclosesSalesOrderingAndUnitsSeparately() {
        OverAllState state = state("", List.of(
                Map.of("name", "A", "units_sold", 7, "sales_amount", BigDecimal.valueOf(685.93)),
                Map.of("name", "B", "units_sold", 169, "sales_amount", BigDecimal.valueOf(416.94))),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_revenue"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天销售额最高的商品是什么？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.startsWith("2026-12-24单品销售额排名（按销售额，前 2 名）："));
        assertTrue(answer.contains("1. A：销售额 AUD 685.93，售出 7 件"));
        assertTrue(answer.contains("2. B：销售额 AUD 416.94，售出 169 件"));
        assertTrue(answer.contains("第 1 名比第 2 名多 AUD 268.99 销售额"));
        assertTrue(answer.contains("按销售额排序"));
    }

    @Test
    void emptyFilteredRankingNamesTheCategoryInsteadOfClaimingTheWholeStoreHadNoSales() {
        OverAllState state = state("", List.of(), "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-24", "to", "2026-12-24", "category", "红酒")));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天哪款红酒最畅销？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("「红酒」商品"));
        assertTrue(answer.contains("没有找到"));
        assertFalse(answer.startsWith("所选期间没有已完成销售记录"));
    }

    @Test
    void emptyDayIsReportedAsAValidNoDataResultAndAudited() {
        OverAllState state = state("", List.of());

        Map<String, Object> result = node.apply(state);

        assertEquals("No completed sales found for 2026-10-20. Try a wider range — for example ask: sales last 7 days, or yesterday / last week.", result.get("answer"));
        verify(auditService).record(state);
    }

    @Test
    void salesSummaryIncludesAudAndUsesSingularDayForSingleDate() {
        OverAllState state = state("", List.of(Map.of("date", "2026-10-16", "sales", 12.99)),
                "2026-10-16", "2026-10-16");

        assertEquals("Sales for 2026-10-16 total AUD 12.99 (1 day).", node.apply(state).get("answer"));
    }

    @Test
    void salesSummaryUsesPluralDaysForMultiDayRange() {
        OverAllState state = state("", List.of(
                Map.of("date", "2026-10-19", "sales", 12.99),
                Map.of("date", "2026-10-20", "sales", 5.01)), "2026-10-19", "2026-10-20");

        assertEquals("Sales for 2026-10-19 to 2026-10-20 total AUD 18.00 (2 days).",
                node.apply(state).get("answer"));
    }

    @Test
    void topCategoryAnswerRanksUnitsAndShowsSalesValueInChinese() {
        OverAllState state = state("", List.of(
                Map.of("category", "Beer Local", "units_sold", 420, "sales_amount", BigDecimal.valueOf(2100)),
                Map.of("category", "Wine", "units_sold", 180, "sales_amount", BigDecimal.valueOf(3600))),
                "2026-11-23", "2026-11-26");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_category"));
        when(state.value("question", String.class)).thenReturn(Optional.of("本周哪类商品卖得最好"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.startsWith("2026-11-23 至 2026-11-26品类销量排名（按售出件数，前 2 名）："));
        assertTrue(answer.contains("1. Beer Local：售出 420 件，销售额 AUD 2100.00"));
        assertTrue(answer.contains("2. Wine：售出 180 件，销售额 AUD 3600.00"));
        assertTrue(answer.contains("销售额含 GST"));
        assertTrue(answer.contains("金额仅供参考"));
    }

    @Test
    void authoritativeSalesAnswerIncludesProfitAndExplainsItsBasis() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("Sales for 2026-10-16 were AUD 125.50 and gross profit was AUD 40.25 (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void gstInclusiveQuestionDisclosesSalesAndProfitTaxBasisSeparately() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("What were yesterday's sales including GST?"));

        assertEquals("Sales for 2026-10-16 were AUD 125.50 (sales include GST) and gross profit was AUD 40.25 (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void chineseGstInclusiveQuestionWithWhitespaceDisclosesSalesTaxBasis() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天营业额含 GST"));

        assertEquals("2026-10-16营业额 AUD 125.50（销售额含 GST），毛利 AUD 40.25（税前营业额减成本）。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesAnswerIncludesTransactionCountWhenRequested() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of(
                "What were sales, gross profit and transaction count yesterday?"));

        assertEquals("Sales for 2026-10-16 were AUD 125.50 and gross profit was AUD 40.25 across 4 sales transactions (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesDisclosesRefundsIncludedInNetRevenue() {
        OverAllState state = state("", List.of(Map.of("sales", 5284.66, "grossSales", 5294.14,
                "refunds", 9.48, "refundTransactions", 2, "grossProfit", "",
                "costAvailable", false, "transactions", 168)), "2026-11-14", "2026-11-14");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("Sales for 2026-11-14 were AUD 5284.66 after AUD 9.48 in refunds across 2 refund transactions (gross sales AUD 5294.14); gross profit is unavailable because sale cost data is incomplete. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void chineseSalesAnswerDisclosesRefundsIncludedInNetRevenue() {
        OverAllState state = state("", List.of(Map.of("sales", 5284.66, "grossSales", 5294.14,
                "refunds", 9.48, "refundTransactions", 2, "grossProfit", "",
                "costAvailable", false, "transactions", 168)), "2026-11-14", "2026-11-14");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("11月14日营业额多少？"));

        assertEquals("2026-11-14营业额 AUD 5284.66（退款 AUD 9.48，共 2 笔，退款前销售额 AUD 5294.14）；毛利暂不可用，销售成本数据不完整。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void chineseSalesAnswerUsesChineseWordForMultiDayDateRange() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", "",
                "costAvailable", false, "transactions", 4)), "2026-10-16", "2026-10-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("這段期間營業額多少？"));

        assertEquals("2026-10-16 至 2026-10-20营业额 AUD 125.50；毛利暂不可用，销售成本数据不完整。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void emptyChineseSalesRangeReportsNoDataInChinese() {
        OverAllState state = state("", List.of(), "2026-11-01", "2026-11-20");
        when(state.value("question", String.class)).thenReturn(Optional.of("这段时间营业额多少？"));

        assertEquals("2026-11-01 至 2026-11-20没有已完成销售记录。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void chineseRefundOnlyRangeUsesChineseDateSeparator() {
        OverAllState state = state("", List.of(Map.of("sales", -9.48, "grossSales", 0.00,
                "refunds", 9.48, "refundTransactions", 1, "transactions", 0,
                "grossProfit", -8.62, "costAvailable", true)), "2026-11-01", "2026-11-20");
        when(state.value("question", String.class)).thenReturn(Optional.of("这段时间退款后营业额多少？"));

        assertEquals("2026-11-01 至 2026-11-20没有已完成销售交易；退款 AUD 9.48，共 1 笔，净营业额 AUD -9.48。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void chineseAverageTicketUsesChineseDateSeparator() {
        OverAllState state = state("", List.of(Map.of("aov", 25.50, "tickets", 4)),
                "2026-11-01", "2026-11-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));
        when(state.value("question", String.class)).thenReturn(Optional.of("这段时间平均客单价多少？"));

        assertEquals("2026-11-01 至 2026-11-20平均客单价 AUD 25.50，基于 4 笔销售交易。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void emptyChineseAverageTicketRangeReportsNoDataInChinese() {
        OverAllState state = state("", List.of(), "2026-11-01", "2026-11-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));
        when(state.value("question", String.class)).thenReturn(Optional.of("这段时间平均客单价多少？"));

        assertEquals("2026-11-01 至 2026-11-20没有已完成销售记录。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void refundOnlyDayReportsTheRefundAndNegativeNetSales() {
        OverAllState state = state("", List.of(Map.of("sales", -9.48, "grossSales", 0.00,
                "refunds", 9.48, "refundTransactions", 1, "transactions", 0,
                "grossProfit", -8.62, "costAvailable", true)),
                "2026-11-14", "2026-11-14");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("No completed sale transactions were recorded for 2026-11-14; AUD 9.48 in refunds across 1 refund transaction resulted in net sales of AUD -9.48. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesAnswerUsesChineseExGstGrossProfitBasis() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天毛利是多少？"));

        assertEquals("2026-10-16营业额 AUD 125.50，毛利 AUD 40.25（税前营业额减成本）。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesDoesNotReportProfitWhenTaxCoverageIsIncomplete() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", "",
                "costAvailable", true, "profitUnavailableReason", "tax", "transactions", 4)),
                "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("Sales for 2026-10-16 were AUD 125.50; gross profit is unavailable because sale tax data is incomplete. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesDoesNotInventProfitWhenCostsAreIncomplete() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", "",
                "costAvailable", false, "transactions", 4)), "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("Sales for 2026-10-16 were AUD 125.50; gross profit is unavailable because sale cost data is incomplete. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void authoritativeSalesExplainsWhenProfitIsHiddenByCostPermission() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", "",
                "costAvailable", false, "profitUnavailableReason", "permission", "transactions", 4)),
                "2026-10-16", "2026-10-16");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        assertEquals("Sales for 2026-10-16 were AUD 125.50; gross profit is unavailable because your account cannot view cost data. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void explicitDateComparisonReportsBothDatesAndAuthoritativeMetrics() {
        OverAllState state = state("", List.of(Map.of("comparison", true,
                "firstDate", "2026-10-14", "secondDate", "2026-10-15",
                "first", Map.of("sales", 100.00, "grossProfit", 30.00, "costAvailable", true, "transactions", 2),
                "second", Map.of("sales", 120.00, "grossProfit", 35.00, "costAvailable", true, "transactions", 3))),
                "2026-10-14", "2026-10-15");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        assertEquals("Sales on 2026-10-14 were AUD 100.00; sales on 2026-10-15 were AUD 120.00; gross profit was AUD 30.00 and AUD 35.00 (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void comparisonDoesNotReportProfitWhenEitherCostCoverageIsIncomplete() {
        OverAllState state = state("", List.of(Map.of("comparison", true,
                "firstDate", "2026-10-14", "secondDate", "2026-10-15",
                "first", Map.of("sales", 100.00, "grossProfit", 30.00, "costAvailable", true, "transactions", 2),
                "second", Map.of("sales", 120.00, "grossProfit", "", "costAvailable", false, "transactions", 3))),
                "2026-10-14", "2026-10-15");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        assertEquals("Sales on 2026-10-14 were AUD 100.00; sales on 2026-10-15 were AUD 120.00. Gross profit comparison is unavailable because sale cost data is incomplete for at least one date. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void comparisonDisclosesRefundsForTheAffectedDate() {
        OverAllState state = state("", List.of(Map.of("comparison", true,
                "firstDate", "2026-11-14", "secondDate", "2026-11-15",
                "first", Map.of("sales", 5284.66, "grossSales", 5294.14, "refunds", 9.48,
                        "refundTransactions", 2, "grossProfit", "", "costAvailable", false, "transactions", 168),
                "second", Map.of("sales", 100.00, "grossSales", 100.00, "refunds", 0.00,
                        "refundTransactions", 0, "grossProfit", 20.00, "costAvailable", true, "transactions", 4))),
                "2026-11-14", "2026-11-15");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        assertEquals("Sales on 2026-11-14 were AUD 5284.66; sales on 2026-11-15 were AUD 100.00; refunds: 2026-11-14 AUD 9.48 (2 refund transactions; gross sales AUD 5294.14). Gross profit comparison is unavailable because sale cost data is incomplete for at least one date. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void comparisonReportsNoDataWhenNeitherDateHasCompletedSales() {
        OverAllState state = state("", List.of(Map.of("comparison", true,
                "firstDate", "2026-10-14", "secondDate", "2026-10-15",
                "first", Map.of("sales", 0, "transactions", 0, "costAvailable", true),
                "second", Map.of("sales", 0, "transactions", 0, "costAvailable", true))),
                "2026-10-14", "2026-10-15");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        assertEquals("No completed sales were found on 2026-10-14 or 2026-10-15. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void relativeEnglishComparisonNamesBothPeriodsAndDelta() {
        OverAllState state = state("", List.of(Map.ofEntries(
                Map.entry("comparison", true),
                Map.entry("firstDate", "2026-12-29"), Map.entry("secondDate", "2026-12-27"),
                Map.entry("firstFrom", "2026-12-29"), Map.entry("firstTo", "2026-12-29"),
                Map.entry("secondFrom", "2026-12-27"), Map.entry("secondTo", "2026-12-27"),
                Map.entry("firstLabel", "昨天"), Map.entry("secondLabel", "大前天"),
                Map.entry("firstEnglishLabel", "yesterday"), Map.entry("secondEnglishLabel", "the day before yesterday"),
                Map.entry("first", Map.of("sales", 15001.00, "grossProfit", 3000.00,
                        "costAvailable", true, "transactions", 771)),
                Map.entry("second", Map.of("sales", 13050.00, "grossProfit", 2600.00,
                        "costAvailable", true, "transactions", 680)))),
                "2026-12-29", "2026-12-27");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of(
                "Compare sales yesterday with the day before yesterday"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("en"));

        assertEquals("Sales for yesterday (2026-12-29) were AUD 15001.00; sales for the day before yesterday (2026-12-27) were AUD 13050.00; yesterday was AUD 1951.00 more than the day before yesterday (+15.0%); gross profit was AUD 3000.00 and AUD 2600.00 (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void relativeChineseComparisonNamesBothPeriodsRefundsAndDelta() {
        OverAllState state = state("", List.of(Map.ofEntries(
                Map.entry("comparison", true),
                Map.entry("firstDate", "2026-12-29"), Map.entry("secondDate", "2026-12-28"),
                Map.entry("firstFrom", "2026-12-29"), Map.entry("firstTo", "2026-12-29"),
                Map.entry("secondFrom", "2026-12-28"), Map.entry("secondTo", "2026-12-28"),
                Map.entry("firstLabel", "昨天"), Map.entry("secondLabel", "前天"),
                Map.entry("firstEnglishLabel", "yesterday"), Map.entry("secondEnglishLabel", "the day before yesterday"),
                Map.entry("first", Map.of("sales", 100.00, "grossProfit", 20.00, "costAvailable", true,
                        "transactions", 2, "refunds", 9.48, "refundTransactions", 2, "grossSales", 109.48)),
                Map.entry("second", Map.of("sales", 120.00, "grossProfit", 30.00, "costAvailable", true,
                        "transactions", 3)))),
                "2026-12-29", "2026-12-28");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天和前天营业额对比"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("zh"));

        assertEquals("昨天（2026-12-29）营业额 AUD 100.00；前天（2026-12-28）营业额 AUD 120.00；昨天较前天减少 AUD 20.00（-16.7%）；退款拆分：昨天（2026-12-29）退款 AUD 9.48（2 笔，退款前销售额 AUD 109.48）；毛利分别为 AUD 20.00 和 AUD 30.00（税前营业额减成本）。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void relativeMultiDayComparisonShowsDateRangeAndUnchangedDelta() {
        OverAllState state = state("", List.of(Map.ofEntries(
                Map.entry("comparison", true),
                Map.entry("firstDate", "2026-12-21"), Map.entry("secondDate", "2026-12-14"),
                Map.entry("firstFrom", "2026-12-21"), Map.entry("firstTo", "2026-12-27"),
                Map.entry("secondFrom", "2026-12-14"), Map.entry("secondTo", "2026-12-20"),
                Map.entry("firstLabel", "上周"), Map.entry("secondLabel", "上上周"),
                Map.entry("firstEnglishLabel", "last week"), Map.entry("secondEnglishLabel", "the week before last"),
                Map.entry("first", Map.of("sales", 500.00, "costAvailable", false, "transactions", 5)),
                Map.entry("second", Map.of("sales", 500.00, "costAvailable", false, "transactions", 4)))),
                "2026-12-21", "2026-12-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("上周和上上周营业额对比"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("zh"));

        assertEquals("上周（2026-12-21 至 2026-12-27）营业额 AUD 500.00；上上周（2026-12-14 至 2026-12-20）营业额 AUD 500.00；上周与上上周持平。毛利对比暂不可用，因为至少一个日期的销售成本数据不完整。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void relativeComparisonWithoutPriorSalesOmitsPercent() {
        OverAllState state = state("", List.of(Map.ofEntries(
                Map.entry("comparison", true),
                Map.entry("firstDate", "2026-12-29"), Map.entry("secondDate", "2026-12-28"),
                Map.entry("firstFrom", "2026-12-29"), Map.entry("firstTo", "2026-12-29"),
                Map.entry("secondFrom", "2026-12-28"), Map.entry("secondTo", "2026-12-28"),
                Map.entry("firstLabel", "昨天"), Map.entry("secondLabel", "前天"),
                Map.entry("firstEnglishLabel", "yesterday"), Map.entry("secondEnglishLabel", "the day before yesterday"),
                Map.entry("first", Map.of("sales", 50.00, "grossProfit", 10.00,
                        "costAvailable", true, "transactions", 1)),
                Map.entry("second", Map.of("sales", 0.00, "grossProfit", 0.00,
                        "costAvailable", true, "transactions", 0)))),
                "2026-12-29", "2026-12-28");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of(
                "Compare sales yesterday with the day before yesterday"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("en"));

        assertEquals("Sales for yesterday (2026-12-29) were AUD 50.00; sales for the day before yesterday (2026-12-28) were AUD 0.00; yesterday was AUD 50.00 more than the day before yesterday; gross profit was AUD 10.00 and AUD 0.00 (ex-GST sales less cost). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void quantitySummaryUsesUnitsInsteadOfAud() {
        OverAllState state = state("", List.of(
                Map.of("date", "2026-10-19", "qty", 2.25),
                Map.of("date", "2026-10-20", "qty", 3.5)), "2026-10-19", "2026-10-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));

        assertEquals("Quantity sold for 2026-10-19 to 2026-10-20 total 5.75 units (2 days).",
                node.apply(state).get("answer"));
    }

    @Test
    void productQuantitySummaryNamesProductAndFollowsChineseQuestionLanguage() {
        OverAllState state = state("", List.of(Map.of("date", "2026-12-03", "qty", 7)),
                "2026-12-03", "2026-12-03");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天卖出了多少瓶 Amstel？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-03", "to", "2026-12-03", "product_name", "Amstel")));

        assertEquals("2026-12-03商品「Amstel」售出 7 件（1 个有销售记录的日期）。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void categoryQuantitySummaryNamesTheCategoryScopeInsteadOfCallingItAProduct() {
        OverAllState state = state("", List.of(Map.of("date", "2026-12-24", "qty", 852)),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of("2026-12-24 啤酒一共卖了多少瓶？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-24", "to", "2026-12-24", "category", "beer")));

        assertEquals("2026-12-24「beer」类商品售出 852 件（1 个有销售记录的日期）。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void englishCategoryQuantitySummaryUsesCategoryWording() {
        OverAllState state = state("", List.of(Map.of("date", "2026-12-24", "qty", 852)),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of(
                "How many cans of beer did we sell on 2026-12-24?"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-24", "to", "2026-12-24", "category", "beer")));

        assertEquals("Products in the \"beer\" category sold 852 units for 2026-12-24 "
                        + "(1 day with sales). Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void missingProductSalesDetailIsNotReportedAsZeroOrMissingProduct() {
        OverAllState state = state("", List.of(), "2026-12-03", "2026-12-03");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天卖出了多少瓶 Amstel？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-03", "to", "2026-12-03", "product_name", "Amstel")));

        assertEquals("2026-12-03的销售明细中没有找到商品「Amstel」的记录；这不表示商品不存在或库存为零。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void averageTicketSummaryIncludesAudAndNamesItsSalesTransactionCount() {
        OverAllState state = state("", List.of(Map.of("sales", 12.99, "tickets", 1, "aov", 12.99)));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));

        assertEquals("Average Ticket for 2026-10-20 is AUD 12.99 across 1 sale transaction. Source: Orithos POS report.",
                node.apply(state).get("answer"));
    }

    @Test
    void averageTicketSummaryFollowsChineseQuestionLanguage() {
        OverAllState state = state("", List.of(Map.of("sales", 5178.94, "tickets", 185, "aov", 27.99)),
                "2026-11-12", "2026-11-12");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天平均客单价是多少？"));

        assertEquals("2026-11-12平均客单价 AUD 27.99，基于 185 笔销售交易。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void emptyAverageTicketPeriodReportsNoSalesInChinese() {
        OverAllState state = state("", List.of(), "2026-11-11", "2026-11-11");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_aov"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天平均客单价是多少？"));

        assertEquals("2026-11-11没有已完成销售记录。数据来源：Orithos POS 报表。",
                node.apply(state).get("answer"));
    }

    @Test
    void unavailableNativeDataIsNotReportedAsAnEmptyDay() {
        assertError("NATIVE_REPORT_UNAVAILABLE", "Orithos reporting is temporarily unavailable. Please try again.");
    }

    @Test
    void unavailableStockSourceOffersAReadOnlyFallbackInsteadOfSayingTheProductIsMissing() {
        OverAllState state = state("NATIVE_REPORT_UNAVAILABLE", List.of());
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_stock"));

        assertEquals("I could not read Orithos stock data right now. Open the stock list to check manually, or try again shortly.",
                node.apply(state).get("answer"));
    }

    @Test
    void emptyStockAndDeadStockUseDomainSpecificGuidance() {
        OverAllState stock = state("", List.of());
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        assertEquals("No matching stock found. Check the name in Products, try a barcode, or open Stock list.", node.apply(stock).get("answer"));

        OverAllState deadStock = state("", List.of());
        when(deadStock.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        assertEquals("No dead-stock items found for the selected period."
                        + " Try asking for dead stock last 60 days if you want a wider window.",
                node.apply(deadStock).get("answer"));
    }

    @Test
    void stockSummarySeparatesPositiveUnitsFromNegativeSkuAnomalies() {
        OverAllState state = state("", List.of(Map.of("positiveUnits", 53409L, "positiveSkus", 3063L,
                "negativeSkus", 5373L, "totalSkus", 10859L)));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_stock_summary"));
        when(state.value("question", String.class)).thenReturn(Optional.of("当前库存有多少件？"));

        assertEquals("当前有正库存 53409 件，涉及 3063 个商品；10859 个有效商品中有 5373 个商品库存为负。"
                        + "负库存属于数据异常，建议核查库存记录。数据来源：Orithos POS 当前门店库存；库存更新时间未提供，建议核实。",
                node.apply(state).get("answer"));
    }

    @Test
    void deadStockAnswerDisclosesUnknownSalesFreshnessWhenRowsExist() {
        OverAllState state = state("", List.of(Map.of("name", "Wine", "on_hand", 3, "sold_qty", 0)),
                "2026-10-01", "2026-10-30");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("哪些商品滞销？"));
        when(state.value("report_data_status", String.class)).thenReturn(Optional.of("incomplete"));

        String answer = (String) node.apply(state).get("answer");

        assertEquals("最近30天内，发现 1 个滞销商品（当前库存大于0，期间销量为0）。包括：Wine。"
                        + "数据来源：Orithos 当前库存及 POS 销售记录；销售统计区间：2026-10-01 至 2026-10-30。"
                        + "销售数据更新时间及完整性无法确认，以上结果需核实。",
                answer);
    }

    @Test
    void emptyDeadStockResultDoesNotClaimNoItemsWhenSalesFreshnessIsUnknown() {
        OverAllState state = state("", List.of(), "2026-10-01", "2026-10-30");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(state.value("question", String.class)).thenReturn(Optional.of("有哪些滞销商品？"));
        when(state.value("report_data_status", String.class)).thenReturn(Optional.of("incomplete"));

        String answer = (String) node.apply(state).get("answer");

        assertEquals("无法确认所选期间是否确实没有滞销商品。销售数据更新时间及完整性无法确认，以上结果需核实。", answer);
    }

    @Test
    void stockAnswerFollowsChineseQuestionLanguage() {
        OverAllState stock = state("", List.of(Map.of(
                "name", "Blickinstal Black on Black Shiraz 750ML", "quantity", 3)));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("店里还有 Shiraz 吗？"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of(
                "query", "Shiraz", "from", "2026-11-13", "to", "2026-11-14")));

        assertEquals("Blickinstal Black on Black Shiraz 750ML库存：3 件（库存更新时间未知，请核实）",
                node.apply(stock).get("answer"));
    }

    @Test
    void stockAnswerShowsTheTrustedInventoryAsOfTime() {
        String product = "-196 LEMON P/F 6% 330ML";
        OverAllState stock = state("", List.of(Map.of(
                "name", product, "quantity", 100, "dataAsOf", "2026-11-19T06:15:00Z")));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("How much stock is left?"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", product)));

        assertEquals(product + ": 100 (inventory updated: 2026-11-19T06:15:00Z)",
                node.apply(stock).get("answer"));
    }

    @Test
    void incompleteStockFreshnessLabelsTheQuantityAsLastRecordedAndUnverified() {
        OverAllState stock = state("", List.of(Map.of(
                "name", "Amstel 5% Dutch Pale Lager 500mL", "quantity", 120,
                "dataAsOf", "2026-11-26T23:49:42Z")));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("How many Amstel are in stock?"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", "Amstel")));
        when(stock.value("report_data_status", String.class)).thenReturn(Optional.of("incomplete"));

        String answer = String.valueOf(node.apply(stock).get("answer"));

        assertTrue(answer.contains("last recorded stock"));
        assertTrue(answer.contains("current inventory cannot be confirmed"));
        assertTrue(answer.contains("2026-11-26T23:49:42Z"));
    }

    @Test
    void stockAnswerAsksForAnExactProductWhenMultipleMatchesExist() {
        String asOf = "2026-11-19T06:15:00Z";
        List<Map<String, Object>> rows = List.of(
                Map.of("name", "A Shiraz", "quantity", 3, "dataAsOf", asOf),
                Map.of("name", "B Shiraz", "quantity", 5, "dataAsOf", asOf));
        OverAllState english = state("", rows);
        when(english.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(english.value("question", String.class)).thenReturn(Optional.of("How much Shiraz stock?"));
        when(english.value("slots")).thenReturn(Optional.of(Map.of("query", "Shiraz")));

        String englishAnswer = String.valueOf(node.apply(english).get("answer"));
        assertTrue(englishAnswer.contains("A Shiraz"));
        assertTrue(englishAnswer.contains("B Shiraz"));
        assertTrue(englishAnswer.contains("exact product name or barcode"));
        assertFalse(englishAnswer.contains("total 8 units"));
        assertFalse(englishAnswer.contains(" 3;"));

        OverAllState chinese = state("", rows);
        when(chinese.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(chinese.value("question", String.class)).thenReturn(Optional.of("西拉现在有多少库存"));
        when(chinese.value("slots")).thenReturn(Optional.of(Map.of("query", "Shiraz")));

        String chineseAnswer = String.valueOf(node.apply(chinese).get("answer"));
        assertTrue(chineseAnswer.contains("A Shiraz"));
        assertTrue(chineseAnswer.contains("B Shiraz"));
        assertTrue(chineseAnswer.contains("准确商品名称或条码"));
        assertFalse(chineseAnswer.contains("库存合计 8 件"));
        assertFalse(chineseAnswer.contains("A Shiraz 3"));
    }

    @Test
    void stockAnswerNeverTotalsATruncatedSetOfProductMatches() {
        String asOf = "2026-11-19T06:15:00Z";
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            rows.add(Map.of("name", "Shiraz " + i, "quantity", 2, "dataAsOf", asOf));
        }
        OverAllState stock = state("", rows);
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("How much Shiraz stock?"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", "Shiraz")));

        String answer = String.valueOf(node.apply(stock).get("answer"));
        assertTrue(answer.startsWith("At least 50 products match Shiraz:"));
        assertTrue(answer.contains("specify the exact product name or barcode"));
        assertFalse(answer.contains("100 units"));
    }

    @Test
    void stockAnswerDoesNotExposePartialNegativeTotalsForAmbiguousMatches() {
        String asOf = "2026-11-19T06:15:00Z";
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            rows.add(Map.of("name", "Shiraz " + i, "quantity", i == 0 ? -1413 : 0, "dataAsOf", asOf));
        }
        OverAllState stock = state("", rows);
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("西拉现在有多少库存"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", "Shiraz")));

        String answer = String.valueOf(node.apply(stock).get("answer"));
        assertTrue(answer.startsWith("至少 50 个商品匹配 Shiraz："));
        assertTrue(answer.contains("准确商品名称或条码"));
        assertFalse(answer.contains("-1413"));
        assertFalse(answer.contains("库存小计"));
    }

    @Test
    void exactProductWithNegativeStockIsMarkedForReview() {
        String product = "Example Shiraz 750ML";
        OverAllState stock = state("", List.of(Map.of("name", product, "quantity", -4,
                "dataAsOf", "2026-11-19T06:15:00Z")));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("How much Example Shiraz is in stock?"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", product)));

        String answer = String.valueOf(node.apply(stock).get("answer"));

        assertTrue(answer.contains("system-recorded stock is -4"));
        assertTrue(answer.contains("negative stock is a data anomaly"));
        assertTrue(answer.contains("2026-11-19T06:15:00Z"));
    }

    @Test
    void stockAnswerLabelsMissingInventoryAsOfAsUnknown() {
        String product = "-196 LEMON P/F 6% 330ML";
        OverAllState stock = state("", List.of(Map.of("name", product, "quantity", 100)));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("还剩多少库存？"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", product)));

        assertEquals(product + "库存：100 件（库存更新时间未知，请核实）",
                node.apply(stock).get("answer"));
    }

    @Test
    void exactEnglishStockLookupDoesNotRepeatTheProductName() {
        String product = "-196 LEMON P/F 6% 330ML";
        OverAllState stock = state("", List.of(Map.of("name", product, "quantity", 100)));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("How many are in stock?"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", product)));

        assertEquals(product + ": 100 (inventory update time unknown; verify before relying on it)",
                node.apply(stock).get("answer"));
    }

    @Test
    void exactChineseStockLookupDoesNotRepeatTheProductName() {
        String product = "-196 LEMON P/F 6% 330ML";
        OverAllState stock = state("", List.of(Map.of("name", product, "quantity", 100)));
        when(stock.value("intent", String.class)).thenReturn(Optional.of("report_stock"));
        when(stock.value("question", String.class)).thenReturn(Optional.of("该商品还剩多少库存？"));
        when(stock.value("slots")).thenReturn(Optional.of(Map.of("query", product)));

        assertEquals(product + "库存：100 件（库存更新时间未知，请核实）", node.apply(stock).get("answer"));
    }

    @Test
    void deadStockAndCashValueAnswersFollowChineseQuestionLanguage() {
        OverAllState deadStock = state("", List.of(Map.of("name", "Wine", "on_hand", 3, "sold_qty", 0)));
        when(deadStock.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(deadStock.value("question", String.class)).thenReturn(Optional.of("连续30天没有销售的商品有哪些？"));
        assertEquals("最近30天内，发现 1 个滞销商品（当前库存大于0，期间销量为0）。包括：Wine。"
                        + "数据来源：Orithos 当前库存及 POS 销售记录；销售统计区间：2026-10-20。",
                node.apply(deadStock).get("answer"));

        OverAllState stockValue = state("", List.of(Map.of("name", "Wine", "inventory_value", 12.5)));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("哪些库存占用了最多现金？"));
        org.junit.jupiter.api.Assertions.assertTrue(((String) node.apply(stockValue).get("answer")).contains("库存资金占用"));
    }

    @Test
    void chineseDeadStockTopFiftyUsesNaturalCountAndDateRange() {
        List<Map<String, Object>> rows = java.util.stream.IntStream.range(0, 50)
                .mapToObj(index -> Map.<String, Object>of("name", "Wine " + index, "on_hand", 3, "sold_qty", 0))
                .toList();
        OverAllState deadStock = state("", rows, "2026-10-21", "2026-11-19");
        when(deadStock.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(deadStock.value("question", String.class)).thenReturn(Optional.of("连续30天没有销售的商品有哪些？"));
        when(deadStock.value("report_data_status", String.class)).thenReturn(Optional.of("incomplete"));

        assertEquals("最近30天内符合条件的滞销商品，最多展示前50个（当前库存大于0，期间销量为0）。"
                        + "数据来源：Orithos 当前库存及 POS 销售记录；销售统计区间：2026-10-21 至 2026-11-19。"
                        + "销售数据更新时间及完整性无法确认，以上结果需核实。",
                node.apply(deadStock).get("answer"));
    }

    @Test
    void emptyChineseDeadStockResultStaysInChinese() {
        OverAllState deadStock = state("", List.of());
        when(deadStock.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
        when(deadStock.value("question", String.class)).thenReturn(Optional.of("有哪些滞销商品？"));
        when(deadStock.value("report_data_status", String.class)).thenReturn(Optional.of("incomplete"));

        assertEquals("无法确认所选期间是否确实没有滞销商品。销售数据更新时间及完整性无法确认，以上结果需核实。",
                node.apply(deadStock).get("answer"));
    }

    @Test
    void stockValueAnswerSeparatesStorewideTotalFromTopEightSubtotal() {
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 1; i <= 10; i++) {
            BigDecimal value = BigDecimal.valueOf(i * 10L);
            total = total.add(value);
            rows.add(new java.util.HashMap<>(Map.of("name", "Product " + i, "inventory_value", value,
                    "store_inventory_value_total", BigDecimal.valueOf(550),
                    "valued_product_count", 10, "excluded_product_count", 2)));
        }
        OverAllState stockValue = state("", rows);
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("当前库存占了多少钱？"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("已知成本库存小计（含停用商品）AUD 550.00"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("前 8 个商品小计 AUD 360.00"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("完整库存金额暂不可用"));
        org.junit.jupiter.api.Assertions.assertFalse(answer.contains("前 8 个合计 AUD 550.00"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("Orithos"));
    }

    @Test
    void stockValueWithoutSummaryDoesNotClaimReturnedRowsAreStorewideTotal() {
        OverAllState stockValue = state("", List.of(
                Map.of("name", "Wine", "inventory_value", BigDecimal.valueOf(12.5))));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("当前库存占了多少钱？"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("不能视为全店总额"));
    }

    @Test
    void stockValueWithNoTrustedCostCoverageDoesNotReportZeroAsStoreValue() {
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("name", "Uncosted wine");
        summary.put("inventory_value", null);
        summary.put("store_inventory_value_total", BigDecimal.ZERO);
        summary.put("valued_product_count", 0);
        summary.put("excluded_product_count", 3055);
        OverAllState stockValue = state("", List.of(summary));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("当前库存占了多少钱？"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("没有可验证的商品成本"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("3055"));
        org.junit.jupiter.api.Assertions.assertFalse(answer.contains("AUD 0.00"));
    }

    @Test
    void stockValueDoesNotListUncostedProductsAsZeroValueLeaders() {
        Map<String, Object> uncosted = new java.util.HashMap<>();
        uncosted.put("name", "Uncosted wine");
        uncosted.put("inventory_value", null);
        uncosted.put("store_inventory_value_total", BigDecimal.TEN);
        uncosted.put("valued_product_count", 1);
        uncosted.put("excluded_product_count", 1);
        OverAllState stockValue = state("", List.of(uncosted));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("Which inventory ties up cash?"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertFalse(answer.contains("Uncosted wine AUD 0.00"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("Known-cost on-hand inventory subtotal"));
    }

    @Test
    void stockValueDisclosesInactiveStockAndItsKnownCost() {
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("name", "PVC bag");
        summary.put("inventory_value", BigDecimal.valueOf(8904));
        summary.put("store_inventory_value_total", BigDecimal.valueOf(395522.40));
        summary.put("valued_product_count", 3085);
        summary.put("excluded_product_count", 4);
        summary.put("inactive_product_count", 21);
        summary.put("inactive_inventory_value_total", BigDecimal.valueOf(20460.28));
        OverAllState stockValue = state("", List.of(summary));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("How much cash is tied up in stock?"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("21 inactive product(s) on hand"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("known-cost portion AUD 20460.28"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("including inactive stock"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("Active-product known-cost subtotal excluding inactive stock: AUD 375062.12"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("verify their status"));
    }

    @Test
    void chineseStockValueDisclosesInactiveStockAndItsKnownCost() {
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("name", "PVC bag");
        summary.put("inventory_value", BigDecimal.valueOf(8904));
        summary.put("store_inventory_value_total", BigDecimal.valueOf(395522.40));
        summary.put("valued_product_count", 3085);
        summary.put("excluded_product_count", 4);
        summary.put("inactive_product_count", 21);
        summary.put("inactive_inventory_value_total", BigDecimal.valueOf(20460.28));
        OverAllState stockValue = state("", List.of(summary));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("库存资金占用了多少？"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("停用商品有 21 个在库"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("AUD 20460.28"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("在售商品已知成本小计 AUD 375062.12"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("核对状态前"));
    }

    @Test
    void stockValueWithoutAnyVerifiableCostsStillDisclosesInactiveStock() {
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("store_inventory_value_total", BigDecimal.ZERO);
        summary.put("valued_product_count", 0);
        summary.put("excluded_product_count", 21);
        summary.put("inactive_product_count", 21);
        summary.put("inactive_inventory_value_total", BigDecimal.ZERO);
        OverAllState stockValue = state("", List.of(summary));
        when(stockValue.value("intent", String.class)).thenReturn(Optional.of("report_stock_value"));
        when(stockValue.value("question", String.class)).thenReturn(Optional.of("库存金额多少？"));

        String answer = (String) node.apply(stockValue).get("answer");

        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("停用商品有 21 个在库"));
        org.junit.jupiter.api.Assertions.assertTrue(answer.contains("成本未核实"));
        org.junit.jupiter.api.Assertions.assertFalse(answer.contains("AUD 0.00"));
    }

    @Test
    void missingOutletAndPermissionHaveDistinctGuidance() {
        assertError("NO_OUTLET", "Your account is not bound to a store.");
        assertError("NO_PERMISSION", "You do not have permission to query reports.");
    }

    @Test
    void unsupportedAndOversizedReportsAskForSupportedNarrowerQueries() {
        assertError("NATIVE_REPORT_UNSUPPORTED",
                "That custom report is not supported. You can compare sales on two explicit dates, for example: "
                        + "Compare sales on 14 Oct 2026 with 15 Oct 2026.");
    }

    @Test
    void internalQueryFailureCodesNeverReachTheEmployee() {
        assertError("SQL_GUARD_REJECTED", "That question cannot be queried (security check failed).");
        assertError("EXEC_QUERY_FAILED", "The query failed. Please try again.");
        assertError("QUOTA_EXCEEDED", "This store has reached its hourly report quota. Try again later.");
    }

    @Test
    void explicitChinesePreferenceOverridesAnEnglishQuestionForDeterministicSales() {
        OverAllState state = state("", List.of(Map.of("sales", 125.50, "grossProfit", 40.25,
                "costAvailable", true, "transactions", 4)), "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("Today's sales"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("zh"));

        String answer = (String) node.apply(state).get("answer");

        assertEquals("2026-12-24营业额 AUD 125.50，毛利 AUD 40.25（税前营业额减成本）。数据来源：Orithos POS 报表。", answer);
    }

    @Test
    void explicitEnglishPreferenceLocalisesDeterministicRankingsOfAChineseQuestion() {
        OverAllState state = state("", List.of(
                Map.of("category", "BEER", "units_sold", 169, "sales_amount", BigDecimal.valueOf(416.94)),
                Map.of("category", "WINE", "units_sold", 7, "sales_amount", BigDecimal.valueOf(629.93))),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_category"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天哪类商品卖得最好？"));
        when(state.value("response_language", String.class)).thenReturn(Optional.of("en"));

        String answer = (String) node.apply(state).get("answer");
        assertTrue(answer.startsWith("Top 2 categories by units sold for 2026-12-24:"));
        assertTrue(answer.contains("1. BEER: 169 units sold, sales AUD 416.94"));
    }

    @Test
    void explicitChinesePreferenceAlsoLocalisesDeterministicNoDataAndErrors() {
        OverAllState noData = state("", List.of(), "2026-12-24", "2026-12-24");
        when(noData.value("question", String.class)).thenReturn(Optional.of("Today's sales"));
        when(noData.value("response_language", String.class)).thenReturn(Optional.of("zh"));
        assertEquals("2026-12-24没有已完成销售记录。数据来源：Orithos POS 报表。", node.apply(noData).get("answer"));

        OverAllState error = state("NO_PERMISSION", List.of());
        when(error.value("question", String.class)).thenReturn(Optional.of("Today's sales"));
        when(error.value("response_language", String.class)).thenReturn(Optional.of("zh"));
        assertEquals("当前账号没有查询报表的权限。", node.apply(error).get("answer"));
    }

    @Test
    void singleProductRevenueFollowUpNamesTheProductAndDoesNotPretendToBeACategoryRanking() {
        OverAllState state = state("", List.of(Map.of(
                "id", 1396, "name", "PERONI NASTRO AZZURRO BTL330ML",
                "units_sold", 102, "sales_amount", BigDecimal.valueOf(301.95))),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_revenue"));
        when(state.value("question", String.class)).thenReturn(Optional.of("这个商品昨天卖了多少钱？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-24", "to", "2026-12-24", "product_id", "1396",
                "product_name", "PERONI NASTRO AZZURRO BTL330ML")));

        String answer = (String) node.apply(state).get("answer");

        assertEquals("2026-12-24商品「PERONI NASTRO AZZURRO BTL330ML」销售额 AUD 301.95，售出 102 件。"
                + "数据来源：Orithos POS 已完成销售记录；销售额含 GST。", answer);
        assertFalse(answer.contains("排名"));
    }

    @Test
    void productGrossProfitAnswerNamesTheMetricPeriodAndItsNotNetProfitBoundary() {
        OverAllState state = state("", List.of(Map.of(
                "id", 2, "name", "Beta Lager", "units_sold", 8,
                "net_revenue_ex_gst", BigDecimal.valueOf(80), "gross_profit", BigDecimal.valueOf(50),
                "gross_margin_pct", BigDecimal.valueOf(62.50))), "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_profit"));
        when(state.value("question", String.class)).thenReturn(Optional.of("最近一周哪件商品利润最高？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.startsWith("2026-12-18 至 2026-12-24商品毛利额排名"), answer);
        assertTrue(answer.contains("1. Beta Lager：毛利额 AUD 50.00，毛利率 62.5%"));
        assertTrue(answer.contains("净销售额 AUD 80.00"));
        assertTrue(answer.contains("这是商品毛利，不含工资、房租"));
        assertTrue(answer.contains("不是净利润"));
        assertTrue(answer.contains("覆盖完整"));
    }

    @Test
    void incompleteProductProfitCoverageNeverAnnouncesAHighProfitWinner() {
        OverAllState state = state("", List.of(Map.of(
                "reportDataStatus", "incomplete", "profitUnavailableReason", "cost",
                "missingCostLines", 3, "missingTaxLines", 1, "totalLines", 10)),
                "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_profit"));
        when(state.value("question", String.class)).thenReturn(Optional.of("哪件商品利润最高？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("暂不能确定毛利额最高的商品"), answer);
        assertTrue(answer.contains("3 条缺少可验证的成交单位成本"));
        assertTrue(answer.contains("1 条缺少销售税额"));
        assertFalse(answer.contains("第 1 名"));
        assertFalse(answer.contains("毛利额 AUD"));
    }

    @Test
    void productProfitShowsCoveredCandidatesButDoesNotClaimAGlobalWinnerWhenDataIsIncomplete() {
        OverAllState state = state("", List.of(Map.of(
                "name", "Alpha", "units_sold", 10,
                "net_revenue_ex_gst", BigDecimal.valueOf(100), "gross_profit", BigDecimal.valueOf(40),
                "gross_margin_pct", BigDecimal.valueOf(40),
                "reportDataStatus", "incomplete", "missingCostLines", 1,
                "missingTaxLines", 0, "totalLines", 20)), "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_profit"));
        when(state.value("question", String.class)).thenReturn(Optional.of("哪件商品利润最高？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("仅限成本与税额完整、可核算的商品"));
        assertTrue(answer.contains("不能确认以下候选是全店第一"));
        assertTrue(answer.contains("1. Alpha：毛利额 AUD 40.00"));
        assertTrue(answer.contains("缺失部分未按 0 或当前成本回填"));
        assertFalse(answer.contains("覆盖完整"));
    }

    @Test
    void refundsAndDiscountsAreDisclosedAsSalesAdjustmentsNotNetProfit() {
        OverAllState state = state("", List.of(Map.of(
                "netSalesInclGst", BigDecimal.valueOf(500), "grossSales", BigDecimal.valueOf(550),
                "refunds", BigDecimal.valueOf(50), "refundTransactions", 2,
                "discount", BigDecimal.valueOf(20), "transactions", 18)),
                "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales_adjustments"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天退款和折扣多少？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("销售调整汇总"));
        assertTrue(answer.contains("净销售额（含 GST、退款后）AUD 500.00"));
        assertTrue(answer.contains("退款 AUD 50.00（2 笔）"));
        assertTrue(answer.contains("折扣净变动 AUD 20.00"));
        assertTrue(answer.contains("不是优惠券/促销归因"));
        assertFalse(answer.contains("净利润为"));
    }

    @Test
    void paymentMixNamesTheSplitLimitsAndDoesNotCallPaymentRowsTransactions() {
        OverAllState state = state("", List.of(
                Map.of("payment_method", "Cash", "amount", BigDecimal.valueOf(80),
                        "payment_rows", 2, "sale_count", 2, "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO),
                Map.of("payment_method", "EFTPOS", "amount", BigDecimal.valueOf(20),
                        "payment_rows", 1, "sale_count", 1, "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO)),
                "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天按支付方式的营业额是多少？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("按支付方式的已记录成交金额"));
        assertTrue(answer.contains("1. Cash：AUD 80.00（占比 80.0%）"));
        assertTrue(answer.contains("2. EFTPOS：AUD 20.00（占比 20.0%）"));
        assertTrue(answer.contains("合计 AUD 100.00"));
        assertTrue(answer.contains("一单可拆分多种支付"));
        assertTrue(answer.contains("不是银行结算金额或支付手续费"));
        assertFalse(answer.contains("销售交易 3 笔"));
    }

    @Test
    void paymentMixShareSuperlativeLeadsWithTheTopMethodAndStillShowsBreakdown() {
        OverAllState state = state("", List.of(
                Map.of("payment_method", "Cash", "amount", BigDecimal.valueOf(20),
                        "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO),
                Map.of("payment_method", "EFTPOS", "amount", BigDecimal.valueOf(80),
                        "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO)),
                "2026-12-29", "2026-12-29");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("question", String.class)).thenReturn(Optional.of("那占比最高的是哪种？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.startsWith("占比最高的是 EFTPOS：AUD 80.00（占已记录支付金额的 80.0%）。"));
        assertTrue(answer.contains("1. Cash：AUD 20.00（占比 20.0%）"));
        assertTrue(answer.contains("2. EFTPOS：AUD 80.00（占比 80.0%）"));
    }

    @Test
    void paymentMixShareLowestQuestionInEnglishLeadsWithTheSmallestMethod() {
        OverAllState state = state("", List.of(
                Map.of("payment_method", "EFTPOS", "amount", BigDecimal.valueOf(80),
                        "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO),
                Map.of("payment_method", "Cash", "amount", BigDecimal.valueOf(20),
                        "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.ZERO)),
                "2026-12-29", "2026-12-29");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("question", String.class)).thenReturn(Optional.of("Which payment method has the lowest share?"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.startsWith("The lowest payment share is Cash: AUD 20.00 (20.0% of recorded payments)."));
        assertTrue(answer.contains("Total AUD 100.00"));
    }

    @Test
    void paymentMixDisclosesReconciliationGapInsteadOfCallingSharesComplete() {
        OverAllState state = state("", List.of(
                Map.of("payment_method", "Cash", "amount", BigDecimal.valueOf(60),
                        "ledgerSalesInclGst", BigDecimal.valueOf(100),
                        "unreconciledAmount", BigDecimal.valueOf(40),
                        "reportDataStatus", "incomplete")), "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天按支付方式看营业额"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("同一期间报表净销售额（含 GST）为 AUD 100.00"));
        assertTrue(answer.contains("支付记录合计少 AUD 40.00"));
        assertTrue(answer.contains("不能当作全店销售的完整构成"));
    }

    @Test
    void registerClosureAnswersShowCountedMinusExpectedAndNameTheLargestDifference() {
        OverAllState state = state("", List.of(
                Map.of("register_id", 11, "register_name", "Front", "closed_at", "2026-12-24T18:00:00",
                        "expected", BigDecimal.valueOf(500), "received", BigDecimal.valueOf(498),
                        "variance", BigDecimal.valueOf(-2), "data_complete", true),
                Map.of("register_id", 12, "register_name", "Back", "closed_at", "2026-12-24T19:00:00",
                        "expected", BigDecimal.valueOf(300), "received", BigDecimal.valueOf(300),
                        "variance", BigDecimal.ZERO, "data_complete", true)),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_register_closures"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天关班现金对账有没有差异？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("2 个已记录班次"));
        assertTrue(answer.contains("应有合计 AUD 800.00，实点合计 AUD 798.00，差异（实点−应有）AUD -2.00"));
        assertTrue(answer.contains("2026-12-24 Front：应有 AUD 500.00，实点 AUD 498.00，差异 AUD -2.00"));
        assertFalse(answer.contains("Back：应有"));
        assertTrue(answer.contains("这不是当前在班现金或实时钱箱余额"));
        assertFalse(answer.contains("交易 10 笔"));
    }

    @Test
    void registerClosureMissingAmountsAreDisclosedAndZeroDifferenceIsExplicit() {
        OverAllState state = state("", List.of(
                Map.of("register_id", 11, "register_name", "Front", "closed_at", "2026-12-24T18:00:00",
                        "expected", BigDecimal.valueOf(500), "received", BigDecimal.valueOf(500),
                        "variance", BigDecimal.ZERO, "data_complete", false)),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_register_closures"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天关班现金对账有没有差异？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("未发现金额差异"));
        assertTrue(answer.contains("1 个班次的金额字段不完整"));
    }

    @Test
    void inventoryHealthSeparatesRecordedZeroFromMissingRowsAndIsNotARestockRecommendation() {
        OverAllState state = state("", List.of(Map.of(
                "trackedSkus", 100, "positiveSkus", 80, "negativeSkus", 5,
                "zeroRecordedSkus", 10, "missingInventoryRows", 5,
                "positiveUnits", new BigDecimal("1234.5"), "negativeUnits", new BigDecimal("-12.5"))),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_inventory_health"));
        when(state.value("question", String.class)).thenReturn(Optional.of("现在库存健康怎么样？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("活跃且跟踪库存的 100 个 SKU"));
        assertTrue(answer.contains("有正库存 80 个，合计 1234.5 件"));
        assertTrue(answer.contains("负库存 5 个，合计 -12.5 件"));
        assertTrue(answer.contains("有库存记录且数量为 0 的 10 个"));
        assertTrue(answer.contains("另有 5 个缺少库存记录，未按 0 或零库存计算"));
        assertTrue(answer.contains("不等于应补货或停售"));
        assertTrue(answer.contains("不含库存金额"));
    }

    @Test
    void purchaseSummaryUsesNativeReceivedOrdersAndDisclosesWhatItIsNot() {
        OverAllState state = state("", List.of(
                Map.of("name", "Supplier B", "orderCount", 2, "totalCost", BigDecimal.valueOf(200),
                        "purchaseTotalCost", BigDecimal.valueOf(500), "purchaseTotalOrders", 5,
                        "supplierCount", 2, "feesAvailable", false, "freightAvailable", true),
                Map.of("name", "Supplier A", "orderCount", 3, "totalCost", BigDecimal.valueOf(300),
                        "purchaseTotalCost", BigDecimal.valueOf(500), "purchaseTotalOrders", 5,
                        "supplierCount", 2, "feesAvailable", false, "freightAvailable", true)),
                "2026-12-18", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_purchase_summary"));
        when(state.value("question", String.class)).thenReturn(Optional.of("上周哪个供应商采购金额最多？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("已收货采购订单成本（仅原生账本，按订单日期）"));
        assertTrue(answer.contains("共 5 张、涉及 2 个供应商，记录成本合计 AUD 500.00"));
        assertTrue(answer.contains("1. Supplier A：AUD 300.00，3 张订单"));
        assertTrue(answer.contains("2. Supplier B：AUD 200.00，2 张订单"));
        assertTrue(answer.contains("费用字段未完整记录"));
        assertTrue(answer.contains("不是现金付款、应付账款、未收/在途订单"));
        assertTrue(answer.contains("不用于重算商品成本"));
    }

    @Test
    void customerOwingSummaryIsLedgerBalanceNotVerifiedReceivables() {
        OverAllState state = state("", List.of(Map.of(
                "customerCount", 21, "positiveOwingCustomers", 3, "negativeBalanceCustomers", 0,
                "positiveOwingTotal", BigDecimal.valueOf(20056.01), "negativeBalanceTotal", BigDecimal.ZERO)),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_customer_owing_summary"));
        when(state.value("question", String.class)).thenReturn(Optional.of("客户一共欠我们多少钱？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("共 21 位客户"));
        assertTrue(answer.contains("当前欠款为正的 3 位，正向余额合计 AUD 20056.01"));
        assertTrue(answer.contains("不是已验证可收回的应收账款"));
        assertTrue(answer.contains("可能包含内部/记账账户"));
        assertTrue(answer.contains("不会把它直接称为外部客户欠款"));
    }

    @Test
    void costCoverageNamesCurrentMissingCostProductsAndDoesNotAuditHistoricalLines() {
        OverAllState state = state("", List.of(Map.of(
                "activeTracked", 10, "withCost", 8, "missingCost", 2,
                "coveragePercent", new BigDecimal("80.0"), "missingProducts", List.of("Product A", "Product B"))),
                "2026-12-24", "2026-12-24");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_cost_coverage"));
        when(state.value("question", String.class)).thenReturn(Optional.of("哪些商品没有成本？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("10 个商品中，有可用单位成本 8 个、缺成本 2 个，成本覆盖率 80.0%"));
        assertTrue(answer.contains("- Product A"));
        assertTrue(answer.contains("- Product B"));
        assertTrue(answer.contains("不是历史销售行成本快照的缺口审计"));
        assertTrue(answer.contains("也不能证明已记录成本准确"));
        assertTrue(answer.contains("不能说明某一历史销售行是否缺成本"));
    }

    @Test
    void dailySalesShowsBestWorstAndRecordedDayTrendWithoutInventingClosedDays() {
        List<Map<String, Object>> rows = List.of(
                Map.of("date", "2026-12-21", "revenue", new BigDecimal("500.00"), "transaction_count", 5),
                Map.of("date", "2026-12-20", "revenue", new BigDecimal("1200.00"), "transaction_count", 10),
                Map.of("date", "2026-12-22", "revenue", new BigDecimal("300.00"), "transaction_count", 3));
        OverAllState state = state("", rows, "2026-12-20", "2026-12-22");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales_by_day"));
        when(state.value("question", String.class)).thenReturn(Optional.of("上周哪一天营业额最高？"));
        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("有记录的营业日 3 天"));
        assertTrue(answer.contains("日营业额合计 AUD 2000.00"));
        assertTrue(answer.contains("最高：2026-12-20，AUD 1200.00（10 笔销售交易）"));
        assertTrue(answer.contains("最低：2026-12-22，AUD 300.00（3 笔销售交易）"));
        assertTrue(answer.contains("没有销售记录的日期不等同于停业"));
        assertTrue(answer.contains("未按小时拆分"));

        OverAllState trend = state("", rows, "2026-12-20", "2026-12-22");
        when(trend.value("intent", String.class)).thenReturn(Optional.of("report_sales_by_day"));
        when(trend.value("question", String.class)).thenReturn(Optional.of("最近几天每天销售趋势"));
        String trendAnswer = (String) node.apply(trend).get("answer");
        assertTrue(trendAnswer.contains("按日期（最近 3 个有销售记录的营业日）"));
        assertTrue(trendAnswer.contains("- 2026-12-20：AUD 1200.00（10 笔）"));
        assertTrue(trendAnswer.contains("- 2026-12-21：AUD 500.00（5 笔）"));
        assertTrue(trendAnswer.contains("- 2026-12-22：AUD 300.00（3 笔）"));
    }

    @Test
    void categoryRevenueRankingUsesSalesAmountNotUnitsOrder() {
        OverAllState state = state("", List.of(
                Map.of("category", "WINE", "sales_amount", new BigDecimal("9620.83"), "units_sold", 451),
                Map.of("category", "BEER", "sales_amount", new BigDecimal("7554.12"), "units_sold", 2081)),
                "2026-12-14", "2026-12-20");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_category_revenue"));
        when(state.value("question", String.class)).thenReturn(Optional.of("上周哪个品类销售额最高？"));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("品类销售额排名（按销售额，前 2 名）"));
        assertTrue(answer.contains("1. WINE：销售额 AUD 9620.83，售出 451 件"));
        assertTrue(answer.contains("2. BEER：销售额 AUD 7554.12，售出 2081 件"));
        assertTrue(answer.contains("第 1 名比第 2 名销售额多 AUD 2066.71"));
        assertTrue(answer.contains("不是按销量排序"));
        assertTrue(answer.contains("销售额不是利润"));
    }

    @Test
    void categoryScopedSalesSeriesNamesTheCategoryAndSumsTheDailyRows() {
        OverAllState state = state("", List.of(
                Map.of("date", "2026-12-29", "sales", 120.50),
                Map.of("date", "2026-12-30", "sales", 29.50)), "2026-12-29", "2026-12-30");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("啤酒这两天营业额是多少？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-29", "to", "2026-12-30", "category", "啤酒")));

        String answer = (String) node.apply(state).get("answer");

        assertEquals("2026-12-29 至 2026-12-30「啤酒」类商品营业额 AUD 150.00（2 个有销售记录的日期）。"
                + "数据来源：Orithos POS 报表。", answer);
    }

    @Test
    void emptyCategoryScopedSalesNamesTheCategoryInsteadOfTheWholeStore() {
        OverAllState state = state("", List.of(), "2026-12-29", "2026-12-29");
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天啤酒营业额是多少？"));
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "category", "啤酒")));

        String answer = (String) node.apply(state).get("answer");

        assertTrue(answer.contains("「啤酒」类商品没有已完成销售记录"));
    }

    private void assertError(String code, String expected) {
        OverAllState state = state(code, List.of());

        Map<String, Object> result = node.apply(state);

        assertEquals(expected, result.get("answer"));
        verify(auditService).record(state);
    }

    private OverAllState state(String error, List<Map<String, Object>> rows) {
        return state(error, rows, "2026-10-20", "2026-10-20");
    }

    private OverAllState state(String error, List<Map<String, Object>> rows, String from, String to) {
        OverAllState state = mock(OverAllState.class);
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("sql_error", String.class)).thenReturn(Optional.of(error));
        when(state.value("report_rows")).thenReturn(Optional.<Object>of(rows));
        when(state.value("slots")).thenReturn(Optional.<Object>of(
                Map.of("from", from, "to", to)));
        return state;
    }
}
