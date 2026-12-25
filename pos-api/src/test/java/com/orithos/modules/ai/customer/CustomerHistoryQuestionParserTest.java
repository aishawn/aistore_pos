package com.orithos.modules.ai.customer;

import com.orithos.modules.ai.customer.CustomerHistoryQuestion.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerHistoryQuestionParserTest {

    @Test
    void parsesPaymentHistoryForNamedCustomers() {
        for (String question : new String[]{
                "张三的付款记录",
                "帮我查一下客户 Alex 最近付款记录",
                "Alex's payment history",
                "Show Alex's recent payments",
                "payment history for Alex",
        }) {
            CustomerHistoryQuestion parsed = CustomerHistoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError(question));
            assertEquals(Kind.PAYMENTS, parsed.kind(), question);
            assertNotNull(parsed.customerSearch(), question);
            assertTrue(parsed.customerSearch().contains("Alex") || parsed.customerSearch().contains("张三"), question);
        }
    }

    @Test
    void parsesRevisionHistoryAndWhoChangedQuestions() {
        for (String question : new String[]{
                "张三的变更历史",
                "张三的修改记录",
                "张三最近资料修改记录",
                "谁改过张三的手机号",
                "Alex's change history",
        }) {
            CustomerHistoryQuestion parsed = CustomerHistoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError(question));
            assertEquals(Kind.REVISIONS, parsed.kind(), question);
            assertNotNull(parsed.customerSearch(), question);
        }
        assertEquals("张三", CustomerHistoryQuestionParser.parse("谁改过张三的手机号").orElseThrow().customerSearch());
    }

    @Test
    void pointsHistoryIsRecognisedAsAnExplicitUnavailableLedger() {
        assertEquals(Kind.LOYALTY_LEDGER_UNAVAILABLE,
                CustomerHistoryQuestionParser.parse("张三的积分流水").orElseThrow().kind());
        assertEquals(Kind.LOYALTY_LEDGER_UNAVAILABLE,
                CustomerHistoryQuestionParser.parse("points history for Alex").orElseThrow().kind());
    }

    @Test
    void genericOrNonHistoryQuestionsAreNotHijacked() {
        for (String question : new String[]{
                "有哪些客户的付款记录？",
                "所有客户的变更历史",
                "付款方式是什么？",
                "张三的积分是多少？",
                "列出所有客户的积分",
                "最近付款最多的客户是谁？",
                "今天销售额是多少？",
        }) {
            assertTrue(CustomerHistoryQuestionParser.parse(question).isEmpty(), question);
        }
    }
}
