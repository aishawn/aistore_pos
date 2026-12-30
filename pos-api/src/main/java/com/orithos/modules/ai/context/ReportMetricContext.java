package com.orithos.modules.ai.context;

import com.orithos.modules.ai.dto.ReportTable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Structured carry-over of scalar report metrics and the deterministic answer to
 * terse difference follow-ups ("差多少？", "涨了多少？", "What's the difference?").
 *
 * <p>The previous turn's table proved already contains the two numbers (a period
 * comparison row, or the scalar values carried across a period / category switch).
 * Re-running the question through the classifier turned those words into a new
 * ad-hoc query; answering from the last result instead keeps the follow-up
 * anchored to what the user is looking at.</p>
 */
public final class ReportMetricContext {

    public static final String METRIC_VALUE = "ctx_metric_value";
    public static final String METRIC_INTENT = "ctx_metric_intent";
    public static final String PREV_VALUE = "ctx_prev_metric_value";
    public static final String PREV_INTENT = "ctx_prev_metric_intent";
    public static final String PREV_PERIOD_FROM = "ctx_prev_period_from";
    public static final String PREV_PERIOD_TO = "ctx_prev_period_to";
    public static final String COMPARE_FIRST_VALUE = "ctx_compare_first_value";
    public static final String COMPARE_SECOND_VALUE = "ctx_compare_second_value";
    public static final String COMPARE_FIRST_DATE = "ctx_compare_first_date";
    public static final String COMPARE_SECOND_DATE = "ctx_compare_second_date";

    private static final Pattern DELTA_FOLLOW_UP = Pattern.compile(
            "(?is)^\\s*(?:那|那么|所以|还有|具体)?\\s*"
                    + "(?:相差|差额|差值|差价|差|多|少|高|低|涨|跌|升|降|增加|减少|增长|下降|上涨|下跌)"
                    + "(?:了)?(?:是)?\\s*(?:多少|几|多少钱|多少个)\\s*(?:呢|啊|吗)?[?.!。！？\\s]*$"
                    + "|^\\s*(?:so\\s+|and\\s+|then\\s+)?(?:what(?:'s| is| was)\\s+(?:the\\s+)?)?(?:difference|"
                    + "how\\s+much\\s+(?:more|less|higher|lower)"
                    + "|how\\s+much\\s+did\\s+(?:\\w+\\s+){1,4}(?:increase|decrease|go\\s+up|go\\s+down|rise|fall|grow|drop)"
                    + "|by\\s+how\\s+much)(?:\\s+(?:is\\s+that|is\\s+it|in\\s+total|did\\s+it\\s+(?:increase|decrease|change)))?"
                    + "\\s*\\??\\s*$");

    private ReportMetricContext() {}

    /**
     * Captures the scalar metric of a deterministic report so the next turn can
     * ask for its difference. Ranking tables with several rows and intents
     * without a single well-defined scalar return an empty map.
     */
    public static Map<String, String> capture(String intent, ReportTable table) {
        if (intent == null || intent.isBlank() || table == null
                || table.rows() == null || table.rows().isEmpty()) {
            return Map.of();
        }
        Map<String, Object> row = table.rows().getFirst();
        if (row == null) {
            return Map.of();
        }
        if ("report_sales".equals(intent) && isComparison(row)) {
            Map<?, ?> first = row.get("first") instanceof Map<?, ?> map ? map : null;
            Map<?, ?> second = row.get("second") instanceof Map<?, ?> map ? map : null;
            String firstValue = valueString(first == null ? null : first.get("sales"));
            String secondValue = valueString(second == null ? null : second.get("sales"));
            String firstDate = text(row.get("firstDate") != null ? row.get("firstDate") : row.get("firstFrom"));
            String secondDate = text(row.get("secondDate") != null ? row.get("secondDate") : row.get("secondFrom"));
            if (firstValue == null || secondValue == null || firstDate == null || secondDate == null) {
                return Map.of();
            }
            Map<String, String> out = new LinkedHashMap<>();
            out.put(COMPARE_FIRST_VALUE, firstValue);
            out.put(COMPARE_SECOND_VALUE, secondValue);
            out.put(COMPARE_FIRST_DATE, firstDate);
            out.put(COMPARE_SECOND_DATE, secondDate);
            return Map.copyOf(out);
        }
        return switch (intent) {
            case "report_aov" -> scalar(intent, row.get("aov"));
            case "report_sales" -> scalar(intent, sumColumn(table.rows(), "sales"));
            case "report_qty" -> scalar(intent, sumColumn(table.rows(), "qty"));
            default -> Map.of();
        };
    }

    /**
     * Copies the previous turn's scalar metric into ctx_prev_* before a period or
     * category switch overwrites the current metric. The value itself is not
     * copied: a turn without data must clear the current metric.
     */
    public static void carryPreviousMetric(Map<String, String> slots, Map<String, String> previous) {
        if (slots == null || previous == null || previous.isEmpty()) {
            return;
        }
        String value = previous.get(METRIC_VALUE);
        String intent = previous.get(METRIC_INTENT);
        if (value == null || value.isBlank() || intent == null || intent.isBlank()) {
            return;
        }
        slots.put(PREV_VALUE, value);
        slots.put(PREV_INTENT, intent);
        copy(previous, slots, "ctx_period_from", PREV_PERIOD_FROM);
        copy(previous, slots, "ctx_period_to", PREV_PERIOD_TO);
    }

    /**
     * Answers a terse difference follow-up from the numbers already shown in the
     * previous turn. Empty when the question is not a difference follow-up or the
     * last answer did not leave two comparable values behind.
     */
    public static Optional<String> tryAnswer(
            String question, Map<String, String> lastSlots, boolean chinese) {
        if (question == null || question.isBlank() || lastSlots == null || lastSlots.isEmpty()) {
            return Optional.empty();
        }
        if (!DELTA_FOLLOW_UP.matcher(question.trim()).matches()) {
            return Optional.empty();
        }
        String first = lastSlots.get(COMPARE_FIRST_VALUE);
        String second = lastSlots.get(COMPARE_SECOND_VALUE);
        if (first != null && second != null) {
            return compare("report_sales", first, second,
                    lastSlots.get(COMPARE_FIRST_DATE), lastSlots.get(COMPARE_FIRST_DATE),
                    lastSlots.get(COMPARE_SECOND_DATE), lastSlots.get(COMPARE_SECOND_DATE), chinese);
        }
        String curValue = lastSlots.get(METRIC_VALUE);
        String prevValue = lastSlots.get(PREV_VALUE);
        String curIntent = lastSlots.get(METRIC_INTENT);
        String prevIntent = lastSlots.get(PREV_INTENT);
        if (curValue == null || prevValue == null || curIntent == null || !curIntent.equals(prevIntent)) {
            return Optional.empty();
        }
        return compare(curIntent, curValue, prevValue,
                lastSlots.get("ctx_period_from"), lastSlots.get("ctx_period_to"),
                lastSlots.get(PREV_PERIOD_FROM), lastSlots.get(PREV_PERIOD_TO), chinese);
    }

    private static Optional<String> compare(
            String intent, String currentValue, String previousValue,
            String currentFrom, String currentTo, String previousFrom, String previousTo,
            boolean chinese) {
        BigDecimal current = number(currentValue);
        BigDecimal previous = number(previousValue);
        if (current == null || previous == null) {
            return Optional.empty();
        }
        // Present the chronologically later period as the reference point so
        // "涨了多少" reads as later vs earlier regardless of the order the user
        // explored the periods in.
        LocalDate currentDate = date(currentFrom);
        LocalDate previousDate = date(previousFrom);
        BigDecimal late = current;
        BigDecimal early = previous;
        String lateFrom = currentFrom;
        String lateTo = currentTo;
        String earlyFrom = previousFrom;
        String earlyTo = previousTo;
        if (currentDate != null && previousDate != null && currentDate.isBefore(previousDate)) {
            late = previous;
            early = current;
            lateFrom = previousFrom;
            lateTo = previousTo;
            earlyFrom = currentFrom;
            earlyTo = currentTo;
        }
        String latePeriod = periodText(lateFrom, lateTo, chinese);
        String earlyPeriod = periodText(earlyFrom, earlyTo, chinese);
        boolean samePeriod = !latePeriod.isEmpty() && latePeriod.equals(earlyPeriod);
        BigDecimal change = late.subtract(early);
        BigDecimal abs = change.abs();
        if (chinese) {
            String label = switch (intent) {
                case "report_aov" -> "平均客单价";
                case "report_qty" -> "销量";
                default -> "营业额";
            };
            String prefix = latePeriod.isEmpty() ? "" : latePeriod + " ";
            String previousRef = samePeriod
                    ? "上一结果的 " + amount(intent, early, true)
                    : earlyPeriod + " 的 " + amount(intent, early, true);
            if (change.signum() == 0) {
                return Optional.of(prefix + label + " " + amount(intent, late, true)
                        + "，与 " + previousRef + " 持平。");
            }
            String direction = "report_aov".equals(intent)
                    ? (change.signum() > 0 ? "高" : "低")
                    : (change.signum() > 0 ? "多" : "少");
            return Optional.of(prefix + label + " " + amount(intent, late, true)
                    + "，较 " + previousRef + " " + direction + " " + amount(intent, abs, true)
                    + percentSuffix(change, early, true) + "。");
        }
        String label = switch (intent) {
            case "report_aov" -> "average ticket";
            case "report_qty" -> "units sold";
            default -> "revenue";
        };
        String prefix = latePeriod.isEmpty() ? "" : latePeriod + " ";
        if (change.signum() == 0) {
            String previousRef = samePeriod
                    ? "the previous result (" + amount(intent, early, false) + ")"
                    : earlyPeriod + " (" + amount(intent, early, false) + ")";
            return Optional.of(prefix + label + " was " + amount(intent, late, false)
                    + ", unchanged from " + previousRef + ".");
        }
        String direction = change.signum() > 0 ? "up" : "down";
        if (samePeriod) {
            return Optional.of(prefix + label + " was " + amount(intent, late, false)
                    + ", " + direction + " " + amount(intent, abs, false)
                    + percentSuffix(change, early, false)
                    + " versus the previous result (" + amount(intent, early, false) + ").");
        }
        return Optional.of(prefix + label + " was " + amount(intent, late, false)
                + ", " + direction + " " + amount(intent, abs, false)
                + percentSuffix(change, early, false)
                + " from " + earlyPeriod + " (" + amount(intent, early, false) + ").");
    }

    private static boolean isComparison(Map<String, Object> row) {
        return Boolean.TRUE.equals(row.get("comparison"))
                || (row.get("first") instanceof Map<?, ?> && row.get("second") instanceof Map<?, ?>);
    }

    private static Map<String, String> scalar(String intent, Object raw) {
        String value = valueString(raw);
        if (value == null) {
            return Map.of();
        }
        return Map.of(METRIC_VALUE, value, METRIC_INTENT, intent);
    }

    private static BigDecimal sumColumn(List<Map<String, Object>> rows, String column) {
        BigDecimal total = null;
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            BigDecimal value = number(valueString(row.get(column)));
            if (value == null) {
                continue;
            }
            total = total == null ? value : total.add(value);
        }
        return total;
    }

    private static String valueString(Object raw) {
        if (raw == null) {
            return null;
        }
        BigDecimal number = number(raw.toString());
        return number == null ? null : number.toPlainString();
    }

    private static BigDecimal number(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.toString().trim();
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim().substring(0, Math.min(10, raw.trim().length())));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String periodText(String from, String to, boolean chinese) {
        if (from == null || from.isBlank()) {
            return "";
        }
        if (to == null || to.isBlank() || to.equals(from)) {
            return from;
        }
        return from + (chinese ? " 至 " : " to ") + to;
    }

    private static String amount(String intent, BigDecimal value, boolean chinese) {
        if ("report_aov".equals(intent) || "report_sales".equals(intent)) {
            return "AUD " + value.setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        return value.stripTrailingZeros().toPlainString() + (chinese ? " 件" : " units");
    }

    private static String percentSuffix(BigDecimal change, BigDecimal base, boolean chinese) {
        if (base.signum() == 0) {
            return "";
        }
        BigDecimal pct = change.multiply(BigDecimal.valueOf(100)).divide(base, 1, RoundingMode.HALF_UP);
        String sign = pct.signum() > 0 ? "+" : "";
        String body = sign + pct.toPlainString() + "%";
        return chinese ? "（" + body + "）" : " (" + body + ")";
    }

    private static void copy(Map<String, String> from, Map<String, String> to, String sourceKey, String targetKey) {
        String value = from.get(sourceKey);
        if (value != null && !value.isBlank()) {
            to.put(targetKey, value);
        }
    }
}
