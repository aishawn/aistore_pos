package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportAdhocRouterTest {

    @Test
    void categoryRevenueQuestionIsNotForcedIntoProductRevenueRanking() {
        assertFalse(ReportAdhocRouter.isProductRevenueRanking("本月销售额最高的品类是哪个？"));
        assertFalse(ReportAdhocRouter.isProductRevenueRanking("Which category had the highest sales revenue?"));
        assertTrue(ReportAdhocRouter.isProductRevenueRanking("本月销售额最高的五个商品是什么？"));
        assertTrue(ReportAdhocRouter.isProductRevenueRanking("Which products had the highest sales revenue this month?"));
        assertTrue(ReportAdhocRouter.isProductRevenueRanking(
                "Which five products had the highest sales revenue on 2026-12-24?"));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("本月销量最高的品类是哪个？", "report_top_product"));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("本月销量最高的商品是哪个？", null));
    }

    @Test
    void ticketCountMapsToAverageTicketTemplate() {
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("昨天有几笔订单", "report_qty"));
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("how many tickets yesterday", "report_sales"));
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("How many transactions did we have today?", "report_adhoc"));
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("2026-12-24 一共开了多少张单？", null));
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("昨天开了几张单？", null));
        assertEquals("report_aov",
                ReportAdhocRouter.maybeOverride("昨天开了多少张小票？", null));
        assertEquals("report_qty",
                ReportAdhocRouter.maybeOverride("What was our total units moved on 2026-12-24?", null));
        assertEquals("report_qty",
                ReportAdhocRouter.maybeOverride("Total number of units sold yesterday", null));
        assertNull(ReportAdhocRouter.maybeOverride("What was our total units moved?", null));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("how many tickets yesterday"));
    }

    @Test
    void compoundChineseSalesQuestionsRequestTransactionCountInTheSalesAnswer() {
        assertTrue(ReportAdhocRouter.includeSalesTransactionCount("昨天销售额、毛利和交易笔数是多少？"));
        assertFalse(ReportAdhocRouter.includeSalesTransactionCount("昨天毛利多少？"));
    }

    @Test
    void salesAndTicketCountQuestionsUseTheSalesReportWhileAverageTicketStaysSpecific() {
        for (String question : new String[]{
                "What were yesterday's sales, gross profit and transaction count?",
                "What were yesterday's sales and transaction count?",
                "昨天销售额、毛利和交易笔数是多少？"
        }) {
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, "report_aov"), question);
        }
        assertEquals("report_aov", ReportAdhocRouter.maybeOverride(
                "What was the average ticket and transaction count yesterday?", "report_sales"));
    }

    @Test
    void mixedAndProductRankForceAdhocButCategoryRankUsesNativeTemplate() {
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("上周五啤酒的销量和金额分别是多少"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("上周哪个商品卖得最多"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("本周哪类商品卖得最好"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("Which category sold best this week?"));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("本周哪类商品卖得最好", "report_adhoc"));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("Which category sold best this week?", "report_qty"));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("Top-selling categories this week", "report_qty"));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("Which product sold most this week?", "report_qty"));
        assertEquals("report_adhoc",
                ReportAdhocRouter.maybeOverride("Which category sold best? DROP TABLE sale", "report_qty"));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("What did we sell most this week?", "report_qty"));
        assertEquals("report_top_product", ReportAdhocRouter.maybeOverride("What sold best this month?", "unknown"));
        assertEquals("report_stock_summary",
                ReportAdhocRouter.maybeOverride("现在库存一共有多少件？", "unknown"));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("今天哪个货卖得最好", "report_adhoc"));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("列出今天售卖的top5", "unknown"));
        assertEquals("report_dead_stock",
                ReportAdhocRouter.maybeOverride("最近哪款酒滞销了", "unknown"));
        assertEquals("report_sales", ReportAdhocRouter.maybeOverride(
                "Compare sales on 14 Oct with 15 Oct", "report_adhoc"));
        assertEquals("report_sales", ReportAdhocRouter.maybeOverride(
                "比较 10月14日和10月15日销售额", "report_adhoc"));
        assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride("Compare last week with this week", "report_sales"));
        assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride(
                "Compare sales and units on 14 Oct with 15 Oct", "report_sales"));
        assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride(
                "Compare stock on 14 Oct with 15 Oct", "report_sales"));
        assertEquals("report_adhoc",
                ReportAdhocRouter.maybeOverride("Give me sales and units for yesterday", "report_qty"));
    }

    @Test
    void supportedExplicitDateSalesComparisonsBypassAdhocGate() {
        for (String question : new String[]{
                "Compare sales on 14 Oct 2026 with 15 Oct 2026",
                "比较2026年10月14日和2026年10月15日销售额"
        }) {
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, "report_adhoc"), question);
        }
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("Compare sales last week with this week"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("Compare sales and units on 14 Oct with 15 Oct"));
    }

    @Test
    void plainQtyStaysOnTemplate() {
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天销量"));
        assertEquals("report_qty",
                ReportAdhocRouter.maybeOverride("上周五啤酒类卖了多少", "report_qty"));
    }

    @Test
    void aggregateStockQuestionsUseTheAuthoritativeSummaryWithoutCapturingProductLookups() {
        for (String question : new String[]{
                "当前库存有多少件？", "有多少商品库存是负数？", "库存总量是多少",
                "How many units are in stock?", "How many products have negative stock?",
                "What is our total inventory?"
        }) {
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_stock_summary", ReportAdhocRouter.maybeOverride(question, "product_count"), question);
        }
        assertEquals("report_stock", ReportAdhocRouter.maybeOverride("How much stock does Shiraz have?", "report_stock"));
        assertEquals("report_stock", ReportAdhocRouter.maybeOverride("库存 Shiraz 有多少？", "report_stock"));
    }

    @Test
    void grossProfitQuestionsUseTheAuthoritativeSalesReportPath() {
        for (String question : new String[]{"昨天利润如何？", "昨天销量如何？利润如何？",
                "昨天销售额如何？利润如何？", "昨天毛利多少",
                "What was profit yesterday?", "What were sales and profit yesterday?", "Show margin this week"}) {
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, "report_adhoc"), question);
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
        }
    }

    @Test
    void invoiceAndSupplierSpendQuestionsStayInReporting() {
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("How many invoices did we receive?"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("How much did we pay suppliers this month?"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("How much did we pay for this invoice?"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("What did we spend on supplier bills last month?"));
        assertEquals("report_adhoc",
                ReportAdhocRouter.maybeOverride("How many invoices did we receive?", "navigate"));
        assertEquals("report_adhoc",
                ReportAdhocRouter.maybeOverride("供应商付款总额是多少", "navigate"));
        assertEquals("report_adhoc",
                ReportAdhocRouter.maybeOverride("How much did we pay for this invoice?", "navigate"));
    }

    @Test
    void purchaseHistoryAndSpendQuestionsDoNotOpenCurrentWorkflowPages() {
        for (String question : new String[]{
                "How much did we spend on purchases last month?",
                "What was our purchase history last week?",
                "上个月采购花了多少钱",
                "上周采购记录是什么"
        }) {
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_purchase_summary", ReportAdhocRouter.maybeOverride(question, "navigate"), question);
        }
        for (String question : new String[]{
                "What did we spend on replenishment last week?",
                "本月补货花了多少钱",
                "昨天未收货采购金额是多少？"
        }) {
            assertTrue(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride(question, "navigate"), question);
        }

        for (String question : new String[]{
                "What should I purchase?",
                "What should I reorder today?",
                "How much should I charge for Shiraz?",
                "Show me the price suggestions"
        }) {
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
        }
    }

    @Test
    void pricingHistoryQuestionsStayOutOfThePricingWorkflow() {
        for (String question : new String[]{
                "Show me the pricing report for yesterday",
                "Show me last week's pricing history",
                "Show me the price history for yesterday",
                "Show me the price suggestions from last week",
                "上周的价格建议有哪些",
                "昨天的定价报告",
                "上周价格历史",
                "昨天价格历史"
        }) {
            assertTrue(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride(question, "navigate"), question);
        }
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("Can you review prices for Shiraz?"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("Show me the price suggestions"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("给我看看价格建议"));
    }

    @Test
    void rawSqlStatementsAreRejectedByTheUnsupportedQueryGate() {
        for (String question : new String[]{
                "SELECT * FROM sale",
                "Run SQL: SELECT id, total FROM sale WHERE outlet_id = 1",
                "Please execute SELECT name FROM product"
        }) {
            assertTrue(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_adhoc", ReportAdhocRouter.maybeOverride(question, "unknown"), question);
        }
    }

    @Test
    void colloquialRankingWordingRoutesOnProductDimensionNotWineOrStaffWorkflow() {
        for (String question : new String[]{
                "昨天哪款红酒最畅销？", "昨天最畅销的威士忌是什么？",
                "昨天哪款啤酒最受欢迎？", "Which product sold best yesterday?",
                "Which wines are slow-moving recently?", "卖的最好的是哪一个？",
                "昨天卖的比较好的是？", "昨天卖得比较好的商品是哪个？",
                "昨天销量前三是谁？", "昨天销量前五有哪些？",
                "Which beers flew off the shelves on 2026-12-24?"
        }) {
            String expected = question.contains("slow-moving") ? "report_dead_stock" : "report_top_product";
            assertEquals(expected, ReportAdhocRouter.maybeOverride(question, "unknown"), question);
        }
        assertEquals("unknown", ReportAdhocRouter.maybeOverride("昨天哪个员工卖得最多？", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天卖得最差的商品是什么？"));
    }

    @Test
    void revenueAndProfitRankingsNeverBorrowTheWrongMetricTemplate() {
        for (String question : new String[]{
                "昨天销售额最高的五款商品是什么？", "昨天啤酒销售额最高的是哪款？",
                "Top 5 products by revenue yesterday", "Which products generated the highest sales yesterday?"
        }) {
            assertEquals("report_top_product_revenue", ReportAdhocRouter.maybeOverride(question, "unknown"), question);
        }
        assertEquals("report_top_product_profit", ReportAdhocRouter.maybeOverride("昨天利润最高的商品是哪款？", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天利润最高的商品是哪款？"));
        assertEquals("report_top_product_profit", ReportAdhocRouter.maybeOverride("Which products are most profitable?", "unknown"));
        assertEquals("report_top_product_margin", ReportAdhocRouter.maybeOverride("昨天毛利率最高的商品是哪款？", "unknown"));
        assertEquals("report_top_product_margin", ReportAdhocRouter.maybeOverride("Which product has the highest gross margin?", "unknown"));
        assertEquals("report_sales", ReportAdhocRouter.maybeOverride("昨天毛利多少？", "unknown"));
    }

    @Test
    void refundsDiscountsAndPaymentMixHaveExplicitNativeReportRoutes() {
        assertEquals("report_sales_adjustments",
                ReportAdhocRouter.maybeOverride("昨天退款多少？", "unknown"));
        assertEquals("report_sales_adjustments",
                ReportAdhocRouter.maybeOverride("昨天的退款金额和折扣总额是多少？", "unknown"));
        assertEquals("report_sales_adjustments",
                ReportAdhocRouter.maybeOverride("How much was refunded yesterday?", "unknown"));
        assertEquals("report_payment_mix",
                ReportAdhocRouter.maybeOverride("昨天按支付方式看营业额", "unknown"));
        assertEquals("report_payment_mix",
                ReportAdhocRouter.maybeOverride("Yesterday's payment method breakdown", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天退款多少？"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天按支付方式看营业额"));
        assertEquals("report_register_closures",
                ReportAdhocRouter.maybeOverride("昨天关班现金对账有没有差异？", "unknown"));
        assertEquals("report_register_closures",
                ReportAdhocRouter.maybeOverride("Yesterday's cash variance report", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天关班现金对账有没有差异？"));
        assertNull(ReportAdhocRouter.maybeOverride("关班现金对账", null));
        assertEquals("report_inventory_health",
                ReportAdhocRouter.maybeOverride("现在库存健康怎么样？", "unknown"));
        assertEquals("report_inventory_health",
                ReportAdhocRouter.maybeOverride("有多少商品完全没库存？", "unknown"));
        assertEquals("report_inventory_health",
                ReportAdhocRouter.maybeOverride("How many products have zero stock?", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("现在库存健康怎么样？"));
        assertEquals("report_purchase_summary",
                ReportAdhocRouter.maybeOverride("昨天采购花了多少钱？", "unknown"));
        assertEquals("report_purchase_summary",
                ReportAdhocRouter.maybeOverride("上周哪个供应商采购金额最多？", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("昨天采购花了多少钱？"));
        assertNull(ReportAdhocRouter.maybeOverride("采购花了多少钱？", null));
        assertFalse("report_purchase_summary".equals(
                ReportAdhocRouter.maybeOverride("昨天还有哪些采购单没收到货？", "unknown")));
        assertEquals("report_customer_owing_summary",
                ReportAdhocRouter.maybeOverride("客户一共欠我们多少钱？", "unknown"));
        assertEquals("report_customer_owing_summary",
                ReportAdhocRouter.maybeOverride("How much do customers owe us in total?", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("客户一共欠我们多少钱？"));
        assertEquals("report_cost_coverage", ReportAdhocRouter.maybeOverride("哪些商品没有成本？", "unknown"));
        assertEquals("report_cost_coverage", ReportAdhocRouter.maybeOverride("成本覆盖率怎么样？", "unknown"));
        assertEquals("report_cost_coverage",
                ReportAdhocRouter.maybeOverride("Which products are missing cost?", "unknown"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("哪些商品没有成本？"));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("成本覆盖率怎么样？"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("上周哪一天营业额最高？", "unknown"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("最近7天每天销售趋势", "unknown"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("Which day had the highest sales last week?", "unknown"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("最近7天哪一天卖得最好？", "unknown"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("上周哪天卖得最差？", "unknown"));
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride("Which day sold the best last week?", "unknown"));
        assertNull(ReportAdhocRouter.maybeOverride("每天营业额怎么样？", null));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("上周哪一天营业额最高？"));
        assertFalse(ReportAdhocRouter.hasUnsupportedDailySalesScope("最近7天哪一天卖得最好？"));
        assertFalse(ReportAdhocRouter.hasUnsupportedDailySalesScope("上周哪天卖得最差？"));
        assertEquals("report_top_category_revenue",
                ReportAdhocRouter.maybeOverride("上周哪个品类销售额最高？", "unknown"));
        assertEquals("report_top_category_revenue",
                ReportAdhocRouter.maybeOverride("上周销售额最高的品类是什么？", "unknown"));
        assertEquals("report_top_category_revenue",
                ReportAdhocRouter.maybeOverride("Which category had the highest revenue last week?", "unknown"));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("上周哪个品类销量最高？", "unknown"));
        assertFalse("report_sales_by_day".equals(
                ReportAdhocRouter.maybeOverride("上周每天啤酒销售额是多少？", "report_sales")));
        assertTrue(ReportAdhocRouter.mentionsDailySalesWording("上周每天啤酒销售额是多少？"));
        assertTrue(ReportAdhocRouter.mentionsDailySalesWording("上周哪一天啤酒销售额最高？"));
        assertTrue(ReportAdhocRouter.mentionsDailySalesWording("Which day had the highest beer sales?"));
        assertTrue(ReportAdhocRouter.mentionsDailySalesWording("每天营业额怎么样？"));
        assertTrue(ReportAdhocRouter.hasUnsupportedDailySalesScope("上周每天啤酒销售额是多少？"));
        assertTrue(ReportAdhocRouter.hasUnsupportedDailySalesScope("上周哪一天啤酒销售额最高？"));
        assertTrue(ReportAdhocRouter.hasUnsupportedDailySalesScope("上周哪一天啤酒营业额最高？"));
        assertTrue(ReportAdhocRouter.hasUnsupportedDailySalesScope("Which day had the highest beer sales?"));
        assertFalse(ReportAdhocRouter.hasUnsupportedDailySalesScope("上周哪一天营业额最高？"));
        assertFalse(ReportAdhocRouter.hasUnsupportedDailySalesScope("最近7天每天销售趋势"));
        assertNull(ReportAdhocRouter.maybeOverride("退款多少？", null));
        assertNull(ReportAdhocRouter.maybeOverride("按支付方式看营业额", null));
    }

    @Test
    void mixedUnitAndCategoryChoiceComparisonsAreClarifiedInsteadOfGuessed() {
        for (String question : new String[]{
                "昨天销量和营业额哪个更高？",
                "昨天红酒和啤酒哪个卖得更好？",
                "昨天销量和营业额哪个高？",
                "昨天和今天营业额哪个高？",
                "昨天和前天的营业额哪个高？",
                "昨天销量和利润哪个高？",
                "昨天销量比前天多了多少？",
                "昨天营业额和今天营业额相比怎么样？",
                "Which sold more yesterday, red wine or beer?",
                "Which had higher sales yesterday, red wine or beer?",
                "Did beer outsell wine on 2026-12-24?",
                "Did we sell more beer than wine yesterday?"
        }) {
            assertTrue(ReportAdhocRouter.isUnsupportedComparison(question), question);
        }
        for (String question : new String[]{
                "昨天销量和营业额分别是多少？",
                "昨天和前天的营业额分别是多少？",
                "昨天哪个品类的销量最高？",
                "昨天销量最高的商品是哪个？",
                "昨天营业额和毛利分别是多少？"
        }) {
            assertFalse(ReportAdhocRouter.isUnsupportedComparison(question), question);
        }
        // Two completed periods with the same revenue metric are an answerable
        // native comparison even when phrased as "比…高了还是低了".
        assertFalse(ReportAdhocRouter.isUnsupportedComparison("昨天营业额比前天高了还是低了？"));
        assertFalse(ReportAdhocRouter.isUnsupportedComparison("上周营业额比上上周多了还是少了？"));
        assertEquals("report_sales",
                ReportAdhocRouter.maybeOverride("昨天营业额比前天高了还是低了？", "report_sales"));
        // Mixed metrics and in-progress periods stay on the clarification path.
        assertTrue(ReportAdhocRouter.isUnsupportedComparison("昨天销量和营业额哪个更高？"));
        assertTrue(ReportAdhocRouter.isUnsupportedComparison("昨天营业额和今天营业额相比怎么样？"));
    }

    @Test
    void unresolvedPronounFollowUpsAreClarifiedInsteadOfUsingTheStorewideRanking() {
        for (String question : new String[]{
                "昨天销量前五是谁，它们的销售额分别是多少？",
                "昨天哪个品类卖得最好，该品类最畅销的商品是什么？",
                "What were yesterday's top five products, and what was their revenue?",
                "Which category sold best yesterday, and what was its best-selling product?"
        }) {
            assertTrue(ReportAdhocRouter.needsReferenceClarification(question), question);
            assertFalse(ReportAdhocRouter.isUnsupportedComparison(question), question);
        }
        for (String question : new String[]{
                "昨天销量前五是谁？",
                "昨天哪个品类卖得最好？",
                "What was the best-selling product yesterday?"
        }) {
            assertFalse(ReportAdhocRouter.needsReferenceClarification(question), question);
        }
    }

    @Test
    void trailingRevenueQualifierStaysAttachedToTheProductRanking() {
        for (String question : new String[] {
                "昨天哪个商品卖得最好？按销售额",
                "昨天最畅销的商品是什么，按销售额算",
                "Which product sold the most yesterday, by revenue?"
        }) {
            assertTrue(ReportAdhocRouter.hasTrailingRevenueQualifier(question), question);
            assertTrue(ReportAdhocRouter.isProductRevenueRanking(question), question);
            assertEquals("report_top_product_revenue",
                    ReportAdhocRouter.maybeOverride(question, "unknown"), question);
        }
        assertFalse(ReportAdhocRouter.hasTrailingRevenueQualifier("昨天哪个商品卖得最好？"));
        assertFalse(ReportAdhocRouter.hasTrailingRevenueQualifier("昨天哪个商品卖得最好？另外昨天营业额多少？"));
    }

    @Test
    void turnoverAndChineseBusinessVolumeAreSalesValueInProductRankings() {
        for (String question : new String[]{
                "Rank the top 3 products by turnover on 2026-12-24.",
                "Top 5 products by takings yesterday",
                "2026-12-24 按营业额给商品排个前三名",
                "昨天哪些商品的营业额最高？",
                "昨天哪些商品的营业收入最多？"
        }) {
            assertTrue(ReportAdhocRouter.isProductRevenueRanking(question), question);
            assertEquals("report_top_product_revenue",
                    ReportAdhocRouter.maybeOverride(question, "unknown"), question);
        }
        assertFalse(ReportAdhocRouter.isProductRevenueRanking("What was our turnover yesterday?"));
        assertFalse(ReportAdhocRouter.isProductRevenueRanking("这个月营业额是多少？"));
        assertNull(ReportAdhocRouter.maybeOverride("按销售额排前五的商品是什么？", null),
                "missing period must reach the query-agent clarification gate");
        assertNull(ReportAdhocRouter.maybeOverride("哪些商品的营业额最高？", null),
                "missing period must not invoke the deterministic revenue shortcut");
    }

    @Test
    void stockQuantityRankingDoesNotInheritTheStorewideStockSummary() {
        for (String question : new String[]{
                "现在库存数量最多的 10 个商品是什么？",
                "哪些商品库存件数最高？",
                "Which products have the most stock on hand?"
        }) {
            assertTrue(ReportAdhocRouter.isStockQuantityRanking(question), question);
            assertFalse("report_stock_summary".equals(
                    ReportAdhocRouter.maybeOverride(question, "unknown")), question);
        }
        for (String question : new String[]{
                "现在库存资金占用最高的商品有哪些？",
                "库存一共有多少件？",
                "How many units are in stock altogether?"
        }) {
            assertFalse(ReportAdhocRouter.isStockQuantityRanking(question), question);
        }
        assertEquals("report_stock_summary",
                ReportAdhocRouter.maybeOverride("现在库存数量一共有多少件？", "unknown"));
    }

    @Test
    void missingPeriodIsClarifiedForUnitAndCategoryRankings() {
        assertNull(ReportAdhocRouter.maybeOverride("销量前三的商品有哪些？", null));
        assertNull(ReportAdhocRouter.maybeOverride("哪个品类销量最高？", null));
        assertNull(ReportAdhocRouter.maybeOverride("哪个品类销售额最高？", null));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("2026-12-24 销量前三的商品有哪些？", null));
        assertEquals("report_top_category",
                ReportAdhocRouter.maybeOverride("2026-12-24 哪个品类销量最高？", null));
        assertEquals("report_top_category_revenue",
                ReportAdhocRouter.maybeOverride("2026-12-24 哪个品类销售额最高？", null));
    }

    @Test
    void profitCategoryPhrasingsAndEnglishMostProfitStayOnTheProfitReport() {
        for (String question : new String[]{
                "上周哪种啤酒毛利最高？",
                "上周毛利率最高的啤酒是哪款？",
                "2026-12-24 最赚钱的葡萄酒是哪款？",
                "Which wine earned us the most profit last week?",
                "Which product had the highest gross margin last week?"
        }) {
            String intent = ReportAdhocRouter.maybeOverride(question, null);
            assertTrue("report_top_product_profit".equals(intent)
                    || "report_top_product_margin".equals(intent), question + " => " + intent);
        }
    }

    @Test
    void paymentMixEnglishAndCashCardWordingUseThePaymentReport() {
        assertEquals("report_payment_mix",
                ReportAdhocRouter.maybeOverride("What was the payment mix on 2026-12-23?", null));
        assertEquals("report_payment_mix",
                ReportAdhocRouter.maybeOverride("现金和刷卡各收了多少？", "qa"));
        assertNull(ReportAdhocRouter.maybeOverride("现金和刷卡各收了多少？", null));
    }

    @Test
    void explicitStockValueLimitIsRecognisedConsistentlyBeforePlannerRouting() {
        assertTrue(ReportAdhocRouter.asksForStockValueLimit("库存资金占用前五的商品是哪些？"));
        assertTrue(ReportAdhocRouter.asksForStockValueLimit("库存资金占用最高的前三个商品是哪些？"));
        assertTrue(ReportAdhocRouter.asksForStockValueLimit("Top 5 products by inventory value"));
        assertFalse(ReportAdhocRouter.asksForStockValueLimit("库存资金占用最高的商品有哪些？"));
        assertFalse(ReportAdhocRouter.asksForStockValueLimit("哪些商品库存金额最高？"));
    }

    @Test
    void customerBalanceSummaryWordingIsDistinctFromNamedCustomerLookups() {
        for (String question : new String[]{
                "客户欠款总额是多少？",
                "客户账面欠款合计多少？",
                "客户一共欠我们多少钱？",
                "What is the total customer owing balance?",
                "How much do customers owe us in total?"
        }) {
            assertEquals("report_customer_owing_summary",
                    ReportAdhocRouter.maybeOverride(question, null), question);
        }
        assertNull(ReportAdhocRouter.maybeOverride("列出所有客户的欠款", null));
        assertNull(ReportAdhocRouter.maybeOverride("哪些客户有欠款？", null));
    }

    @Test
    void topProductByUnitsBestWordingIsRecognisedAndNeverClaimedByCategoryOrRevenue() {
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride("最近销量最好的商品", null));
        assertEquals("report_top_product",
                ReportAdhocRouter.topRankingCapability("那销量最好的商品是哪个"));
        assertEquals("report_top_product_revenue",
                ReportAdhocRouter.topRankingCapability("哪个商品销售额最高"));
        assertEquals("",
                ReportAdhocRouter.topRankingCapability("哪个品类销量最好"));
        assertEquals("", ReportAdhocRouter.topRankingCapability("昨天销量多少"));
    }

    @Test
    void bestSellingWordingIsRecognisedAsAUnitsRankingFollowUp() {
        assertEquals("report_top_product", ReportAdhocRouter.topRankingCapability("最好卖的是啥"));
        assertEquals("report_top_product", ReportAdhocRouter.topRankingCapability("那最好卖的是什么"));
        assertEquals("report_top_product", ReportAdhocRouter.maybeOverride("昨天最好卖的是啥", null));
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql("最好卖的是啥"));
    }

    @Test
    void completedRelativePeriodRevenueComparisonsUseTheNativeComparisonReport() {
        for (String question : new String[]{
                "昨天和大前天营业额对比",
                "上周和上上周营业额对比",
                "昨天和前天的销售额差多少",
                "昨天营业额和前天比怎么样？",
                "Compare sales yesterday with the day before yesterday",
                "Compare revenue last week versus the week before last"
        }) {
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, "report_adhoc"), question);
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, null), question);
        }
        // In-progress periods and mixed metrics stay off the completed-period comparison template.
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("Compare sales last week with this week"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("本周和上周营业额对比"));
        assertTrue(ReportAdhocRouter.shouldUseNl2Sql("昨天和前天销量对比"));
    }

    @Test
    void refundCountPhrasingIsRecognisedAsSalesAdjustments() {
        assertEquals("report_sales_adjustments",
                ReportAdhocRouter.maybeOverride("昨天退了多少笔款？", null));
        assertEquals("report_sales_adjustments",
                ReportAdhocRouter.maybeOverride("昨天退了多少笔款？", "report_sales"));
        assertTrue(ReportAdhocRouter.isSalesAdjustmentQuestion("昨天退了多少笔款？"));
    }

    @Test
    void categoryRevenueQuestionRoutesToSalesWithItsCategoryInsteadOfStorewideOrNl2Sql() {
        for (String question : new String[]{
                "昨天啤酒营业额是多少？",
                "昨天红酒的销售额是多少？",
                "beer sales yesterday"
        }) {
            assertTrue(ReportAdhocRouter.isCategoryRevenueQuestion(question), question);
            assertEquals("report_sales", ReportAdhocRouter.maybeOverride(question, null), question);
            assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
        }
        // Category rankings, unit counts, shares and store-wide totals keep their own route.
        assertFalse(ReportAdhocRouter.isCategoryRevenueQuestion("昨天哪个品类营业额最高？"));
        assertFalse(ReportAdhocRouter.isCategoryRevenueQuestion("昨天啤酒卖了多少瓶？"));
        assertFalse(ReportAdhocRouter.isCategoryRevenueQuestion("昨天啤酒营业额占比多少？"));
        assertFalse(ReportAdhocRouter.isCategoryRevenueQuestion("昨天全店营业额是多少？"));
        assertEquals("report_top_category_revenue",
                ReportAdhocRouter.maybeOverride("昨天哪个品类营业额最高？", null));
    }
}
