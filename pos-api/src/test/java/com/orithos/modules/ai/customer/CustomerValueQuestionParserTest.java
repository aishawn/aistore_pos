package com.orithos.modules.ai.customer;

import com.orithos.modules.ai.customer.CustomerValueQuestion.Focus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerValueQuestionParserTest {

    @Test
    void recognisesAverageCustomerSpendQuestions() {
        for (String question : new String[]{
                "每位客户平均消费多少？",
                "客户平均消费额是多少",
                "平均每位客户花费多少",
                "人均消费是多少？",
                "average spend per customer",
                "What is the average customer spend?",
        }) {
            CustomerValueQuestion parsed = CustomerValueQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError(question));
            assertEquals(Focus.AVERAGE_SPEND, parsed.focus(), question);
        }
    }

    @Test
    void recognisesRepeatAndFrequencyQuestionsAndPeriods() {
        CustomerValueQuestion repeat = CustomerValueQuestionParser.parse("上个月复购率是多少？").orElseThrow();
        assertEquals(Focus.REPEAT_RATE, repeat.focus());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.LAST_MONTH, repeat.period().kind());
        assertEquals(Focus.REPEAT_RATE, CustomerValueQuestionParser.parse("回头客比例").orElseThrow().focus());
        assertEquals(Focus.REPEAT_RATE, CustomerValueQuestionParser.parse("repeat purchase rate").orElseThrow().focus());

        for (String question : new String[]{
                "客户平均购买次数是多少",
                "购买频率",
                "客户平均一年买几次",
                "average orders per customer",
                "purchase frequency",
        }) {
            assertEquals(Focus.PURCHASE_FREQUENCY,
                    CustomerValueQuestionParser.parse(question).orElseThrow().focus(), question);
        }
    }

    @Test
    void storeLevelMetricsAndRankingsAreNotHijacked() {
        for (String question : new String[]{
                "今天客单价是多少？",
                "昨天的平均客单价是多少？",
                "今天销售额是多少？",
                "哪个客户消费最高？",
                "最近购买最多的用户是谁？",
                "列出所有客户的积分",
        }) {
            assertTrue(CustomerValueQuestionParser.parse(question).isEmpty(), question);
        }
    }
}
