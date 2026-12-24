package com.orithos.modules.ai.report;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Guards against ranking / dead-stock wording falling back to unsupported {@code report_adhoc}.
 */
class ReportRoutingCoverageTest {

    @ParameterizedTest
    @MethodSource("topProductPhrases")
    void productRankingsUseNativeTemplate(String question) {
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
        assertEquals("report_top_product", ReportAdhocRouter.maybeOverride(question, "unknown"), question);
    }

    @ParameterizedTest
    @MethodSource("deadStockPhrases")
    void colloquialDeadStockUsesTemplate(String question) {
        assertFalse(ReportAdhocRouter.shouldUseNl2Sql(question), question);
        assertEquals("report_dead_stock", ReportAdhocRouter.maybeOverride(question, "unknown"), question);
    }

    static Stream<Arguments> topProductPhrases() {
        return Stream.of(
                Arguments.of("今天哪个货卖得最好"),
                Arguments.of("昨天卖得最好的商品是什么"),
                Arguments.of("列出今天售卖的top5"),
                Arguments.of("Top 10 products yesterday"),
                Arguments.of("今天热销前5"),
                Arguments.of("本周畅销商品排行"),
                Arguments.of("Which products sold most this week?"),
                Arguments.of("What were the top 5 sellers yesterday?"),
                Arguments.of("best sellers today"),
                Arguments.of("昨天啤酒卖得最好")
        );
    }

    static Stream<Arguments> deadStockPhrases() {
        return Stream.of(
                Arguments.of("最近哪款酒滞销了"),
                Arguments.of("哪些啤酒卖不动"),
                Arguments.of("慢销商品有哪些"),
                Arguments.of("有哪些滞销商品？"),
                Arguments.of("which wines are slow moving")
        );
    }
}