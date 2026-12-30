package com.orithos.modules.ai.context;

import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductFollowUpAnswerTest {

    private static final TenantContext TENANT =
            new TenantContext(55L, 55L, 1L, List.of(55L), Set.of(TenantContext.PERM_QUERY));

    private NativeAiReportQueryService catalogue() {
        NativeAiReportQueryService reports = mock(NativeAiReportQueryService.class);
        List<Map<String, Object>> rows = List.of(
                Map.of("id", "1330", "name", "Test Pale Lager 375mL",
                        "list_price", new BigDecimal("6.99"), "quantity", new BigDecimal("12")),
                Map.of("id", "5084", "name", "Premium Lager 375mL",
                        "list_price", new BigDecimal("8.50"), "quantity", new BigDecimal("0")));
        when(reports.lookupProduct(eq(TENANT), anyString()))
                .thenReturn(new NativeAiReportQueryService.ProductSearchResult(rows, null));
        return reports;
    }

    @Test
    void comparesTheFocusedProductWithAnExplicitId() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        Optional<ProductFollowUpAnswer.Outcome> outcome = Optional.ofNullable(answer.tryAnswer(
                "它比5084贵多少", Map.of("focus_product_id", "1330", "focus_product_name", "Test Pale Lager 375mL"),
                TENANT, true));
        assertTrue(outcome.isPresent());
        assertEquals("product_price_comparison", outcome.get().fastPathId());
        assertTrue(outcome.get().answer().contains("#1330"));
        assertTrue(outcome.get().answer().contains("#5084"));
        assertTrue(outcome.get().answer().contains("便宜"));
        assertTrue(outcome.get().answer().contains("A$1.51"));
        assertEquals("1330", outcome.get().slots().get("focus_product_id"));
    }

    @Test
    void answersStockQuestionForAnExplicitProductId() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        ProductFollowUpAnswer.Outcome outcome = answer.tryAnswer(
                "5084还有库存吗", Map.of("focus_product_id", "1330"), TENANT, true);
        assertNotNull(outcome);
        assertEquals("product_stock_follow_up", outcome.fastPathId());
        assertTrue(outcome.answer().contains("Premium Lager 375mL"));
        assertTrue(outcome.answer().contains("0 件"));
        assertTrue(outcome.answer().contains("可能不是实时"));
    }

    @Test
    void answersPronounPriceFollowUpInEnglish() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        ProductFollowUpAnswer.Outcome outcome = answer.tryAnswer(
                "What's its price?", Map.of("focus_product_id", "1330"), TENANT, false);
        assertNotNull(outcome);
        assertEquals("product_price_follow_up", outcome.fastPathId());
        assertTrue(outcome.answer().contains("A$6.99"));
        assertTrue(outcome.answer().contains("GST inclusive"));
    }

    @Test
    void ignoresQuestionsThatAreNotPriceOrStockFollowUps() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        assertNull(answer.tryAnswer("1330是什么商品", Map.of("focus_product_id", "1330"), TENANT, true));
        assertNull(answer.tryAnswer("库存值多少钱", Map.of("focus_product_id", "1330"), TENANT, true));
        assertNull(answer.tryAnswer("1330昨天卖了多少", Map.of("focus_product_id", "1330"), TENANT, true));
        ProductFollowUpAnswer.Outcome withoutFocus = answer.tryAnswer("它比5084贵多少", Map.of(), TENANT, true);
        assertNotNull(withoutFocus);
        assertEquals("product_reference_clarification", withoutFocus.fastPathId());
    }

    @Test
    void numericIdsSkipDatesQuantitiesAndRankings() {
        assertEquals(List.of("1330", "5084"), ProductFollowUpAnswer.numericIds("1330和5084哪个贵"));
        assertEquals(List.of(), ProductFollowUpAnswer.numericIds("2026年12月30日 top 10"));
        assertEquals(List.of(), ProductFollowUpAnswer.numericIds("3件商品"));
    }

    @Test
    void doesNotHijackFilteredProductListsOrMetricQuestions() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        assertNull(answer.tryAnswer("库存低于10的商品有哪些", Map.of("focus_product_id", "1330"), TENANT, true));
        assertNull(answer.tryAnswer("top 3 products by stock", Map.of("focus_product_id", "1330"), TENANT, false));
        assertNull(answer.tryAnswer("How much is this month's profit?",
                Map.of("focus_product_id", "1330"), TENANT, false));
        assertNull(answer.tryAnswer("这个月利润多少钱", Map.of("focus_product_id", "1330"), TENANT, true));
    }

    @Test
    void answersExplicitProductIdWithoutAnyPreviousTurn() {
        ProductFollowUpAnswer answer = new ProductFollowUpAnswer(catalogue());
        ProductFollowUpAnswer.Outcome outcome = answer.tryAnswer(
                "5084还有库存吗", Map.of(), TENANT, true);
        assertNotNull(outcome);
        assertEquals("product_stock_follow_up", outcome.fastPathId());
        assertTrue(outcome.answer().contains("Premium Lager 375mL"));
        ProductFollowUpAnswer.Outcome noFocus = answer.tryAnswer("它多少钱", Map.of(), TENANT, true);
        assertNotNull(noFocus);
        assertEquals("product_reference_clarification", noFocus.fastPathId());
    }
}
