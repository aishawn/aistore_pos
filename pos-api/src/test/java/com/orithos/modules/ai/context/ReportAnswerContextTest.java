package com.orithos.modules.ai.context;

import com.orithos.modules.ai.dto.ReportTable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportAnswerContextTest {

    private static Map<String, String> stockSummarySlots() {
        ReportTable table = new ReportTable(
                List.of("totalSkus", "positiveSkus", "positiveUnits", "negativeSkus"),
                List.of(Map.of(
                        "totalSkus", 5084L,
                        "positiveSkus", 1330L,
                        "positiveUnits", 67035L,
                        "negativeSkus", 0L)));
        return ReportAnswerContext.captureIntoSlots("report_stock_summary", table);
    }

    @Test
    void plainLanguageExplainsLastStockSummary() {
        Map<String, String> slots = stockSummarySlots();
        String answer = ReportAnswerContext.tryAnswer(
                "没听懂，说大白话", "report_stock_summary", slots, true).orElseThrow();
        assertTrue(answer.contains("5084"));
        assertTrue(answer.contains("1330"));
        assertTrue(answer.contains("补货"));
    }

    @Test
    void numericFollowUpIsNotTreatedAsProductName() {
        Map<String, String> slots = stockSummarySlots();
        String answer = ReportAnswerContext.tryAnswer(
                "1330是什么商品？", "report_stock_summary", slots, true).orElseThrow();
        assertTrue(answer.contains("不是"));
        assertTrue(answer.contains("正库存"));
    }

    @Test
    void comparesTwoMetricsFromLastAnswer() {
        Map<String, String> slots = stockSummarySlots();
        String answer = ReportAnswerContext.tryAnswer(
                "5084和1330的区别", "report_stock_summary", slots, true).orElseThrow();
        assertTrue(answer.contains("5084"));
        assertTrue(answer.contains("1330"));
        assertTrue(answer.contains("补货"));
    }
}