package com.orithos.modules.ai.report;

import com.orithos.common.AustraliaTime;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves report from/to from slots or relative phrases in the question.
 * Missing range defaults to today (start inclusive, next midnight exclusive).
 */
@Component
public class ReportPeriodResolver {

    public record Window(LocalDateTime from, LocalDateTime toExclusive, int days) {}

    private final Clock clock;

    public ReportPeriodResolver() {
        this(Clock.systemUTC());
    }

    ReportPeriodResolver(Clock clock) {
        this.clock = clock;
    }

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter MONTH_ABBR = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("MMM")
            .toFormatter(Locale.ENGLISH);
    private static final Pattern DAY_MONTH = Pattern.compile(
            "(?i)\\b(\\d{1,2})(?:st|nd|rd|th)?[\\s,./-]+"
                    + "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
                    + "jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "(?:[\\s,./-]+(\\d{4}))?\\b");
    private static final Pattern MONTH_DAY = Pattern.compile(
            "(?i)\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
                    + "jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "[\\s,./-]+(\\d{1,2})(?:st|nd|rd|th)?(?:[\\s,./-]+(\\d{4}))?\\b");
    private static final Pattern ENGLISH_RANGE = Pattern.compile(
            "(?i)(?:\\bfrom\\s+)?(\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}/\\d{1,2}/\\d{4}|\\d{1,2}(?:st|nd|rd|th)?[\\s,.-]+[a-z]+(?:[\\s,.-]+\\d{4})?)"
                    + "\\s+to\\s+(\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}/\\d{1,2}/\\d{4}|\\d{1,2}(?:st|nd|rd|th)?[\\s,.-]+[a-z]+(?:[\\s,.-]+\\d{4})?)\\b");
    private static final Pattern CHINESE_RANGE = Pattern.compile(
            "(?i)(?:从|自)?\\s*(\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}/\\d{1,2}/\\d{4})\\s*(?:到|至)\\s*(\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}/\\d{1,2}/\\d{4})");
    private static final Pattern ENGLISH_MONTH_DAY_RANGE = Pattern.compile(
            "(?i)(?:\\bfrom\\s+)?([a-z]+[\\s,.-]+\\d{1,2}(?:st|nd|rd|th)?(?:[\\s,.-]+\\d{4})?)"
                    + "\\s+to\\s+([a-z]+[\\s,.-]+\\d{1,2}(?:st|nd|rd|th)?(?:[\\s,.-]+\\d{4})?)\\b");
    private static final Pattern CHINESE_MONTH_DAY_RANGE = Pattern.compile(
            "(?:从|自)?\\s*(?:(\\d{4})年)?(\\d{1,2})月(\\d{1,2})日\\s*(?:到|至)\\s*(?:(\\d{4})年)?(\\d{1,2})月(\\d{1,2})日");
    private static final Pattern CHINESE_SINGLE_DATE = Pattern.compile(
            "(?:(\\d{4})年)?(\\d{1,2})月(\\d{1,2})[日号]?");
    private static final Pattern ROLLING_PERIOD = Pattern.compile(
            "(?:近|最近|过去)\\s*(\\d+|[〇零一二两三四五六七八九十]+)\\s*(个月|天|日|周|星期|礼拜|月)"
                    + "|(?:last|past|previous)\\s+(\\d+|[a-z]+(?:[- ][a-z]+)?)\\s+(days?|weeks?|months?)",
            Pattern.CASE_INSENSITIVE);
    // A month name can be a full calendar period without a day. Optional year
    // prefixes are part of the same match so "去年12月" cannot be mistaken for
    // the most recent December. The lookbehind keeps duration phrases such as
    // "一个月"/"近一月" out of named-month parsing.
    private static final Pattern CHINESE_NAMED_MONTH = Pattern.compile(
            "(?:(?:(\\d{4}|[〇零一二三四五六七八九]{4})\\s*年(?:度)?"
                    + "|(今年|本年|去年|上年|上一年|前一年|前年|明年))\\s*(?:的)?\\s*)?"
                    + "(?<![0-9个近整每几〇零一二三四五六七八九十百千万])"
                    + "(十[一二]?|[一二三四五六七八九]|[0-9]{1,2})\\s*月份?"
                    + "(?!\\s*[0-9]{1,2}\\s*[日号])");
    private static final Pattern ENGLISH_NAMED_MONTH = Pattern.compile(
            "\\b(?:(last|previous|this|next|coming)\\s+)?"
                    + "(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|"
                    + "august|aug|september|sept|sep|october|oct|november|nov|december|dec)\\b"
                    + "(?:\\s+(?:of\\s+)?(\\d{4})|,\\s*(\\d{4}))?\\b"
                    + "(?!\\s+[0-9]{1,2}(?:st|nd|rd|th)?\\b)",
            Pattern.CASE_INSENSITIVE);

    /** The current business date in the given store timezone, from this resolver's clock. */
    public LocalDate today(ZoneId timezone) {
        ZoneId zone = timezone == null ? AustraliaTime.ZONE : timezone;
        return LocalDate.now(clock.withZone(zone));
    }

    public Window resolve(Map<String, String> slots, String question) {
        return resolve(slots, question, 1);
    }

    public Window resolve(Map<String, String> slots, String question, int defaultDays) {
        return resolve(slots, question, defaultDays, AustraliaTime.ZONE);
    }

    public Window resolve(Map<String, String> slots, String question, int defaultDays, ZoneId timezone) {
        ZoneId zone = timezone == null ? AustraliaTime.ZONE : timezone;
        LocalDate today = LocalDate.now(clock.withZone(zone));
        String fromRaw = slot(slots, "from");
        String toRaw = slot(slots, "to");
        Integer days = parseDays(slot(slots, "days"));

        // Relative phrases in the utterance beat LLM from/to — models often put 销量 into
        // dates or emit UTC yesterday when the cashier said 今天.
        Window relative = fromQuestion(question, today);
        if (relative != null) {
            return relative;
        }

        LocalDate from = parseDate(fromRaw);
        LocalDate to = parseDate(toRaw);

        if (from == null && to == null) {
            int spanDays = days == null ? Math.max(1, defaultDays) : days;
            return new Window(today.minusDays(spanDays - 1L).atStartOfDay(),
                    today.plusDays(1).atStartOfDay(), spanDays);
        }
        if (from == null) {
            from = to;
        }
        if (to == null) {
            to = from;
        }
        if (to.isBefore(from)) {
            LocalDate tmp = from;
            from = to;
            to = tmp;
        }
        int spanDays = (int) (to.toEpochDay() - from.toEpochDay() + 1);
        return overlayDays(new Window(from.atStartOfDay(), to.plusDays(1).atStartOfDay(), spanDays), days);
    }

    /**
     * The last {@code days} completed store business days, ending yesterday.
     * Profit rankings use this documented default when the user gives no time
     * range, so an in-progress trading day does not make the comparison move
     * every time it is asked.
     */
    public Window lastCompletedDays(int days) {
        int span = Math.max(1, days);
        LocalDate today = LocalDate.now(clock.withZone(AustraliaTime.ZONE));
        return new Window(today.minusDays(span).atStartOfDay(), today.atStartOfDay(), span);
    }

    private Window overlayDays(Window w, Integer days) {
        if (days == null) {
            return w;
        }
        return new Window(w.from(), w.toExclusive(), days);
    }

    private Window fromQuestion(String question, LocalDate today) {
        if (question == null || question.isBlank()) {
            return null;
        }
        String q = question.toLowerCase(Locale.ROOT);
        // A follow-up asking for "the same day last week" keeps the carried
        // period computed by FollowUpSupport instead of expanding to the whole
        // of last week.
        if (contains(q, "上周同一天", "上周同一日", "上周同期", "上周同样的日子", "上周同天",
                "same day last week", "same weekday last week")) {
            return null;
        }
        Window weekdayToToday = namedWeekdayToTodayRange(q, today);
        if (weekdayToToday != null) {
            return weekdayToToday;
        }
        // Must run before "上周" / "last week": "上周五" contains "上周".
        // The same applies to every named weekday, not only Friday.
        DayOfWeek namedWeekday = lastNamedWeekday(q);
        if (namedWeekday != null) {
            LocalDate d;
            if (containsPreviousPreviousWeekNamedWeekday(q)) {
                d = today.minusWeeks(2).with(DayOfWeek.MONDAY).plusDays(namedWeekday.getValue() - 1L);
            } else if (containsPreviousWeekNamedWeekday(q)) {
                d = today.minusWeeks(1).with(DayOfWeek.MONDAY).plusDays(namedWeekday.getValue() - 1L);
            } else {
                d = today.with(TemporalAdjusters.previous(namedWeekday));
            }
            return new Window(d.atStartOfDay(), d.plusDays(1).atStartOfDay(), 1);
        }
        if (contains(q, "上上个月", "上上月", "上上一个月", "month before last")) {
            LocalDate first = today.minusMonths(2).withDayOfMonth(1);
            return new Window(first.atStartOfDay(), first.plusMonths(1).atStartOfDay(), first.lengthOfMonth());
        }
        // Before "上个月"/"前月": "当前月" contains "前月".
        if (contains(q, "本月", "本月份", "这个月", "这个月份", "这一个月", "这月", "当月",
                "当前月", "当前月份", "this month", "current month", "month to date", "month-to-date")
                || q.matches("(?s).*\\bmtd\\b.*")) {
            LocalDate first = today.withDayOfMonth(1);
            return new Window(first.atStartOfDay(), today.plusDays(1).atStartOfDay(), 0);
        }
        if (contains(q, "上个月", "上一个月", "上月", "前一个月", "前月", "last month", "previous month", "prior month")) {
            LocalDate first = today.minusMonths(1).withDayOfMonth(1);
            return new Window(first.atStartOfDay(), first.plusMonths(1).atStartOfDay(), first.lengthOfMonth());
        }
        if (containsWeekendSalesPhrase(q)) {
            LocalDate lastSunday = today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY));
            LocalDate saturday = lastSunday.minusDays(1);
            return new Window(saturday.atStartOfDay(), lastSunday.plusDays(1).atStartOfDay(), 2);
        }
        if (contains(q, "上周", "上星期", "上个星期", "上礼拜", "上个礼拜", "last week")) {
            LocalDate start = today.minusWeeks(1).with(DayOfWeek.MONDAY);
            return new Window(start.atStartOfDay(), start.plusWeeks(1).atStartOfDay(), 7);
        }
        if (contains(q, "本周", "这周", "这个星期", "本星期", "this week")) {
            LocalDate start = today.with(DayOfWeek.MONDAY);
            return new Window(start.atStartOfDay(), today.plusDays(1).atStartOfDay(), 0);
        }
        // Before "昨天"/"yesterday": "day before yesterday" contains "yesterday".
        if (contains(q, "大前天", "大前日", "three days ago")) {
            LocalDate d = today.minusDays(3);
            return new Window(d.atStartOfDay(), d.plusDays(1).atStartOfDay(), 1);
        }
        if (contains(q, "前儿", "前儿个", "前天", "day before yesterday")) {
            LocalDate d = today.minusDays(2);
            return new Window(d.atStartOfDay(), d.plusDays(1).atStartOfDay(), 1);
        }
        if (contains(q, "昨儿", "昨儿个", "昨天", "昨日", "昨晚", "昨夜", "yesterday", "last night")) {
            LocalDate d = today.minusDays(1);
            return new Window(d.atStartOfDay(), today.atStartOfDay(), 1);
        }
        if (contains(q, "今天", "today")) {
            return new Window(today.atStartOfDay(), today.plusDays(1).atStartOfDay(), 1);
        }
        Window range = explicitRange(q, today);
        if (range != null) {
            return range;
        }
        Window explicitDate = explicitDate(q, today);
        if (explicitDate != null) {
            return explicitDate;
        }
        Matcher m = ROLLING_PERIOD.matcher(q);
        if (m.find()) {
            String rawCount = m.group(1) != null ? m.group(1) : m.group(3);
            String unit = m.group(2) != null ? m.group(2) : m.group(4);
            Integer parsed = rawCount != null && rawCount.chars().allMatch(Character::isDigit)
                    ? Integer.valueOf(rawCount)
                    : rawCount != null && rawCount.matches("(?i)[a-z].*")
                    ? ReportQuestionSlots.parseEnglishWords(rawCount)
                    : ReportQuestionSlots.parseNumber(rawCount);
            int n = parsed == null ? 0 : parsed;
            String normalizedUnit = unit.toLowerCase(Locale.ROOT);
            if (normalizedUnit.matches("月|个月|months?")) {
                if (n > 0 && n <= 1200) {
                    LocalDate from = today.minusMonths(n).plusDays(1);
                    int days = (int) (today.toEpochDay() - from.toEpochDay() + 1);
                    return new Window(from.atStartOfDay(), today.plusDays(1).atStartOfDay(), days);
                }
                return null;
            }
            if (normalizedUnit.matches("周|星期|礼拜|weeks?")) n *= 7;
            if (n > 0) {
                return new Window(today.minusDays(n - 1L).atStartOfDay(), today.plusDays(1).atStartOfDay(), n);
            }
        }
        Window namedMonth = namedMonth(question, q, today);
        if (namedMonth != null) {
            return namedMonth;
        }
        return null;
    }

    private static DayOfWeek lastNamedWeekday(String lowerQuestion) {
        String[][] names = {
                {"monday", "一"},
                {"tuesday", "二"},
                {"wednesday", "三"},
                {"thursday", "四"},
                {"friday", "五"},
                {"saturday", "六"},
                {"sunday", "日", "天"}
        };
        for (String[] row : names) {
            String english = row[0];
            if (lowerQuestion.contains("last " + english)) {
                return DayOfWeek.valueOf(english.toUpperCase(Locale.ROOT));
            }
            for (int i = 1; i < row.length; i++) {
                String day = row[i];
                if (lowerQuestion.contains("上周" + day)
                        || lowerQuestion.contains("上星期" + day)
                        || lowerQuestion.contains("上个星期" + day)
                        || lowerQuestion.contains("上礼拜" + day)
                        || lowerQuestion.contains("上个礼拜" + day)) {
                    return DayOfWeek.valueOf(english.toUpperCase(Locale.ROOT));
                }
            }
        }
        return null;
    }

    /**
     * "上周二到今天" / "from last Tuesday through today" is a range, not the
     * single named weekday that contains the same prefix. Resolve it before
     * the single-day weekday branch so the end date is not dropped.
     */
    private static Window namedWeekdayToTodayRange(String q, LocalDate today) {
        if (!q.matches("(?s).*(?:上周|上上周|上星期|上个星期|上礼拜|上个礼拜)[一二三四五六日天].*")
                && !q.matches("(?s).*last\\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday).*")) {
            return null;
        }
        Matcher relative = Pattern.compile(
                "(?:上周|上上周|上星期|上个星期|上礼拜|上个礼拜)[一二三四五六日天]\\s*(?:到|至|~|～|—|-)\\s*(今天|今日|昨天|昨日)")
                .matcher(q);
        Matcher english = Pattern.compile(
                "last\\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\s+(?:to|through|until|-)\\s+(today|yesterday)")
                .matcher(q);
        String endWord = null;
        if (relative.find()) {
            endWord = relative.group(1);
        } else if (english.find()) {
            endWord = english.group(1);
        }
        if (endWord == null) {
            return null;
        }
        DayOfWeek namedWeekday = lastNamedWeekday(q);
        if (namedWeekday == null) {
            return null;
        }
        LocalDate from;
        if (containsPreviousPreviousWeekNamedWeekday(q)) {
            from = today.minusWeeks(2).with(DayOfWeek.MONDAY).plusDays(namedWeekday.getValue() - 1L);
        } else if (containsPreviousWeekNamedWeekday(q)) {
            from = today.minusWeeks(1).with(DayOfWeek.MONDAY).plusDays(namedWeekday.getValue() - 1L);
        } else {
            from = today.minusWeeks(1).with(DayOfWeek.MONDAY).plusDays(namedWeekday.getValue() - 1L);
        }
        boolean yesterday = endWord.contains("昨") || endWord.equalsIgnoreCase("yesterday");
        LocalDate to = yesterday ? today.minusDays(1) : today;
        if (to.isBefore(from)) {
            return null;
        }
        return new Window(from.atStartOfDay(), to.plusDays(1).atStartOfDay(),
                (int) (to.toEpochDay() - from.toEpochDay() + 1));
    }

    private static final String[][] CHINESE_WEEKDAY_NAMES = {
            {"一"}, {"二"}, {"三"}, {"四"}, {"五"}, {"六"}, {"日", "天"}
    };

    private static boolean containsPreviousWeekNamedWeekday(String q) {
        for (String[] row : CHINESE_WEEKDAY_NAMES) {
            for (String day : row) {
                if (q.contains("上周" + day) || q.contains("上星期" + day)
                        || q.contains("上个星期" + day) || q.contains("上礼拜" + day)
                        || q.contains("上个礼拜" + day)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsPreviousPreviousWeekNamedWeekday(String q) {
        for (String[] row : CHINESE_WEEKDAY_NAMES) {
            for (String day : row) {
                if (q.contains("上上周" + day) || q.contains("上上星期" + day)
                        || q.contains("上上个星期" + day) || q.contains("上上礼拜" + day)
                        || q.contains("上上个礼拜" + day)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Resolve "12月", "十二月", "去年12月", "December 2025" and the equivalent
     * full-calendar-month forms. A month without a year uses the latest
     * occurrence that is not in the future (so in December "12月" is this
     * December, while in January "12月" is last December).
     */
    private static Window namedMonth(String originalQuestion, String lowerQuestion, LocalDate today) {
        Matcher chinese = CHINESE_NAMED_MONTH.matcher(lowerQuestion);
        if (chinese.find()) {
            Month month = parseNamedMonthToken(chinese.group(3));
            if (month != null) {
                Integer explicitYear = parseYearToken(chinese.group(1));
                Integer relativeYear = relativeYear(chinese.group(2), today.getYear());
                Integer year = explicitYear != null ? explicitYear : relativeYear;
                if (year == null) {
                    year = month.getValue() > today.getMonthValue() ? today.getYear() - 1 : today.getYear();
                }
                return wholeMonth(YearMonth.of(year, month));
            }
        }
        Matcher english = ENGLISH_NAMED_MONTH.matcher(lowerQuestion);
        if (english.find()) {
            // "31 February" is an invalid day-month date, not a request for
            // February as a whole. Valid day-month dates already returned from
            // explicitDate above.
            String before = lowerQuestion.substring(0, english.start()).stripTrailing();
            if (before.matches("(?s).*\\b[0-9]{1,2}(?:st|nd|rd|th)?$")) {
                return null;
            }
            Month month = parseNamedMonthToken(english.group(2));
            if (month == null) {
                return null;
            }
            String prefix = english.group(1);
            String yearText = english.group(3) != null ? english.group(3) : english.group(4);
            Integer explicitYear = yearText == null ? null : parseYearToken(yearText);
            if (explicitYear == null && prefix == null && month == Month.MAY
                    && !acceptsUnqualifiedMay(originalQuestion, english.end())) {
                return null;
            }
            int year;
            if (explicitYear != null) {
                year = explicitYear;
            } else if (prefix != null && (prefix.startsWith("last") || prefix.startsWith("previous"))) {
                year = today.getYear() - 1;
            } else if (prefix != null && prefix.startsWith("this")) {
                year = today.getYear();
            } else if (prefix != null) {
                year = today.getYear() + (month.getValue() <= today.getMonthValue() ? 1 : 0);
            } else {
                year = month.getValue() > today.getMonthValue() ? today.getYear() - 1 : today.getYear();
            }
            return wholeMonth(YearMonth.of(year, month));
        }
        return null;
    }

    private static Window wholeMonth(YearMonth month) {
        LocalDate from = month.atDay(1);
        return new Window(from.atStartOfDay(), from.plusMonths(1).atStartOfDay(), month.lengthOfMonth());
    }

    /**
     * True when the utterance itself names a relative, rolling or calendar month.
     * Compound-question inheritance must leave those clauses alone: injecting
     * the previous clause's date prefix would otherwise beat the clause's own
     * month wording later in the report pipeline.
     */
    public static boolean mentionsMonthPeriod(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (contains(q, "上上个月", "上上月", "上上一个月", "上个月", "上一个月", "上月",
                "前一个月", "前月", "本月", "本月份", "这个月", "这个月份", "这一个月", "这月",
                "当月", "当前月", "当前月份", "this month", "current month", "last month",
                "previous month", "prior month", "month to date", "month-to-date")
                || q.matches("(?s).*\\bmtd\\b.*")
                || q.matches("(?s).*\\bmonth before last\\b.*")) {
            return true;
        }
        Matcher rolling = ROLLING_PERIOD.matcher(q);
        while (rolling.find()) {
            String unit = rolling.group(2) != null ? rolling.group(2) : rolling.group(4);
            if (unit != null && unit.matches("(?i)月|个月|months?")) {
                return true;
            }
        }
        return namedMonth(question, q, LocalDate.now(AustraliaTime.ZONE)) != null;
    }

    private static Month parseNamedMonthToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String value = token.trim();
        if (value.matches("[0-9]{1,2}|[一二三四五六七八九十]+")) {
            Integer number = ReportQuestionSlots.parseNumber(value);
            return number == null || number < 1 || number > 12 ? null : Month.of(number);
        }
        try {
            String abbreviated = value.substring(0, Math.min(3, value.length())).toUpperCase(Locale.ROOT);
            return Month.from(MONTH_ABBR.parse(abbreviated));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Integer parseYearToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String value = token.trim();
        if (value.matches("[0-9]{4}")) {
            return Integer.valueOf(value);
        }
        if (!value.matches("[〇零一二三四五六七八九]{4}")) {
            return null;
        }
        int year = 0;
        for (char c : value.toCharArray()) {
            int digit = switch (c) {
                case '〇', '零' -> 0;
                case '一' -> 1;
                case '二' -> 2;
                case '三' -> 3;
                case '四' -> 4;
                case '五' -> 5;
                case '六' -> 6;
                case '七' -> 7;
                case '八' -> 8;
                case '九' -> 9;
                default -> -1;
            };
            if (digit < 0) return null;
            year = year * 10 + digit;
        }
        return year;
    }

    private static Integer relativeYear(String token, int currentYear) {
        if (token == null) {
            return null;
        }
        return switch (token) {
            case "今年", "本年" -> currentYear;
            case "去年", "上年", "上一年", "前一年" -> currentYear - 1;
            case "前年" -> currentYear - 2;
            case "明年" -> currentYear + 1;
            default -> null;
        };
    }

    private static boolean acceptsUnqualifiedMay(String originalQuestion, int matchEnd) {
        if (originalQuestion == null) {
            return false;
        }
        String after = originalQuestion.substring(Math.min(matchEnd, originalQuestion.length()))
                .stripLeading().toLowerCase(Locale.ROOT);
        // Bare "may" is also a modal verb. Only accept it when the transcription
        // visibly capitalised it as the month and it is not followed by a pronoun
        // or auxiliary ("May I ...", "may be ...").
        return java.util.regex.Pattern.compile("\\bMay\\b").matcher(originalQuestion).find()
                && !after.matches("^(?:i|we|you|they|he|she|it|be|have|need|want|also|not)\\b.*");
    }

    private Window explicitRange(String question, LocalDate today) {
        Matcher english = ENGLISH_RANGE.matcher(question);
        if (english.find()) {
            LocalDate from = parseFlexibleDate(english.group(1), today);
            LocalDate to = parseFlexibleDate(english.group(2), today);
            return range(from, to);
        }
        Matcher englishMonthDay = ENGLISH_MONTH_DAY_RANGE.matcher(question);
        if (englishMonthDay.find()) {
            LocalDate from = parseFlexibleDate(englishMonthDay.group(1), today);
            LocalDate to = parseFlexibleDate(englishMonthDay.group(2), today);
            return range(from, to);
        }
        Matcher chinese = CHINESE_RANGE.matcher(question);
        if (chinese.find()) {
            LocalDate from = parseFlexibleDate(chinese.group(1), today);
            LocalDate to = parseFlexibleDate(chinese.group(2), today);
            return range(from, to);
        }
        Matcher chineseMonthDay = CHINESE_MONTH_DAY_RANGE.matcher(question);
        if (chineseMonthDay.find()) {
            int fromYear = chineseMonthDay.group(1) == null ? today.getYear() : Integer.parseInt(chineseMonthDay.group(1));
            int toYear = chineseMonthDay.group(4) == null ? fromYear : Integer.parseInt(chineseMonthDay.group(4));
            LocalDate from = safeDate(fromYear, Integer.parseInt(chineseMonthDay.group(2)), Integer.parseInt(chineseMonthDay.group(3)));
            LocalDate to = safeDate(toYear, Integer.parseInt(chineseMonthDay.group(5)), Integer.parseInt(chineseMonthDay.group(6)));
            return range(from, to);
        }
        return null;
    }

    private static LocalDate safeDate(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Window range(LocalDate from, LocalDate to) {
        if (from == null || to == null) return null;
        if (to.isBefore(from)) {
            LocalDate tmp = from;
            from = to;
            to = tmp;
        }
        return new Window(from.atStartOfDay(), to.plusDays(1).atStartOfDay(),
                (int) (to.toEpochDay() - from.toEpochDay() + 1));
    }

    private static LocalDate parseFlexibleDate(String raw, LocalDate today) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        Matcher iso = Pattern.compile("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})").matcher(value);
        if (iso.matches()) return parseDate(iso.group(1) + "-" + iso.group(2) + "-" + iso.group(3));
        Matcher au = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})").matcher(value);
        if (au.matches()) return parseDate(au.group(3) + "-" + au.group(2) + "-" + au.group(1));
        Matcher dayMonth = DAY_MONTH.matcher(value);
        if (dayMonth.matches()) return parseNamedDate(dayMonth.group(2), dayMonth.group(1), dayMonth.group(3), today);
        Matcher monthDay = MONTH_DAY.matcher(value);
        if (monthDay.matches()) return parseNamedDate(monthDay.group(1), monthDay.group(2), monthDay.group(3), today);
        return null;
    }

    private Window explicitDate(String question, LocalDate today) {
        Matcher chinese = CHINESE_SINGLE_DATE.matcher(question);
        if (chinese.find()) {
            int year = chinese.group(1) == null ? today.getYear() : Integer.parseInt(chinese.group(1));
            return singleDate(safeDate(year, Integer.parseInt(chinese.group(2)), Integer.parseInt(chinese.group(3))));
        }
        Matcher dayMonth = DAY_MONTH.matcher(question);
        if (dayMonth.find()) {
            return singleDate(parseNamedDate(dayMonth.group(2), dayMonth.group(1), dayMonth.group(3), today));
        }
        Matcher monthDay = MONTH_DAY.matcher(question);
        if (monthDay.find()) {
            return singleDate(parseNamedDate(monthDay.group(1), monthDay.group(2), monthDay.group(3), today));
        }
        Matcher iso = Pattern.compile("\\b(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})\\b").matcher(question);
        if (iso.find()) {
            return singleDate(parseDate(iso.group(1) + "-" + iso.group(2) + "-" + iso.group(3)));
        }
        Matcher au = Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})/(\\d{4})\\b").matcher(question);
        if (au.find()) {
            return singleDate(parseDate(au.group(3) + "-" + au.group(2) + "-" + au.group(1)));
        }
        return null;
    }

    private static LocalDate parseNamedDate(String monthText, String dayText, String yearText, LocalDate today) {
        try {
            // Month.valueOf("OCT") fails; English MMM abbreviations must go through a formatter.
            Month month = Month.from(MONTH_ABBR.parse(monthText.substring(0, 3)));
            int year = yearText == null ? today.getYear() : Integer.parseInt(yearText);
            return LocalDate.of(year, month, Integer.parseInt(dayText));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Window singleDate(LocalDate date) {
        if (date == null) {
            return null;
        }
        return new Window(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), 1);
    }

    private static Integer parseDays(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int n = Integer.parseInt(raw.trim());
            return n > 0 && n <= 3650 ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        try {
            return LocalDate.parse(v.length() >= 10 ? v.substring(0, 10) : v, ISO);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String slot(Map<String, String> slots, String key) {
        if (slots == null) {
            return null;
        }
        return slots.get(key);
    }

    private static boolean contains(String q, String... needles) {
        for (String n : needles) {
            if (q.contains(n.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsWeekendSalesPhrase(String q) {
        return q.contains("周末") || q.contains("weekend") || q.matches("(?s).*(?:how did we trade.{0,24}weekend|how did we do.{0,24}weekend|"
                + "weekend\\s+(?:sales|revenue|takings|turnover)|"
                + "(?:sales|revenue|takings|turnover)\\s+(?:for\\s+|over\\s+|during\\s+)?(?:the\\s+)?(?:(?:last|past|previous)\\s+)?weekend|"
                + "(?:trade|trading|sales|营业额|销售额|流水|收入|生意|业绩).{0,24}周末|"
                + "(?:周末|上个周末|上周末).{0,16}(?:营业额|销售额|流水|收入|生意|业绩)).*");
    }
}
