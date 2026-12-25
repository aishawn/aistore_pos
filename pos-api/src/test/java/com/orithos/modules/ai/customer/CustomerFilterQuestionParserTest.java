package com.orithos.modules.ai.customer;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerFilterQuestionParserTest {

    @Test
    void parsesOwingAndPointsThresholds() {
        CustomerFilterQuestion owing = CustomerFilterQuestionParser.parse("哪些客户欠款超过100？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.OWING_ABOVE, owing.kind());
        assertEquals(new BigDecimal("100"), owing.threshold());
        assertFalse(owing.inclusive());
        assertFalse(owing.countOnly());

        CustomerFilterQuestion count = CustomerFilterQuestionParser.parse("有多少客户欠款超过100？").orElseThrow();
        assertTrue(count.countOnly());

        CustomerFilterQuestion below = CustomerFilterQuestionParser.parse("哪些客户欠款低于50？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.OWING_BELOW, below.kind());
        assertEquals(new BigDecimal("50"), below.threshold());

        CustomerFilterQuestion points = CustomerFilterQuestionParser.parse("哪些客户积分大于500？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.POINTS_ABOVE, points.kind());
        assertEquals(new BigDecimal("500"), points.threshold());

        CustomerFilterQuestion english = CustomerFilterQuestionParser.parse(
                "which customers have owing over 100?").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.OWING_ABOVE, english.kind());
        assertEquals(new BigDecimal("100"), english.threshold());
    }

    @Test
    void parsesBirthdayAndInactiveAndNeverPurchasedFilters() {
        assertEquals(CustomerFilterQuestion.Kind.BIRTHDAY_THIS_MONTH,
                CustomerFilterQuestionParser.parse("哪些客户生日在本月？").orElseThrow().kind());
        assertEquals(CustomerFilterQuestion.Kind.BIRTHDAY_NEXT_MONTH,
                CustomerFilterQuestionParser.parse("下个月过生日的客户有哪些？").orElseThrow().kind());

        CustomerFilterQuestion inactive = CustomerFilterQuestionParser.parse(
                "最近90天没购买的客户有哪些？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.INACTIVE_DAYS, inactive.kind());
        assertEquals(90, inactive.days());

        CustomerFilterQuestion english = CustomerFilterQuestionParser.parse(
                "customers with no purchase in the last 30 days").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.INACTIVE_DAYS, english.kind());
        assertEquals(30, english.days());

        assertEquals(CustomerFilterQuestion.Kind.NEVER_PURCHASED,
                CustomerFilterQuestionParser.parse("哪些客户从没买过东西？").orElseThrow().kind());
    }

    @Test
    void parsesCreatedGroupAndMarketingFilters() {
        CustomerFilterQuestion created = CustomerFilterQuestionParser.parse("本月新增客户有多少？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.CREATED_IN_PERIOD, created.kind());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH, created.period().kind());
        assertTrue(created.countOnly());

        CustomerFilterQuestion group = CustomerFilterQuestionParser.parse("会员等级是VIP的客户有哪些？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.GROUP_NAME, group.kind());
        assertEquals("VIP", group.value());

        CustomerFilterQuestion belongs = CustomerFilterQuestionParser.parse("哪些客户属于VIP组？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.GROUP_NAME, belongs.kind());
        assertEquals("VIP", belongs.value());

        CustomerFilterQuestion marketing = CustomerFilterQuestionParser.parse("哪些客户订阅了营销邮件？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.MARKETING_OPTED_IN, marketing.kind());
    }

    @Test
    void plainListingsAndUnrelatedQuestionsAreNotFilters() {
        for (String question : new String[]{
                "列出所有客户的欠款和积分",
                "有哪些客户有邮箱？",
                "张三的完整资料",
                "所有客户信息",
                "有哪些客户有联系方式？",
                "列出所有客户的生日",
                "今天销售额是多少？",
        }) {
            assertTrue(CustomerFilterQuestionParser.parse(question).isEmpty(), question);
        }
    }

    @Test
    void compoundFiltersAreNeverAnsweredWithOnlyTheFirstCondition() {
        for (String question : new String[]{
                "欠款超过100且生日在本月的客户有哪些？",
                "最近90天没购买且有欠款的客户",
                "会员等级是VIP且已订阅营销邮件的客户",
        }) {
            assertTrue(CustomerFilterQuestionParser.parse(question).isEmpty(), question);
        }
        CustomerFilterQuestion inactivePerfective = CustomerFilterQuestionParser.parse(
                "最近90天没购买过的客户有哪些？").orElseThrow();
        assertEquals(CustomerFilterQuestion.Kind.INACTIVE_DAYS, inactivePerfective.kind());
        assertEquals(90, inactivePerfective.days());
    }
}
