package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataFreshnessAnswerTest {

    @Test
    void recognisesFreshnessQuestionsOnly() {
        assertTrue(DataFreshnessAnswer.isFreshnessQuestion("昨天的数据什么时候更新的"));
        assertTrue(DataFreshnessAnswer.isFreshnessQuestion("这些数字准吗"));
        assertTrue(DataFreshnessAnswer.isFreshnessQuestion("When was this data last updated?"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("昨天销量如何"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("最近7天呢"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("以后每天几点自动更新？"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("销售数据存了多久的？2年么？"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("How long do you keep sales data?"));
        assertFalse(DataFreshnessAnswer.isFreshnessQuestion("数据保存期限是多久"));
        assertTrue(DataFreshnessAnswer.isFreshnessQuestion("这数据是什么时候的"));
    }

    @Test
    void answersFromThePreviousAnswersProvenanceInStoreLocalTime() {
        Map<String, String> lastSlots = Map.of(
                "ctx_data_as_of", "2026-12-30T00:52:00Z",
                "ctx_data_source", "orithos_ledger",
                "ctx_data_status", "available",
                "ctx_period_from", "2026-12-29",
                "ctx_period_to", "2026-12-29",
                "ctx_time_zone", "Australia/Melbourne");
        String answer = DataFreshnessAnswer.answer("昨天的数据什么时候更新的", lastSlots);
        assertTrue(answer.contains("Orithos 门店数据"));
        assertTrue(answer.contains("2026-12-30 11:52"));
        assertTrue(answer.contains("Australia/Melbourne"));
        assertTrue(answer.contains("2026-12-29 至 2026-12-29"));
        assertTrue(answer.contains("不是实时刷新承诺"));
    }

    @Test
    void doesNotInventARefreshTimeWhenNoProvenanceExists() {
        String answer = DataFreshnessAnswer.answer("这些数字准吗", Map.of());
        assertTrue(answer.contains("没有上一轮回答的数据截止时间记录"));
        assertTrue(answer.contains("不会编造一个固定的自动更新时间"));
    }

    @Test
    void answersInEnglish() {
        String answer = DataFreshnessAnswer.answer("When was this data last updated?",
                Map.of("ctx_data_as_of", "2026-12-30T00:52:00Z", "ctx_time_zone", "Australia/Melbourne"));
        assertTrue(answer.contains("current as of 2026-12-30 11:52"));
        assertTrue(answer.contains("No fixed live refresh is promised"));
    }
}
