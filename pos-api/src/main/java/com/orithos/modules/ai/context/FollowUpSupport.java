package com.orithos.modules.ai.context;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Helpers for relative follow-ups that reuse the previous report intent/slots. */
public final class FollowUpSupport {

    private static final Pattern RELATIVE_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|那|还有|再看|换成)?\\s*"
                    + "(?:昨天|昨日|yesterday|今天|今日|today|前天|day before yesterday|"
                    + "前一天|(?:再)?往前\\s*两天|(?:and\\s+)?two\\s+days\\s+before(?:\\s+that)?|(?:the\\s+)?day before|previous day|"
                    + "上周|上星期|last\\s+week|本周|this\\s+week|"
                    + "上个月|last\\s+month|本月|this\\s+month|"
                    + "(?:近|最近|过去)\\s*\\d+\\s*天|(?:last|past|previous)\\s+\\d+\\s+days?)"
                    + "\\s*(?:的)?\\s*(?:呢|吗|啊|多少|怎么样|如何|怎样)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PREVIOUS_DAY_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|那|还有|再看|换成)?\\s*"
                    + "(?:前一天|(?:the\\s+)?day before|previous day)(?:呢|吗|啊)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TWO_DAYS_BEFORE_FOLLOW_UP = Pattern.compile(
            "^(?:(?:and\\s+|那|还有|再看|换成)?\\s*(?:再)?往前\\s*两天"
                    + "|(?:and\\s+)?two\\s+days\\s+before(?:\\s+that)?)"
                    + "(?:呢|吗|啊)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTEXTUAL_SALES_FOLLOW_UP = Pattern.compile(
            "(?is)^(?=.*(?:\\b(?:this|that|same)\\s+(?:item|product)\\b|这个商品|该商品|这款商品|这个产品|该产品))"
                    + "(?=.*(?:昨天|昨日|yesterday|前天|day before yesterday|上周|last week|本周|this week))"
                    + "(?=.*(?:\\bsell(?:s|ing)?\\b|\\bsold\\b|\\bsales\\b|销售额|销量|销售|卖了|售出)).*$");
    private static final Pattern LIMIT_ONLY_FOLLOW_UP = Pattern.compile(
            "^(?:那|还有|再看|就|只要|只看|给我看|让我看|麻烦)?(?:给我|只)?(?:看|显示|列出|要|保留)?\\s*"
                    + "(?:(?:前|top\\s*)(?:\\d+|[〇零一二两三四五六七八九十百]+)(?:名|个|款|位|items?|products?)?"
                    + "|(?:\\d+|[〇零一二两三四五六七八九十百]+)\\s*(?:名|个|款|位))"
                    + "\\s*(?:就行|就好|即可|吧|呢|only|please)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final String METRIC_FOLLOW_UP_PREFIX =
            "(?:(?:and|also|plus|so|then)\\s+|(?:what|how)\\s+about\\s+|"
                    + "what(?:\\s+(?:was|is)|'s)\\s+|how\\s+much\\s+(?:was|is)\\s+)?(?:the\\s+)?";
    private static final String METRIC_FOLLOW_UP_SUFFIX =
            "\\s*(?:(?:please|again|then)\\s*)*(?:呢|吗|啊|是多少|多少|怎么样|如何)?[?.!。！？]*$";
    private static final String CJK_METRIC_FOLLOW_UP_PREFIX =
            "(?:那|还有|另外|此外|那么|再看|换成)?\\s*";
    private static final Pattern METRIC_AOV_FOLLOW_UP = Pattern.compile(
            "(?is)^" + METRIC_FOLLOW_UP_PREFIX
                    + "(?:average\\s+(?:ticket|sale|order\\s+value|transaction\\s+value)|aov)"
                    + METRIC_FOLLOW_UP_SUFFIX
                    + "|^" + CJK_METRIC_FOLLOW_UP_PREFIX
                    + "(?:平均客单价|平均每单|客单价|平均订单价值)" + METRIC_FOLLOW_UP_SUFFIX);
    private static final Pattern METRIC_SALES_FOLLOW_UP = Pattern.compile(
            "(?is)^" + METRIC_FOLLOW_UP_PREFIX
                    + "(?:gross\\s+)?(?:sales|revenue|profit|takings|turnover|income)"
                    + METRIC_FOLLOW_UP_SUFFIX
                    + "|^" + CJK_METRIC_FOLLOW_UP_PREFIX
                    + "(?:营业额|销售额|销售收入|销售金额|营业收入|营收|流水|收入|毛利|毛利润|利润)"
                    + METRIC_FOLLOW_UP_SUFFIX);
    private static final Pattern METRIC_QTY_FOLLOW_UP = Pattern.compile(
            "(?is)^" + METRIC_FOLLOW_UP_PREFIX
                    + "(?:(?:units?|quantity)(?:\\s+sold)?|volume)"
                    + METRIC_FOLLOW_UP_SUFFIX
                    + "|^" + CJK_METRIC_FOLLOW_UP_PREFIX
                    + "(?:销量|销售量|售出件数|销售件数|件数)" + METRIC_FOLLOW_UP_SUFFIX);

    private FollowUpSupport() {}

    public static boolean isRelativeFollowUp(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        return RELATIVE_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /**
     * A terse metric-only refinement such as "And the average ticket?" changes
     * the metric but has no period of its own. It must inherit the previously
     * resolved report dates, not silently fall back to today.
     */
    public static boolean isMetricOnlyFollowUp(String question) {
        return metricOnlyIntent(question) != null;
    }

    public static String metricOnlyIntent(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        String value = question.trim();
        if (METRIC_AOV_FOLLOW_UP.matcher(value).matches()) {
            return "report_aov";
        }
        if (METRIC_QTY_FOLLOW_UP.matcher(value).matches()) {
            return "report_qty";
        }
        if (METRIC_SALES_FOLLOW_UP.matcher(value).matches()) {
            return "report_sales";
        }
        return null;
    }

    /** "Just show me the top three" changes only the ranking limit from the prior report. */
    public static boolean isLimitOnlyFollowUp(String question) {
        return question != null && LIMIT_ONLY_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /**
     * Recognize a dated sales question that refers to the item from the prior
     * stock turn, such as "这个商品昨天卖了多少？".
     */
    public static boolean isContextualSalesFollowUp(String question) {
        return question != null && CONTEXTUAL_SALES_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /** Carry only the product filters from a previous item-stock question. */
    public static Map<String, String> contextualSalesSlots(
            String question, String previousIntent, Map<String, String> previous) {
        if (!isContextualSalesFollowUp(question) || !"report_stock".equals(previousIntent)
                || previous == null || previous.get("query") == null
                || previous.get("query").isBlank()) {
            return Map.of();
        }
        Map<String, String> slots = new HashMap<>();
        slots.put("query", previous.get("query"));
        String category = previous.get("category");
        if (category != null && !category.isBlank()) {
            slots.put("category", category);
        }
        return slots;
    }

    public static boolean isReportIntent(String intent) {
        return intent != null && intent.startsWith("report_");
    }

    /**
     * Recognize the assistant's own explicit historical-stock refusal in durable
     * history. This keeps a repeated relative follow-up fail-closed if Redis
     * slots were refreshed from an older history snapshot without the derived
     * intent field.
     */
    public static boolean hasHistoricalStockUnavailableContext(String history) {
        if (history == null || history.isBlank()) {
            return false;
        }
        String normalized = history.toLowerCase(Locale.ROOT);
        return normalized.contains("historical stock is unavailable")
                || normalized.contains("stock reports show a live snapshot")
                || normalized.contains("历史库存查询暂不可用")
                || normalized.contains("历史库存不可用");
    }

    /** Copy category/query/days from prior turn when the new slots omit them. */
    public static Map<String, String> mergeMissingSlots(
            Map<String, String> current, Map<String, String> previous) {
        Map<String, String> out = new HashMap<>();
        if (current != null) {
            out.putAll(current);
        }
        if (previous == null || previous.isEmpty()) {
            return out;
        }
        for (String key : new String[] {"category", "query", "days", "limit"}) {
            String existing = out.get(key);
            String prior = previous.get(key);
            if ((existing == null || existing.isBlank()) && prior != null && !prior.isBlank()) {
                out.put(key, prior);
            }
        }
        return out;
    }

    public static Map<String, String> mergeFollowUpSlots(
            String question, String previousIntent,
            Map<String, String> current, Map<String, String> previous) {
        boolean relative = isRelativeFollowUp(question);
        boolean metricOnly = !relative && metricOnlyIntent(question) != null;
        if ((!relative && !metricOnly) || !isReportIntent(previousIntent)
                || "report_adhoc".equals(previousIntent)) {
            return current == null ? Map.of() : new HashMap<>(current);
        }
        if (metricOnly) {
            // The new clause names only a metric. Carry the previous resolved
            // period and let the new report choose its own metric-specific
            // slots; borrowing category/limit from a ranking would be unsafe.
            Map<String, String> out = current == null ? new HashMap<>() : new HashMap<>(current);
            if (previous != null) {
                for (String key : new String[] {"from", "to", "days"}) {
                    String prior = previous.get(key);
                    if (prior != null && !prior.isBlank()) {
                        // The terse follow-up has no date of its own, so the
                        // resolved prior period beats any model-invented day.
                        out.put(key, prior);
                    }
                }
            }
            return out;
        }
        Map<String, String> priorFilters = new HashMap<>();
        if (previous != null) {
            for (String key : new String[] {"category", "query", "limit"}) {
                String value = previous.get(key);
                if (value != null && !value.isBlank()) priorFilters.put(key, value);
            }
        }
        Map<String, String> out = mergeMissingSlots(current, priorFilters);
        if (isTwoDaysBeforeFollowUp(question)) {
            try {
                LocalDate twoDaysBefore = LocalDate.parse(previous.get("from")).minusDays(2);
                out.put("from", twoDaysBefore.toString());
                out.put("to", twoDaysBefore.toString());
                out.remove("days");
            } catch (DateTimeParseException | NullPointerException ignored) {
                // Keep the current slots when the prior report has no valid date anchor.
            }
            return out;
        }
        if (isPreviousDayFollowUp(question)) {
            try {
                LocalDate dayBefore = LocalDate.parse(previous.get("from")).minusDays(1);
                out.put("from", dayBefore.toString());
                out.put("to", dayBefore.toString());
                out.remove("days");
            } catch (DateTimeParseException | NullPointerException ignored) {
                // Keep the current slots when the prior report has no valid date anchor.
            }
        }
        return out;
    }

    private static boolean isPreviousDayFollowUp(String question) {
        return question != null && PREVIOUS_DAY_FOLLOW_UP.matcher(question.trim()).matches();
    }

    private static boolean isTwoDaysBeforeFollowUp(String question) {
        return question != null && TWO_DAYS_BEFORE_FOLLOW_UP.matcher(question.trim()).matches();
    }

    public static String normalizeSurface(String surface) {
        if (surface == null || surface.isBlank()) {
            return "";
        }
        String s = surface.trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "sell", "products", "stock", "customers", "reports", "sommelier", "invoices" -> s;
            default -> s.length() > 32 ? s.substring(0, 32) : s;
        };
    }
}
