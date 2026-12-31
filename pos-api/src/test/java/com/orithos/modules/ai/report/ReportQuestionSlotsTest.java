package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportQuestionSlotsTest {

    @Test
    void parsesTopLimitsFromCashierPhrasing() {
        assertEquals(5, ReportQuestionSlots.topProductLimit("列出今天售卖的top5"));
        assertEquals(5, ReportQuestionSlots.topProductLimit("today top 5 sellers"));
        assertEquals(3, ReportQuestionSlots.topProductLimit("销量前3的商品"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("今天哪个货卖得最好"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("本周商品销量排行"));
    }

    @Test
    void parsesWordLimitsAndTreatsPopularitySynonymsAsSingularBestSeller() {
        assertEquals(5, ReportQuestionSlots.topProductLimit("昨天销量前五的商品有哪些？"));
        assertEquals(3, ReportQuestionSlots.topProductLimit("昨天卖得最多的三款商品是哪些？"));
        assertEquals(5, ReportQuestionSlots.topProductLimit("昨天卖得最好的五款啤酒是哪些？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天最畅销的酒是什么？"));
        assertEquals(11, ReportQuestionSlots.topProductLimit("前十一名商品"));
        assertEquals(5, ReportQuestionSlots.topProductLimit("昨天 top five products 是什么？"));
        assertEquals(5, ReportQuestionSlots.topProductLimit("Which five products sold the most units this week?"));
        assertEquals(25, ReportQuestionSlots.topProductLimit("the twenty-five best-selling items"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天店里最畅销的酒是什么？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天哪款啤酒最受欢迎？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("2026-12-24 卖得最火的啤酒是哪款？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天最走量的单品是什么？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天哪款啤酒卖爆了？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天销量冠军是哪个？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("What was the top-selling beer yesterday?"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天哪款红酒销售额最高？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天营业收入最高的是哪款商品？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("What sold best this month?"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("Which wine earned us the most profit last week?"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("Which product made the most profit yesterday?"));
        // The 的/得 particle is interchangeable in cashier phrasing.
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖的最好的是？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖的最多的是？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖的最火的是什么？"));
        // "比较好" is an adverb ("relatively well"), not a comparison verb.
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖的比较好的是？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖得比较好的商品是哪个？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖得比较多的是什么？"));
    }

    @Test
    void explicitQuestionLimitWinsOverModelHintButValidHintFillsAmbiguousWording() {
        assertEquals(2, ReportQuestionSlots.topProductLimit("top 2 products", "9"));
        assertEquals(7, ReportQuestionSlots.topProductLimit("show me the leaders", "7"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("show me the leaders", "not-a-number"));
    }

    @Test
    void pluralBestSellerQuestionsListMultipleProductsInsteadOfOnlyTheWinner() {
        assertEquals(10, ReportQuestionSlots.topProductLimit("昨天有哪些商品卖得最好？"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("昨天哪些产品销量最高？"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("昨天哪几款啤酒卖得最好？"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("Which products sold the most yesterday?"));
        assertEquals(10, ReportQuestionSlots.topProductLimit("What were the best-selling items yesterday?"));
        // Explicit plural wording must also beat a model-supplied singular hint.
        assertEquals(10, ReportQuestionSlots.topProductLimit("昨天有哪些商品卖得最好？", "1"));
        // Singular questions remain a single-winner lookup.
        assertEquals(1, ReportQuestionSlots.topProductLimit("昨天卖得最好的是哪款商品？"));
        assertEquals(1, ReportQuestionSlots.topProductLimit("Which product sold the best yesterday?"));
    }

    @Test
    void extractsDeadStockCategoryHints() {
        assertEquals("酒", ReportQuestionSlots.deadStockCategory("最近哪款酒滞销了"));
        assertEquals("啤酒", ReportQuestionSlots.deadStockCategory("哪些啤酒滞销"));
        assertNull(ReportQuestionSlots.deadStockCategory("连续30天没有销售的商品有哪些"));
        assertNull(ReportQuestionSlots.deadStockCategory("昨天哪款酒卖得好"));
        assertNull(ReportQuestionSlots.deadStockCategory("昨天哪款酒卖的好"));
    }

    @Test
    void extractsSalesCategoryForRankings() {
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("昨天啤酒卖得最好"));
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("昨天啤酒卖的最好的是？"));
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("昨天哪款啤酒最受欢迎？"));
        assertEquals("零食", ReportQuestionSlots.salesCategoryHint("昨天最畅销的零食是什么？"));
        assertEquals("红酒", ReportQuestionSlots.salesCategoryHint("昨天哪款红酒最畅销？"));
        assertEquals("苹果酒", ReportQuestionSlots.salesCategoryHint("昨天最畅销的苹果酒是什么？"));
        assertEquals("红酒", ReportQuestionSlots.salesCategoryHint("昨天红酒销售额最高的是哪款？"));
        assertEquals("葡萄酒", ReportQuestionSlots.salesCategoryHint("昨天葡萄酒销量最高的品牌"));
        assertEquals("wines", ReportQuestionSlots.salesCategoryHint("Which five wines sold the best yesterday?"));
        assertEquals("beer", ReportQuestionSlots.salesCategoryHint("What was the top-selling beer yesterday?"));
        assertEquals("cider", ReportQuestionSlots.salesCategoryHint("Top cider yesterday"));
        assertNull(ReportQuestionSlots.salesCategoryHint("昨天最畅销的酒是什么？"));
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("上周哪种啤酒毛利最高？"));
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("上周毛利率最高的啤酒是哪款？"));
        assertEquals("葡萄酒", ReportQuestionSlots.salesCategoryHint("2026-12-24 最赚钱的葡萄酒是哪款？"));
        assertEquals("wine", ReportQuestionSlots.salesCategoryHint("Which wine earned us the most profit last week?"));
        assertEquals("葡萄酒", ReportQuestionSlots.explicitCategoryHint("2026-12-24 葡萄酒卖了多少件？"));
        assertEquals("啤酒", ReportQuestionSlots.explicitCategoryHint("2026-12-24 啤酒卖了多少件？"));
        assertEquals("wine", ReportQuestionSlots.explicitCategoryHint("How many bottles of wine did we sell on 2026-12-24?"));
        assertNull(ReportQuestionSlots.explicitCategoryHint("2026-12-24 Peroni 卖了多少件？"));
    }

    @Test
    void detectsWhetherDeadStockWindowWasExplicitlyRequested() {
        assertTrue(ReportQuestionSlots.hasExplicitLookback("最近60天哪些商品滞销？"));
        assertTrue(ReportQuestionSlots.hasExplicitLookback("连续三十天没有销售的商品"));
        assertTrue(ReportQuestionSlots.hasExplicitLookback("slow-moving wines in the last seven days"));
        assertFalse(ReportQuestionSlots.hasExplicitLookback("Which wines have been slow-moving recently?"));
        assertFalse(ReportQuestionSlots.hasExplicitLookback("最近哪款酒滞销了？"));
    }

    @Test
    void detectsWhyFollowUps() {
        assertTrue(ReportQuestionSlots.asksWhy("今天哪个货卖得最好，为什么？"));
    }
}
