package com.orithos.modules.ai.report;

import com.orithos.common.AustraliaTime;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportPeriodResolverTest {

    private final ReportPeriodResolver resolver = new ReportPeriodResolver();

    @Test
    void lastFridayIsSingleFridayBeforeToday() {
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "上周五啤酒类卖了多少");
        assertEquals(DayOfWeek.FRIDAY, w.from().getDayOfWeek());
        assertEquals(1, w.days());
        assertEquals(w.from().plusDays(1), w.toExclusive());
        assertTrue(w.from().toLocalDate().isBefore(AustraliaTime.today()));
    }

    @Test
    void lastFridayEnglish() {
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "beer sales last friday");
        assertEquals(DayOfWeek.FRIDAY, w.from().getDayOfWeek());
        assertEquals(1, w.days());
    }

    @Test
    void lastFridayWinsOverLastWeekSubstring() {
        ReportPeriodResolver.Window lastWeek = resolver.resolve(Map.of(), "上周销售额");
        ReportPeriodResolver.Window lastFriday = resolver.resolve(Map.of(), "上周五");
        assertEquals(7, lastWeek.days());
        assertEquals(1, lastFriday.days());
        assertEquals(DayOfWeek.FRIDAY, lastFriday.from().getDayOfWeek());
    }

    @Test
    void lastSaturdayIsASingleDayBeforeLastWeekSubstring() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T02:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixedResolver = new ReportPeriodResolver(clock);
        ReportPeriodResolver.Window chinese = fixedResolver.resolve(Map.of(), "上周六的营业额是多少？");
        ReportPeriodResolver.Window english = fixedResolver.resolve(Map.of(), "sales last saturday");
        for (ReportPeriodResolver.Window window : List.of(chinese, english)) {
            assertEquals(LocalDate.of(2026, 12, 19), window.from().toLocalDate());
            assertEquals(LocalDate.of(2026, 12, 20), window.toExclusive().toLocalDate());
            assertEquals(1, window.days());
        }
    }

    @Test
    void explicitDateRangeWithoutChinesePrefixDoesNotCollapseToFirstDate() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T02:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixedResolver = new ReportPeriodResolver(clock);
        ReportPeriodResolver.Window chinese = fixedResolver.resolve(Map.of(), "2026-12-01 到 2026-12-07 的营业额是多少？");
        assertEquals(LocalDate.of(2026, 12, 1), chinese.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 8), chinese.toExclusive().toLocalDate());
        assertEquals(7, chinese.days());
        ReportPeriodResolver.Window english = fixedResolver.resolve(Map.of(), "sales 2026-12-01 to 2026-12-07");
        assertEquals(chinese.from(), english.from());
        assertEquals(chinese.toExclusive(), english.toExclusive());
    }

    @Test
    void weekendSalesUseTheMostRecentCompleteSaturdayAndSundayInStoreTimezone() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-24T02:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixedResolver = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window english = fixedResolver.resolve(Map.of(), "How did we trade over the weekend?");
        ReportPeriodResolver.Window chinese = fixedResolver.resolve(Map.of(), "上周末营业额多少？");

        assertEquals(LocalDate.of(2026, 11, 21), english.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 11, 23), english.toExclusive().toLocalDate());
        assertEquals(2, english.days());
        assertEquals(english, chinese);

        Clock sundayClock = Clock.fixed(Instant.parse("2026-10-25T02:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver.Window sunday = new ReportPeriodResolver(sundayClock)
                .resolve(Map.of(), "Weekend sales");
        assertEquals(LocalDate.of(2026, 10, 17), sunday.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 19), sunday.toExclusive().toLocalDate());
    }

    @Test
    void todayInQuestionBeatsWrongSlotDates() {
        ReportPeriodResolver.Window w = resolver.resolve(
                Map.of("from", "2020-01-01", "to", "2020-01-01", "days", "8"), "今天销量");
        assertEquals(AustraliaTime.today(), w.from().toLocalDate());
        assertEquals(AustraliaTime.today().plusDays(1), w.toExclusive().toLocalDate());
        assertEquals(1, w.days());
    }

    @Test
    void relativeTodayUsesTheBoundStoresTimezoneAtMidnight() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-13T13:15:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver boundaryResolver = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window melbourne = boundaryResolver.resolve(
                Map.of(), "today's sales", 1, ZoneId.of("Australia/Melbourne"));
        ReportPeriodResolver.Window sydney = boundaryResolver.resolve(
                Map.of(), "today's sales", 1, ZoneId.of("Australia/Sydney"));

        assertEquals(LocalDate.of(2026, 10, 14), melbourne.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 14), sydney.from().toLocalDate());
    }

    @Test
    void dayMonthQuestionUsesCurrentYearInsteadOfWrongModelYear() {
        LocalDate expected = LocalDate.of(AustraliaTime.today().getYear(), 10, 14);
        ReportPeriodResolver.Window w = resolver.resolve(
                Map.of("from", "2023-10-14", "to", "2023-10-14"), "14,oct sales");
        assertEquals(expected, w.from().toLocalDate());
        assertEquals(expected.plusDays(1), w.toExclusive().toLocalDate());
        assertEquals(1, w.days());
    }

    @Test
    void monthDayAndExplicitYearAreReadFromQuestion() {
        ReportPeriodResolver.Window currentYear = resolver.resolve(Map.of(), "sales on Oct 14");
        assertEquals(LocalDate.of(AustraliaTime.today().getYear(), 10, 14), currentYear.from().toLocalDate());

        ReportPeriodResolver.Window explicitYear = resolver.resolve(Map.of(), "sales on 14 October 2024");
        assertEquals(LocalDate.of(2024, 10, 14), explicitYear.from().toLocalDate());

        for (String question : List.of(
                "How much did we sell on 16 Oct 2026?",
                "How much did the store sell on 16 October 2026?",
                "What did we sell on 16 October 2026?")) {
            ReportPeriodResolver.Window soldOnDate = resolver.resolve(Map.of(), question);
            assertEquals(LocalDate.of(2026, 10, 16), soldOnDate.from().toLocalDate(), question);
            assertEquals(LocalDate.of(2026, 10, 17), soldOnDate.toExclusive().toLocalDate(), question);
            assertEquals(1, soldOnDate.days(), question);
        }

        ReportPeriodResolver.Window chineseCurrentYear = resolver.resolve(
                Map.of("from", "2020-01-01", "to", "2020-01-01"), "10月14日销售额");
        assertEquals(LocalDate.of(AustraliaTime.today().getYear(), 10, 14), chineseCurrentYear.from().toLocalDate());

        ReportPeriodResolver.Window chineseExplicitYear = resolver.resolve(Map.of(), "查询2025年10月14号销售额");
        assertEquals(LocalDate.of(2025, 10, 14), chineseExplicitYear.from().toLocalDate());
    }

    @Test
    void lowerCaseAndFullMonthNamesAreCaseInsensitive() {
        int year = AustraliaTime.today().getYear();
        assertEquals(LocalDate.of(year, 10, 14),
                resolver.resolve(Map.of(), "sales on 14,oct").from().toLocalDate());
        assertEquals(LocalDate.of(year, 10, 14),
                resolver.resolve(Map.of(), "sales on 14 OCTOBER").from().toLocalDate());
    }

    @Test
    void invalidNamedDateFallsBackToSlotsInsteadOfThrowing() {
        ReportPeriodResolver.Window w = resolver.resolve(
                Map.of("from", "2026-10-14", "to", "2026-10-14"), "sales on 31 february");
        assertEquals(LocalDate.of(2026, 10, 14), w.from().toLocalDate());
    }

    @Test
    void lowerCaseEnglishMonthAbbreviationsResolveToTheCurrentYear() {
        int year = AustraliaTime.today().getYear();
        for (Month month : Month.values()) {
            String abbreviation = month.name().substring(0, 3).toLowerCase(Locale.ROOT);
            ReportPeriodResolver.Window window = resolver.resolve(Map.of(), "14," + abbreviation + " sales");
            assertEquals(LocalDate.of(year, month, 14), window.from().toLocalDate(), abbreviation);
        }
    }

    @Test
    void australianNumericDateIsDayFirstAndOverridesModelSlots() {
        ReportPeriodResolver.Window w = resolver.resolve(
                Map.of("from", "2023-10-14", "to", "2023-10-14"), "sales on 14/10/2025");
        assertEquals(LocalDate.of(2025, 10, 14), w.from().toLocalDate());
    }

    @Test
    void datedSalesParaphrasesResolveToTheSameSingleBusinessDay() {
        ReportPeriodResolver fixedResolver = new ReportPeriodResolver(
                Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC));
        LocalDate expected = LocalDate.of(2026, 10, 16);
        for (String question : List.of(
                "16 Oct 2026 sales",
                "How much did we take on 16 Oct 2026?",
                "What did we take on 16 October 2026?",
                "What did we make on 16 October 2026?",
                "How were sales on 16 October 2026?",
                "16/10/2026 revenue",
                "What were our takings on 16/10/2026?",
                "收入多少：2026年10月16日",
                "10月16日营业额")) {
            ReportPeriodResolver.Window window = fixedResolver.resolve(
                    Map.of("from", "2020-01-01", "to", "2020-01-02"), question);
            assertEquals(expected, window.from().toLocalDate(), question);
            assertEquals(expected.plusDays(1), window.toExclusive().toLocalDate(), question);
            assertEquals(1, window.days(), question);
        }

        LocalDate currentYearDate = LocalDate.of(2026, 10, 16);
        ReportPeriodResolver.Window implicitYear = fixedResolver.resolve(Map.of(), "10月16日卖了多少钱");
        assertEquals(currentYearDate, implicitYear.from().toLocalDate());
        assertEquals(currentYearDate.plusDays(1), implicitYear.toExclusive().toLocalDate());
    }

    @Test
    void deadStockDefaultCanUseTrailingThirtyBusinessDays() {
        LocalDate today = AustraliaTime.today();
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "dead stock", 30);
        assertEquals(today.minusDays(29), w.from().toLocalDate());
        assertEquals(today.plusDays(1), w.toExclusive().toLocalDate());
        assertEquals(30, w.days());
    }

    @Test
    void lastNdaysWindowContainsExactlyTheRequestedNumberOfBusinessDays() {
        LocalDate today = AustraliaTime.today();
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "sales last 7 days");
        assertEquals(today.minusDays(6), w.from().toLocalDate());
        assertEquals(today.plusDays(1), w.toExclusive().toLocalDate());
        assertEquals(7, w.days());
    }

    @Test
    void supportsPastAndRecentEnglishAliases() {
        LocalDate today = AustraliaTime.today();
        for (String question : List.of("sales past 7 days", "sales previous 7 days", "最近7天销售额", "过去 7 天销量")) {
            ReportPeriodResolver.Window w = resolver.resolve(Map.of(), question);
            assertEquals(today.minusDays(6), w.from().toLocalDate(), question);
            assertEquals(today.plusDays(1), w.toExclusive().toLocalDate(), question);
            assertEquals(7, w.days(), question);
        }
    }

    @Test
    void supportsDayBeforeYesterdayAliases() {
        LocalDate date = AustraliaTime.today().minusDays(2);
        for (String question : List.of("前天销售额", "day before yesterday sales")) {
            ReportPeriodResolver.Window w = resolver.resolve(Map.of(), question);
            assertEquals(date, w.from().toLocalDate(), question);
            assertEquals(date.plusDays(1), w.toExclusive().toLocalDate(), question);
        }
    }

    @Test
    void supportsExplicitDateRanges() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T02:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixedResolver = new ReportPeriodResolver(clock);
        ReportPeriodResolver.Window english = fixedResolver.resolve(Map.of(), "sales from 14 Oct 2026 to 16 Oct 2026");
        assertEquals(LocalDate.of(2026, 10, 14), english.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 17), english.toExclusive().toLocalDate());
        assertEquals(3, english.days());

        ReportPeriodResolver.Window numeric = fixedResolver.resolve(Map.of(), "销售额从 14/10/2026 到 16/10/2026");
        assertEquals(LocalDate.of(2026, 10, 14), numeric.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 17), numeric.toExclusive().toLocalDate());

        ReportPeriodResolver.Window monthDay = fixedResolver.resolve(Map.of(), "sales from Oct 14 to Oct 16");
        assertEquals(LocalDate.of(2026, 10, 14), monthDay.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 17), monthDay.toExclusive().toLocalDate());

        ReportPeriodResolver.Window chinese = fixedResolver.resolve(Map.of(), "销售额从10月14日到10月16日");
        assertEquals(LocalDate.of(2026, 10, 14), chinese.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 10, 17), chinese.toExclusive().toLocalDate());
    }

    @Test
    void zuoriIsYesterday() {
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "昨日销量");
        assertEquals(AustraliaTime.today().minusDays(1), w.from().toLocalDate());
        assertEquals(AustraliaTime.today(), w.toExclusive().toLocalDate());
    }

    @Test
    void shangYiGeYueIsLastMonth() {
        LocalDate today = AustraliaTime.today();
        LocalDate first = today.minusMonths(1).withDayOfMonth(1);
        ReportPeriodResolver.Window w = resolver.resolve(Map.of(), "上一个月的销量");
        assertEquals(first, w.from().toLocalDate());
        assertEquals(first.plusMonths(1), w.toExclusive().toLocalDate());
    }

    @Test
    void shangYueAndPreviousMonthAliases() {
        LocalDate first = AustraliaTime.today().minusMonths(1).withDayOfMonth(1);
        for (String q : List.of("上月销售额", "前一个月销量", "previous month sales")) {
            ReportPeriodResolver.Window w = resolver.resolve(Map.of(), q);
            assertEquals(first, w.from().toLocalDate(), q);
            assertEquals(first.plusMonths(1), w.toExclusive().toLocalDate(), q);
        }
    }

    @Test
    void colloquialAndWordNumberPeriodsResolveInStoreTimezone() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        for (String phrase : List.of("昨晚营业额", "昨日销量", "昨儿营业额", "昨儿个销量")) {
            ReportPeriodResolver.Window w = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 24), w.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 12, 25), w.toExclusive().toLocalDate(), phrase);
        }
        for (String phrase : List.of("前儿营业额", "前儿个销量")) {
            ReportPeriodResolver.Window w = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 23), w.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 12, 24), w.toExclusive().toLocalDate(), phrase);
        }
        ReportPeriodResolver.Window bigBefore = fixed.resolve(Map.of(), "大前天营业额");
        assertEquals(LocalDate.of(2026, 12, 22), bigBefore.from().toLocalDate());
        assertEquals(1, bigBefore.days());

        for (String phrase : List.of("过去三天营业额", "past three days sales")) {
            ReportPeriodResolver.Window w = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 23), w.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 12, 26), w.toExclusive().toLocalDate(), phrase);
            assertEquals(3, w.days(), phrase);
        }
        for (String phrase : List.of("这个月营业额", "上星期营业额", "最近一周哪款啤酒最畅销",
                "Top 5 products in the last seven days")) {
            ReportPeriodResolver.Window w = fixed.resolve(Map.of(), phrase);
            LocalDate from = switch (phrase) {
                case "这个月营业额" -> LocalDate.of(2026, 12, 1);
                case "上星期营业额" -> LocalDate.of(2026, 12, 14);
                default -> LocalDate.of(2026, 12, 19);
            };
            assertEquals(from, w.from().toLocalDate(), phrase);
            LocalDate expectedTo = phrase.equals("上星期营业额")
                    ? LocalDate.of(2026, 12, 21) : LocalDate.of(2026, 12, 26);
            assertEquals(expectedTo, w.toExclusive().toLocalDate(), phrase);
        }
        for (String phrase : List.of("上周末营业额多少？", "上周末最畅销的商品是什么？")) {
            ReportPeriodResolver.Window w = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 19), w.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 12, 21), w.toExclusive().toLocalDate(), phrase);
        }
    }

    @Test
    void alternativeCurrentMonthAliasesUseMonthToDateAndIgnoreAModelSingleDay() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);
        Map<String, String> wrongSingleDay = Map.of("from", "2026-12-25", "to", "2026-12-25", "days", "1");

        for (String phrase : List.of(
                "这一个月哪一款卖得最好", "这一个月营业额多少", "这个月份客单价多少",
                "本月份销量", "当月销售额", "当前月库存销量", "this month's revenue",
                "current month sales", "sales month to date", "month-to-date sales", "MTD sales")) {
            ReportPeriodResolver.Window window = fixed.resolve(wrongSingleDay, phrase);
            assertEquals(LocalDate.of(2026, 12, 1), window.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 12, 26), window.toExclusive().toLocalDate(), phrase);
        }
    }

    @Test
    void namedChineseMonthsResolveWholeCalendarMonthsWithOptionalYear() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        for (String phrase : List.of(
                "12月哪一款卖得最好", "12月份营业额多少", "十二月销量怎么样", "十二月份客单价多少",
                "2026年12月哪一款卖得最好", "2026年度十二月份销量", "今年十二月客单价",
                "二〇二六年十二月哪一款卖得最好")) {
            ReportPeriodResolver.Window window = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 1), window.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2027, 1, 1), window.toExclusive().toLocalDate(), phrase);
            assertEquals(31, window.days(), phrase);
        }

        ReportPeriodResolver.Window previousMonth = fixed.resolve(Map.of(), "11月哪一款卖得最好");
        assertEquals(LocalDate.of(2026, 11, 1), previousMonth.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 1), previousMonth.toExclusive().toLocalDate());

        ReportPeriodResolver.Window earlierThisYear = fixed.resolve(Map.of(), "1月营业额");
        assertEquals(LocalDate.of(2026, 1, 1), earlierThisYear.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 2, 1), earlierThisYear.toExclusive().toLocalDate());
    }

    @Test
    void namedMonthYearPrefixesUseTheExplicitOrRelativeYearInsteadOfTheLatestMonth() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        for (String phrase : List.of("去年12月哪款卖得最好", "去年十二月份销量", "2025年12月客单价",
                "上一年十二月销量")) {
            ReportPeriodResolver.Window window = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2025, 12, 1), window.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 1, 1), window.toExclusive().toLocalDate(), phrase);
        }
        ReportPeriodResolver.Window twoYearsAgo = fixed.resolve(Map.of(), "前年12月营业额");
        assertEquals(LocalDate.of(2024, 12, 1), twoYearsAgo.from().toLocalDate());
        ReportPeriodResolver.Window nextYear = fixed.resolve(Map.of(), "明年1月份销量");
        assertEquals(LocalDate.of(2027, 1, 1), nextYear.from().toLocalDate());
        assertEquals(LocalDate.of(2027, 2, 1), nextYear.toExclusive().toLocalDate());
        ReportPeriodResolver.Window twoMonthsBack = fixed.resolve(Map.of(), "上上个月营业额");
        assertEquals(LocalDate.of(2026, 10, 1), twoMonthsBack.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 11, 1), twoMonthsBack.toExclusive().toLocalDate());
    }

    @Test
    void namedEnglishMonthsSupportAbbreviationsYearsAndRelativeMonthWords() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        for (String phrase : List.of("December sales", "sales in December",
                "Which product sold best in December?", "this December's revenue", "December 2026 revenue")) {
            ReportPeriodResolver.Window window = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2026, 12, 1), window.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2027, 1, 1), window.toExclusive().toLocalDate(), phrase);
        }
        for (String phrase : List.of("last December's sales", "previous December sales",
                "December 2025 sales", "December of 2025 sales", "Dec 2025 revenue")) {
            ReportPeriodResolver.Window window = fixed.resolve(Map.of(), phrase);
            assertEquals(LocalDate.of(2025, 12, 1), window.from().toLocalDate(), phrase);
            assertEquals(LocalDate.of(2026, 1, 1), window.toExclusive().toLocalDate(), phrase);
        }
        ReportPeriodResolver.Window september = fixed.resolve(Map.of(), "Sept 2025 sales");
        assertEquals(LocalDate.of(2025, 9, 1), september.from().toLocalDate());
        assertEquals(LocalDate.of(2025, 10, 1), september.toExclusive().toLocalDate());
        ReportPeriodResolver.Window nextDecember = fixed.resolve(Map.of(), "next December sales");
        assertEquals(LocalDate.of(2027, 12, 1), nextDecember.from().toLocalDate());

        ReportPeriodResolver.Window ordinaryMay = fixed.resolve(Map.of(), "May sales");
        assertEquals(LocalDate.of(2026, 5, 1), ordinaryMay.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 6, 1), ordinaryMay.toExclusive().toLocalDate());
    }

    @Test
    void bareMayAsAModalVerbAndDurationMonthsAreNotMistakenForACalendarMonth() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);
        LocalDate today = LocalDate.of(2026, 12, 25);

        for (String phrase : List.of("How may sales improve?", "May I see the sales?", "一个月销量", "12个月销量")) {
            ReportPeriodResolver.Window window = fixed.resolve(Map.of(), phrase);
            assertEquals(today, window.from().toLocalDate(), phrase);
            assertEquals(today.plusDays(1), window.toExclusive().toLocalDate(), phrase);
        }
    }

    @Test
    void rollingMonthsUseATrailingWindowInsteadOfANamedMonth() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window oneMonth = fixed.resolve(Map.of(), "过去一个月销量");
        assertEquals(LocalDate.of(2026, 11, 26), oneMonth.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 26), oneMonth.toExclusive().toLocalDate());
        assertEquals(30, oneMonth.days());

        ReportPeriodResolver.Window twoMonths = fixed.resolve(Map.of(), "past two months sales");
        assertEquals(LocalDate.of(2026, 10, 26), twoMonths.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 26), twoMonths.toExclusive().toLocalDate());

        ReportPeriodResolver.Window twelveMonths = fixed.resolve(Map.of(), "最近12个月销量");
        assertEquals(LocalDate.of(2025, 12, 26), twelveMonths.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 26), twelveMonths.toExclusive().toLocalDate());
    }

    @Test
    void unqualifiedNamedMonthsNeverPointIntoTheFuture() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-14T16:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window december = fixed.resolve(Map.of(), "12月哪一款卖得最好");
        assertEquals(LocalDate.of(2025, 12, 1), december.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 1, 1), december.toExclusive().toLocalDate());
        ReportPeriodResolver.Window january = fixed.resolve(Map.of(), "1月营业额");
        assertEquals(LocalDate.of(2026, 1, 1), january.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 2, 1), january.toExclusive().toLocalDate());

        ReportPeriodResolver.Window englishDecember = fixed.resolve(Map.of(), "December sales");
        assertEquals(LocalDate.of(2025, 12, 1), englishDecember.from().toLocalDate());
        ReportPeriodResolver.Window thisDecember = fixed.resolve(Map.of(), "this December sales");
        assertEquals(LocalDate.of(2026, 12, 1), thisDecember.from().toLocalDate());
        ReportPeriodResolver.Window nextDecember = fixed.resolve(Map.of(), "next December sales");
        assertEquals(LocalDate.of(2026, 12, 1), nextDecember.from().toLocalDate());
    }

    @Test
    void namedWeekdaysWithLastWeekPrefixStayInThePreviousIsoWeek() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-30T03:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window lastTuesday = fixed.resolve(Map.of(), "上周二卖得怎么样");
        assertEquals(LocalDate.of(2026, 12, 22), lastTuesday.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 23), lastTuesday.toExclusive().toLocalDate());

        ReportPeriodResolver.Window mondayBefore = fixed.resolve(Map.of(), "上上周一呢");
        assertEquals(LocalDate.of(2026, 12, 14), mondayBefore.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 15), mondayBefore.toExclusive().toLocalDate());

        ReportPeriodResolver.Window sunday = fixed.resolve(Map.of(), "上周日卖了多少件");
        assertEquals(LocalDate.of(2026, 12, 27), sunday.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 28), sunday.toExclusive().toLocalDate());
    }

    @Test
    void namedWeekdayToTodayIsARangeAndNotASingleDay() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-30T03:00:00Z"), ZoneOffset.UTC);
        ReportPeriodResolver fixed = new ReportPeriodResolver(clock);

        ReportPeriodResolver.Window chinese = fixed.resolve(Map.of(), "上周二到今天卖了多少？");
        assertEquals(LocalDate.of(2026, 12, 22), chinese.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 31), chinese.toExclusive().toLocalDate());
        assertEquals(9, chinese.days());

        ReportPeriodResolver.Window english = fixed.resolve(Map.of(), "sales from last Tuesday through today");
        assertEquals(LocalDate.of(2026, 12, 22), english.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 31), english.toExclusive().toLocalDate());

        ReportPeriodResolver.Window yesterday = fixed.resolve(Map.of(), "上周二到昨天营业额");
        assertEquals(LocalDate.of(2026, 12, 22), yesterday.from().toLocalDate());
        assertEquals(LocalDate.of(2026, 12, 30), yesterday.toExclusive().toLocalDate());
        assertEquals(8, yesterday.days());
    }
}
