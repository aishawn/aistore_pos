package com.orithos.modules.ai.customer;

import com.orithos.modules.ai.customer.CustomerActivityQuestion.Kind;
import com.orithos.modules.ai.customer.CustomerActivityQuestion.Metric;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerActivityQuestionParserTest {

    @Test
    void recognisesProductBuyerQuestions() {
        for (String question : new String[]{
                "哪些客户买过Peroni？",
                "谁买过Peroni？",
                "买过Peroni的客户有哪些？",
                "最近买过Peroni的客户",
                "哪些客户最近购买了Peroni",
                "which customers bought Peroni?",
                "who bought Peroni?",
                "customers who bought Peroni",
        }) {
            CustomerActivityQuestion parsed = CustomerActivityQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError(question));
            assertEquals(Kind.CUSTOMERS_BY_PRODUCT, parsed.kind(), question);
            assertEquals("Peroni", parsed.productTerm(), question);
        }
    }

    @Test
    void recognisesProductScopedCustomerRankings() {
        CustomerActivityQuestion beer = CustomerActivityQuestionParser.parse("哪个客户买啤酒最多？").orElseThrow();
        assertEquals(Kind.TOP_BUYERS_BY_PRODUCT, beer.kind());
        assertEquals("啤酒", beer.productTerm());
        assertEquals(Metric.UNITS, beer.metric());
        assertEquals(10, beer.limit());
        assertTrue(beer.period() == null);

        CustomerActivityQuestion recent = CustomerActivityQuestionParser.parse(
                "最近30天买啤酒最多的前5位客户").orElseThrow();
        assertEquals(Kind.TOP_BUYERS_BY_PRODUCT, recent.kind());
        assertEquals("啤酒", recent.productTerm());
        assertEquals(5, recent.limit());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, recent.period().kind());
        assertEquals(30, recent.period().amount());

        CustomerActivityQuestion spend = CustomerActivityQuestionParser.parse("哪些客户买Peroni花钱最多？").orElseThrow();
        assertEquals("Peroni", spend.productTerm());
        assertEquals(Metric.SPEND, spend.metric());

        CustomerActivityQuestion orders = CustomerActivityQuestionParser.parse("哪些客户买啤酒次数最多？").orElseThrow();
        assertEquals("啤酒", orders.productTerm());
        assertEquals(Metric.ORDERS, orders.metric());

        CustomerActivityQuestion english = CustomerActivityQuestionParser.parse(
                "Who bought the most beer this month?").orElseThrow();
        assertEquals(Kind.TOP_BUYERS_BY_PRODUCT, english.kind());
        assertEquals("beer", english.productTerm());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH, english.period().kind());

        CustomerActivityQuestion englishSpend = CustomerActivityQuestionParser.parse(
                "which customer spent the most on beer this month?").orElseThrow();
        assertEquals("beer", englishSpend.productTerm());
        assertEquals(Metric.SPEND, englishSpend.metric());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH, englishSpend.period().kind());
    }

    @Test
    void genericCustomerRankingsStayWithTheDirectoryService() {
        for (String question : new String[]{
                "哪些客户买得最多？",
                "哪些客户消费金额最高？",
                "哪些客户购买次数最多？",
                "最近购买最多的用户的手机号",
                "top customers by spend this month",
                "top 10 customers by spend this month",
                "Who bought the most? Give me their phone number.",
                "who bought the most?",
                "top customers 手机号",
        }) {
            assertTrue(CustomerActivityQuestionParser.parse(question).isEmpty(), question);
        }
    }

    @Test
    void specificCustomerPurchaseHistoryIsRecognised() {
        for (String question : new String[]{
                "张三最近买了什么商品？",
                "帮我查一下客户 Alex 最近买了什么商品？",
                "张三的购买记录",
                "张三上个月买了什么",
                "张三最近买了哪些商品",
                "客户张三最近买了什么",
                "What did Alex buy recently?",
                "Alex's recent purchases",
                "Show Alex's recent orders",
        }) {
            CustomerActivityQuestion parsed = CustomerActivityQuestionParser.parse(question).orElseThrow(
                    () -> new AssertionError(question));
            assertEquals(Kind.CUSTOMER_PURCHASE_HISTORY, parsed.kind(), question);
            assertTrue(parsed.customerSearch() != null && !parsed.customerSearch().isBlank(), question);
        }
        assertEquals("张三", CustomerActivityQuestionParser.parse("张三最近买了什么商品？")
                .orElseThrow().customerSearch());
        assertEquals("Alex", CustomerActivityQuestionParser.parse("What did Alex buy recently?")
                .orElseThrow().customerSearch());
        assertEquals("Alex", CustomerActivityQuestionParser.parse("Alex's recent purchases")
                .orElseThrow().customerSearch());
        assertEquals("Alex", CustomerActivityQuestionParser.parse("Show Alex's recent orders")
                .orElseThrow().customerSearch());
    }

    @Test
    void historyPeriodAndLimitAreParsed() {
        CustomerActivityQuestion parsed = CustomerActivityQuestionParser.parse(
                "张三最近30天最近5笔购买记录").orElseThrow();
        assertEquals(Kind.CUSTOMER_PURCHASE_HISTORY, parsed.kind());
        assertEquals(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, parsed.period().kind());
        assertEquals(30, parsed.period().amount());
        assertEquals(5, parsed.limit());
    }

    @Test
    void negatedProductQuestionsAreNotTurnedIntoPositiveBuyers() {
        assertTrue(CustomerActivityQuestionParser.parse("哪些客户没买过Peroni？").isEmpty());
        assertTrue(CustomerActivityQuestionParser.parse("哪些客户没有购买过Peroni？").isEmpty());
        assertTrue(CustomerActivityQuestionParser.parse("哪些客户最近90天没买过Peroni？").isEmpty());
    }

    @Test
    void productTokenExpansionCoversChineseCategoryNames() {
        assertTrue(CustomerActivityService.productSearch("啤酒").categoryNames().contains("BEER"));
        assertTrue(CustomerActivityService.productSearch("威士忌").nameTokens().contains("whisky"));
        assertTrue(CustomerActivityService.productSearch("葡萄酒").categoryNames().contains("WINE"));
        assertTrue(CustomerActivityService.productSearch("Peroni").nameTokens().contains("Peroni"));
    }
}
