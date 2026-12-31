package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelativePeriodComparisonTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);

    @Test
    void resolvesChineseSingleDayAndWeekComparisons() {
        var day = RelativePeriodComparison.resolve("昨天和大前天营业额对比", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 29), day.first().from());
        assertEquals(LocalDate.of(2026, 12, 29), day.first().to());
        assertEquals("昨天", day.first().label());
        assertEquals(LocalDate.of(2026, 12, 27), day.second().from());
        assertEquals("大前天", day.second().label());

        var days = RelativePeriodComparison.resolve("比较一下昨天和前天的营业额", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 29), days.first().from());
        assertEquals(LocalDate.of(2026, 12, 28), days.second().from());
        assertEquals("前天", days.second().label());

        // A bare 「比怎么样」 comparison has no 对比/比较 keyword but is still the
        // same two-period revenue question and must not fall through to the LLM.
        var colloquial = RelativePeriodComparison.resolve("昨天营业额和前天比怎么样？", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 29), colloquial.first().from());
        assertEquals(LocalDate.of(2026, 12, 28), colloquial.second().from());

        var week = RelativePeriodComparison.resolve("上周和上上周营业额对比", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 21), week.first().from());
        assertEquals(LocalDate.of(2026, 12, 27), week.first().to());
        assertEquals("上周", week.first().label());
        assertEquals(LocalDate.of(2026, 12, 14), week.second().from());
        assertEquals(LocalDate.of(2026, 12, 20), week.second().to());
        assertEquals("上上周", week.second().label());
    }

    @Test
    void resolvesNamedWeekdaysAndWholeMonths() {
        var weekdays = RelativePeriodComparison.resolve("上周一和上周二的营业额差多少", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 21), weekdays.first().from());
        assertEquals("上周一", weekdays.first().label());
        assertEquals(LocalDate.of(2026, 12, 22), weekdays.second().from());
        assertEquals("上周二", weekdays.second().label());

        var months = RelativePeriodComparison.resolve("上个月和上上个月营业额对比", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 11, 1), months.first().from());
        assertEquals(LocalDate.of(2026, 11, 30), months.first().to());
        assertEquals("上个月", months.first().label());
        assertEquals(LocalDate.of(2026, 10, 1), months.second().from());
        assertEquals(LocalDate.of(2026, 10, 31), months.second().to());
        assertEquals("上上个月", months.second().label());
    }

    @Test
    void resolvesEnglishRelativeComparisons() {
        var days = RelativePeriodComparison.resolve(
                "Compare sales yesterday with the day before yesterday", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 29), days.first().from());
        assertEquals("yesterday", days.first().englishLabel());
        assertEquals(LocalDate.of(2026, 12, 28), days.second().from());
        assertEquals("the day before yesterday", days.second().englishLabel());

        var week = RelativePeriodComparison.resolve(
                "Compare revenue last week versus the week before last", TODAY).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 21), week.first().from());
        assertEquals(LocalDate.of(2026, 12, 27), week.first().to());
        assertEquals("last week", week.first().englishLabel());
        assertEquals(LocalDate.of(2026, 12, 14), week.second().from());
        assertEquals("the week before last", week.second().englishLabel());
    }

    @Test
    void rejectsInProgressMixedOrUnscopedComparisons() {
        assertFalse(RelativePeriodComparison.supports("本周和上周营业额对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("今天和昨天营业额对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("Compare sales last week with this week", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天和前天销量对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天和前天毛利对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天啤酒和前天营业额对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天营业额是多少", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天、前天和大前天营业额对比", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天和前天营业额对比，按天拆分", TODAY));
        assertFalse(RelativePeriodComparison.supports("昨天卖的比较好的是？", TODAY));
        assertTrue(RelativePeriodComparison.supports("昨天和前天的营业额差多少", TODAY));
    }

    @Test
    void identifiesPeriodComparisonsThatMustNotBeSplitIntoOneQuestionPerPeriod() {
        assertTrue(RelativePeriodComparison.looksLikePeriodComparison("昨天和大前天营业额对比"));
        assertTrue(RelativePeriodComparison.looksLikePeriodComparison("昨天和前天销量对比"));
        assertTrue(RelativePeriodComparison.looksLikePeriodComparison("本周和上周营业额对比"));
        assertTrue(RelativePeriodComparison.looksLikePeriodComparison(
                "Compare revenue yesterday with the day before yesterday"));
        assertFalse(RelativePeriodComparison.looksLikePeriodComparison("昨天营业额多少"));
        assertFalse(RelativePeriodComparison.looksLikePeriodComparison("昨天和前天的营业额分别是多少"));
        assertFalse(RelativePeriodComparison.looksLikePeriodComparison("昨天卖的比较好的是？"));
    }
}
