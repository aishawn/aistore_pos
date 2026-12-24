package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void extractsDeadStockCategoryHints() {
        assertEquals("酒", ReportQuestionSlots.deadStockCategory("最近哪款酒滞销了"));
        assertEquals("啤酒", ReportQuestionSlots.deadStockCategory("哪些啤酒滞销"));
        assertNull(ReportQuestionSlots.deadStockCategory("连续30天没有销售的商品有哪些"));
        assertNull(ReportQuestionSlots.deadStockCategory("昨天哪款酒卖得好"));
    }

    @Test
    void extractsSalesCategoryForRankings() {
        assertEquals("啤酒", ReportQuestionSlots.salesCategoryHint("昨天啤酒卖得最好"));
    }

    @Test
    void detectsWhyFollowUps() {
        assertTrue(ReportQuestionSlots.asksWhy("今天哪个货卖得最好，为什么？"));
    }
}