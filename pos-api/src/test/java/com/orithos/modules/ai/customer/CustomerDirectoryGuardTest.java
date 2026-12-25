package com.orithos.modules.ai.customer;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerDirectoryGuardTest {

    @Test
    void supportedCustomerDirectoryQuestionsPassTheGuard() {
        for (String question : new String[]{
                "哪些客户没有手机号？",
                "有哪些客户有邮箱？",
                "列出最近购买的客户手机号和邮箱",
                "最近购买最多的用户的手机号",
                "上个月消费最高的前5位客户",
                "哪些客户买得最多？",
                "哪些客户消费金额最高？",
                "top 10 customers by spend this month",
                "哪些客户买得最多？",
                "列出所有客户的生日、会员等级、积分、欠款和公司",
                "张三的地址是什么？",
                "有哪些客户有联系方式？",
                "所有客户信息",
        }) {
            CustomerDirectoryQuestion query = CustomerDirectoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError("parser should recognise: " + question));
            assertTrue(CustomerDirectoryGuard.check(question, query).isEmpty(), question);
        }
    }

    @Test
    void numericThresholdsNeverBecomeUnfilteredLists() {
        for (String question : new String[]{
                "哪些客户欠款超过100？",
                "哪些客户积分大于500？",
                "哪些客户信用额度低于50？",
                "customers with owing over 100",
        }) {
            CustomerDirectoryQuestion query = CustomerDirectoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError("parser should recognise: " + question));
            assertEquals(CustomerDirectoryGuard.Reason.NUMERIC_CONDITION,
                    CustomerDirectoryGuard.check(question, query).orElseThrow(), question);
        }
    }

    @Test
    void negatedOrInactivePurchaseQuestionsAreNotReversedIntoRecentBuyers() {
        for (String question : new String[]{
                "最近90天没购买的客户有哪些？",
                "dormant customers phone",
        }) {
            CustomerDirectoryQuestion query = CustomerDirectoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError("parser should recognise: " + question));
            assertEquals(CustomerDirectoryGuard.Reason.NEGATED_OR_INACTIVE_PURCHASE,
                    CustomerDirectoryGuard.check(question, query).orElseThrow(), question);
        }
    }

    @Test
    void attributeConditionsAreGuardedInsteadOfReturningAllCustomers() {
        for (String question : new String[]{
                "哪些客户生日在本月？",
                "哪些客户的会员等级是VIP？",
                "哪些客户有欠款？",
                "哪些客户订阅了营销邮件？",
                "列出所有客户里地址在北京的客户？",
                "哪些客户生日在3月？",
                "哪些客户邮箱是gmail.com？",
                "哪些客户名字叫John？",
        }) {
            Optional<CustomerDirectoryQuestion> parsed = CustomerDirectoryQuestionParser.parse(question);
            if (parsed.isEmpty()) continue;
            Optional<CustomerDirectoryGuard.Reason> reason = CustomerDirectoryGuard.check(question, parsed.get());
            assertTrue(reason.isPresent(), question);
            assertEquals(CustomerDirectoryGuard.Reason.ATTRIBUTE_CONDITION, reason.get(), question);
        }
    }

    @Test
    void productScopedRankingIsGuardedButGenericRankingIsNot() {
        for (String question : new String[]{
                "哪个客户买啤酒最多？",
                "哪些客户买Peroni最多？",
                "哪些客户买得最多？",
                "哪些客户消费金额最高？",
                "哪些客户购买次数最多？",
                "哪些客户买东西最多？",
                "top customers by spend this month",
        }) {
            CustomerDirectoryQuestion query = CustomerDirectoryQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError("parser should recognise: " + question));
            Optional<CustomerDirectoryGuard.Reason> reason = CustomerDirectoryGuard.check(question, query);
            if (question.contains("买啤酒") || question.contains("Peroni")) {
                assertEquals(CustomerDirectoryGuard.Reason.PRODUCT_SCOPED_RANKING,
                        reason.orElseThrow(), question);
            } else {
                assertTrue(reason.isEmpty(), question);
            }
        }
    }

    @Test
    void clarificationMessagesAreLocalisedAndDoNotInventValues() {
        for (boolean chinese : new boolean[]{true, false}) {
            for (CustomerDirectoryGuard.Reason reason : CustomerDirectoryGuard.Reason.values()) {
                String message = CustomerDirectoryGuard.message(reason, chinese);
                assertTrue(message != null && !message.isBlank());
                assertTrue(reason.fastPathId().startsWith("customer_directory_"));
            }
        }
        assertTrue(CustomerDirectoryGuard.message(CustomerDirectoryGuard.Reason.NUMERIC_CONDITION, true)
                .contains("没有执行"));
        assertTrue(CustomerDirectoryGuard.message(CustomerDirectoryGuard.Reason.PRODUCT_SCOPED_RANKING, true)
                .contains("全店客户排行"));
    }
}
