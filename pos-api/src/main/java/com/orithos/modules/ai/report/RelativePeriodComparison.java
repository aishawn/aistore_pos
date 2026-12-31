package com.orithos.modules.ai.report;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves a revenue comparison between two completed relative periods,
 * for example "昨天和大前天营业额对比" or "last week versus the week before last".
 *
 * <p>Only completed single days, whole weeks, whole months and named weekdays of
 * completed weeks are resolved. In-progress periods (today, this week, this
 * month) stay on the existing clarification path: comparing them with a full
 * prior period would silently mix a partial period with a complete one.</p>
 */
public final class RelativePeriodComparison {

    /** One resolved period with inclusive business dates and display labels. */
    public record Period(String label, String englishLabel, LocalDate from, LocalDate to) {
        public Period {
            if (from == null || to == null || to.isBefore(from)) {
                throw new IllegalArgumentException("invalid period range");
            }
        }
    }

    /** Two periods in the order the cashier named them. */
    public record Plan(Period first, Period second) {}

    private static final String WEEKDAY = "[一二三四五六日天]";

    private static final Pattern PERIOD = Pattern.compile(
            "(?i)(?:"
                    + "上上(?:周|星期|个星期|礼拜|个礼拜)" + WEEKDAY
                    + "|上(?:周|星期|个星期|礼拜|个礼拜)" + WEEKDAY
                    + "|上上(?:个月|一个月|月)"
                    + "|上(?:个月|月|一个月)"
                    + "|前一个月|前月|前儿个|前儿"
                    + "|大前(?:天|日)|前天|昨天|昨日|昨儿个|昨儿"
                    + "|上上(?:周|星期|个星期|礼拜|个礼拜)"
                    + "|上(?:周|星期|个星期|礼拜|个礼拜)"
                    + "|the day before yesterday|day before yesterday|three days ago|yesterday"
                    + "|the week before last|week before last|last week"
                    + "|the month before last|month before last|last month"
                    + "|last (?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)"
                    + ")"
    );

    private static final Pattern COMPARISON_MARKER = Pattern.compile(
            "(?is)(?:对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|相比|比(?!如|分|率|较|例)|差多少|差|多多少|少多少|高多少|低多少"
                    + "|versus|\\bvs\\b\\.?|\\bcompare[ds]?\\b|\\bcomparison\\b|\\bdifference\\b)"
    );

    /** In-progress periods are not answerable as a completed-period comparison, but the
     *  sentence still names two periods and must not be split into two separate questions. */
    private static final Pattern IN_PROGRESS_PERIOD = Pattern.compile(
            "(?i)(?:今天|今日|本周|这周|本星期|这个星期|这星期|本月|这个月|这月"
                    + "|\\btoday\\b|\\btonight\\b|\\bthis\\s+week\\b|\\bthis\\s+month\\b)"
    );

    private static final Pattern REVENUE_METRIC = Pattern.compile(
            "(?i)(?:营业额|销售额|流水|收入|营收|\\bsales\\b|\\brevenue\\b|\\btakings\\b|\\bturnover\\b)"
    );

    private static final Pattern UNSUPPORTED_METRIC = Pattern.compile(
            "(?i)(?:销量|件数|数量|\\bunits?\\b|\\bquantity\\b|库存|stock|利润|毛利|profit|margin"
                    + "|客单价|\\baov\\b|平均|average|支付|payment|退款|refund|订单|\\borders?\\b"
                    + "|交易笔数|\\btransactions?\\b|趋势|\\btrend\\b|按天|按日|每天|每日|\\bdaily\\b|by day|breakdown|拆分|明细)"
    );

    private static final String[] WEEKDAY_NAMES = {
            "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"
    };

    private RelativePeriodComparison() {}

    /**
     * @param question raw user question
     * @param today    the store-local date used as the anchor
     */
    public static Optional<Plan> resolve(String question, LocalDate today) {
        if (question == null || question.isBlank() || today == null) {
            return Optional.empty();
        }
        String q = question.trim();
        if (!COMPARISON_MARKER.matcher(q).find()) return Optional.empty();
        if (UNSUPPORTED_METRIC.matcher(q).find()) return Optional.empty();
        if (!REVENUE_METRIC.matcher(q).find()) return Optional.empty();
        if (ReportQuestionSlots.explicitCategoryHint(q) != null) return Optional.empty();
        Matcher matcher = PERIOD.matcher(q);
        List<Period> periods = new ArrayList<>();
        while (matcher.find()) {
            Period resolved = resolveToken(matcher.group(), today);
            if (resolved == null) return Optional.empty();
            periods.add(resolved);
        }
        if (periods.size() != 2) return Optional.empty();
        Period first = periods.get(0);
        Period second = periods.get(1);
        if (first.from().equals(second.from()) && first.to().equals(second.to())) {
            return Optional.empty();
        }
        return Optional.of(new Plan(first, second));
    }

    public static boolean supports(String question, LocalDate today) {
        return resolve(question, today).isPresent();
    }

    /**
     * True when the wording is a comparison between two named periods, whether or not the
     * metric/period combination can be answered. Multi-question decomposition must leave
     * these sentences intact so the comparison guard can answer or clarify them as a whole;
     * splitting them into one question per period otherwise bypasses that guard.
     */
    public static boolean looksLikePeriodComparison(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.trim();
        if (!COMPARISON_MARKER.matcher(q).find()) {
            return false;
        }
        return countMatches(PERIOD, q) + countMatches(IN_PROGRESS_PERIOD, q) >= 2;
    }

    private static int countMatches(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Period resolveToken(String rawToken, LocalDate today) {
        String token = rawToken.toLowerCase(Locale.ROOT).trim();
        // Chinese named weekday of a completed week, e.g. 上周一 / 上上周日.
        if (token.matches("(?:上上|上)(?:周|星期|个星期|礼拜|个礼拜).")) {
            int weekOffset = token.startsWith("上上") ? 2 : 1;
            char day = token.charAt(token.length() - 1);
            int dow = weekdayNumber(day);
            if (dow <= 0) return null;
            LocalDate monday = today.minusWeeks(weekOffset).with(DayOfWeek.MONDAY);
            LocalDate date = monday.plusDays(dow - 1L);
            String prefix = weekOffset == 2 ? "上上周" : "上周";
            String english = weekOffset == 2
                    ? capitalized(WEEKDAY_NAMES[dow - 1]) + " of the week before last"
                    : "last " + capitalized(WEEKDAY_NAMES[dow - 1]);
            return new Period(prefix + day, english, date, date);
        }
        switch (token) {
            case "大前天", "大前日", "three days ago" -> {
                LocalDate d = today.minusDays(3);
                return new Period("大前天", "three days ago", d, d);
            }
            case "前天", "前儿", "前儿个", "the day before yesterday", "day before yesterday" -> {
                LocalDate d = today.minusDays(2);
                return new Period("前天", "the day before yesterday", d, d);
            }
            case "昨天", "昨日", "昨儿", "昨儿个", "yesterday" -> {
                LocalDate d = today.minusDays(1);
                return new Period("昨天", "yesterday", d, d);
            }
            case "上上周", "上上星期", "上上个星期", "上上礼拜", "上上个礼拜",
                    "the week before last", "week before last" -> {
                LocalDate monday = today.minusWeeks(2).with(DayOfWeek.MONDAY);
                return new Period("上上周", "the week before last", monday, monday.plusDays(6));
            }
            case "上周", "上星期", "上个星期", "上礼拜", "上个礼拜", "last week" -> {
                LocalDate monday = today.minusWeeks(1).with(DayOfWeek.MONDAY);
                return new Period("上周", "last week", monday, monday.plusDays(6));
            }
            case "上个月", "上月", "上一个月", "前一个月", "前月", "last month" -> {
                YearMonth month = YearMonth.from(today).minusMonths(1);
                return new Period("上个月", "last month", month.atDay(1), month.atEndOfMonth());
            }
            case "上上个月", "上上月", "上上一个月", "the month before last", "month before last" -> {
                YearMonth month = YearMonth.from(today).minusMonths(2);
                return new Period("上上个月", "the month before last", month.atDay(1), month.atEndOfMonth());
            }
            default -> {
                // fall through to English weekday handling below
            }
        }
        if (token.startsWith("last ")) {
            String name = token.substring("last ".length()).trim();
            for (int i = 0; i < WEEKDAY_NAMES.length; i++) {
                if (WEEKDAY_NAMES[i].equals(name)) {
                    LocalDate date = today.minusWeeks(1).with(DayOfWeek.MONDAY).plusDays(i);
                    String chineseDay = new String[]{"一", "二", "三", "四", "五", "六", "日"}[i];
                    return new Period("上周" + chineseDay, "last " + capitalized(name), date, date);
                }
            }
        }
        return null;
    }

    private static int weekdayNumber(char day) {
        return switch (day) {
            case '一' -> 1;
            case '二' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '日', '天' -> 7;
            default -> -1;
        };
    }

    private static String capitalized(String value) {
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }
}
