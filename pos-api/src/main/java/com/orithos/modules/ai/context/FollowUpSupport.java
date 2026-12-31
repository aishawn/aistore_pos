package com.orithos.modules.ai.context;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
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
    /** "上周二呢？" / "What about last Monday?" — a weekday inside the previous week. */
    private static final Pattern WEEKDAY_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|what\\s+about\\s+|how\\s+about\\s+|那|还有|再看|换成)?\\s*"
                    + "(?:(上周|上星期|上礼拜)\\s*([一二三四五六日天1-7])"
                    + "|(?:周|星期|礼拜)\\s*([一二三四五六日天1-7])"
                    + "|(last|this)\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday))"
                    + "\\s*(?:的)?\\s*(?:呢|吗|啊|怎么样|如何|多少)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    /**
     * A bare forecast horizon ("那未来 7 天呢？", "明天呢？", "what about next week?") after the
     * assistant asked for the forecast horizon. Anchored so a normal sales question such as
     * "今天卖了多少？" or an unrelated follow-up never takes this shortcut.
     */
    private static final Pattern FORECAST_HORIZON_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|then\\s+|what\\s+about\\s+|how\\s+about\\s+|那|那么|还有|再看|换成)?\\s*(?:"
                    + "今天|今日|明天|明日|后天|today|tomorrow|day after tomorrow"
                    + "|(?:未来|接下来|今后|下)\\s*(?:\\d+|[一二两三四五六七八九十]+)?\\s*(?:个)?\\s*(?:天|日|周|星期|礼拜)"
                    + "|(?:the\\s+)?next\\s+(?:\\d+\\s+)?(?:days?|weeks?)"
                    + "|next\\s+week"
                    + ")\\s*(?:的)?\\s*(?:呢|吗|啊|怎么样|如何|怎样|then|too)?[?.!。！？\\s]*$",
            Pattern.CASE_INSENSITIVE);
    /** "上周同一天呢？" / "上周同期呢？" — the prior period shifted back by exactly one week. */
    private static final Pattern SAME_DAY_LAST_WEEK_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|what\\s+about\\s+|how\\s+about\\s+|那|还有|再看|换成)?\\s*"
                    + "(?:(?:上周|上星期|上礼拜)\\s*(?:的)?\\s*(?:同一天|同一日|同期|同样的日子)"
                    + "|(?:the\\s+)?same\\s+day\\s+last\\s+week\\b)"
                    + "\\s*(?:呢|吗|啊|怎么样|如何)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    /**
     * "那红酒呢？" / "And wine?" after a product ranking. Only a category-only
     * clause qualifies; a sentence with a period or metric is not a switch.
     */
    private static final Pattern CATEGORY_SWITCH_FOLLOW_UP = Pattern.compile(
            "^(?:and\\s+|what\\s+about\\s+|how\\s+about\\s+|那|还有|再看|换成)?\\s*"
                    + "(?:(?:the\\s+)?(?:red\\s+wines?|white\\s+wines?|wines?|beers?|ales?|lagers?|whisk(?:y|ies)|"
                    + "ciders?|snacks?|chips|soft\\s+drinks?|drinks?|beverages?|colas?|cokes?|spirits?|liquor"
                    + "|红葡萄酒|白葡萄酒|葡萄酒|苹果酒|软饮料|威士忌|啤酒|红酒|白酒|可乐|零食|饮料|软饮|烈酒|洋酒)"
                    + "\\s*(?:呢|吗|啊|怎么样|如何)?[?.!。！？]*)$",
            Pattern.CASE_INSENSITIVE);
    /** "库存还有多少？" / "库存还剩多少？" / "How much stock is left?" after an item answer. */
    private static final Pattern BARE_PRODUCT_STOCK_FOLLOW_UP = Pattern.compile(
            "^(?:那|还有|再看|它|这个|这款|这瓶|这件|那个|那款|那瓶)?\\s*"
                    + "(?:库存|存货|还剩多少|还有多少|剩多少|还有货吗|有货吗|还有吗|还有存货吗"
                    + "|how\\s+much\\s+(?:stock|inventory)\\s+(?:is\\s+)?(?:left|remaining|on\\s+hand)?"
                    + "|how\\s+many\\s+(?:units?\\s+)?(?:are\\s+)?(?:left|in\\s+stock|remaining)"
                    + "|(?:is\\s+there|any|do\\s+we\\s+have)\\s+(?:any\\s+)?(?:stock|inventory)(?:\\s+left)?"
                    + "|in\\s+stock)\\s*(?:呢|吗|啊|还有多少|还剩多少)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTEXTUAL_SALES_FOLLOW_UP = Pattern.compile(
            "(?is)^(?=.*(?:\\b(?:this|that|same)\\s+(?:item|product)\\b|这个商品|该商品|这款商品|这个产品|该产品))"
                    + "(?=.*(?:昨天|昨日|yesterday|前天|day before yesterday|上周|last week|本周|this week))"
                    + "(?=.*(?:\\bsell(?:s|ing)?\\b|\\bsold\\b|\\bsales\\b|销售额|销量|销售|卖了|售出)).*$");
    /** A concrete back-reference to the item returned by the previous ranking. */
    private static final Pattern PRODUCT_REFERENCE = Pattern.compile(
            "(?is)这个商品|该商品|这款商品|这个产品|该产品|这款酒|这瓶酒|这个货|那款酒|那款商品"
                    + "|\\b(?:this|that|the same)\\s+(?:item|product|sku)\\b|\\b(?:it|its)\\b|(?<!其)它");
    private static final Pattern PERIOD_HINT = Pattern.compile(
            "(?is)今天|今日|昨天|昨日|前天|本周|这周|上周|上星期|本月|这个月|上月|上个月|去年|今年|明年"
                    + "|最近|过去|\\d+\\s*天|\\d{4}\\s*[-/.年]|\\b(?:today|yesterday|tomorrow|this|last|next)\\s+(?:week|month|year)\\b"
                    + "|\\b(?:today|yesterday|tomorrow)\\b|\\b(?:last|past|previous|next)\\s+\\d+\\s+days?\\b");
    private static final Pattern LIMIT_ONLY_FOLLOW_UP = Pattern.compile(
            "^(?:那|还有|再看|就|只要|只看|给我看|让我看|麻烦)?(?:给我|只)?(?:看|显示|列出|要|保留)?\\s*"
                    + "(?:(?:前|top\\s*)(?:\\d+|[〇零一二两三四五六七八九十百]+)(?:名|个|款|位|items?|products?)?"
                    + "|(?:\\d+|[〇零一二两三四五六七八九十百]+)\\s*(?:名|个|款|位))"
                    + "\\s*(?:就行|就好|即可|吧|呢|only|please)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    /** "现金占比多少？" / "现金还是刷卡多" — a payment-mix refinement without a period. */
    private static final Pattern PAYMENT_MIX_SHARE_FOLLOW_UP = Pattern.compile(
            "(?is)(?=.*(?:现金|cash|刷卡|card|信用卡|借记卡|eftpos|付款方式|支付方式|怎么付|怎么支付))"
                    + "(?=.*(?:占比|占多少|比例|多少|最多|主要|为主|哪个多|哪种多|还是|多吗|多不多|如何|怎么样|哪些|排名|排行))");
    /** "那占比最高的是哪种？" asks which payment has the largest share; only
     * used as a follow-up to a prior payment-mix turn so it cannot collide with
     * product-category share questions. */
    private static final Pattern SHARE_SUPERLATIVE_FOLLOW_UP = Pattern.compile(
            "(?is)(?=.*(?:占比|份额|比例|payment\\s+share|\\bshare\\b))"
                    + "(?=.*(?:最高|最低|最大|最小|最多|最少|第一|top|highest|lowest|largest|biggest))");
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
        String value = question.trim();
        return RELATIVE_FOLLOW_UP.matcher(value).matches()
                || SAME_DAY_LAST_WEEK_FOLLOW_UP.matcher(value).matches()
                || WEEKDAY_FOLLOW_UP.matcher(value).matches();
    }

    /** True for a weekday-only switch such as "上周二呢？" or "What about last Monday?". */
    public static boolean isWeekdayFollowUp(String question) {
        return question != null && WEEKDAY_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /** True for "上周同一天呢？" / "上周同期呢？". */
    public static boolean isSameDayLastWeekFollowUp(String question) {
        return question != null && SAME_DAY_LAST_WEEK_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /** True for a category-only switch such as "那红酒呢？" after a ranking. */
    public static boolean isCategorySwitchFollowUp(String question) {
        return question != null && CATEGORY_SWITCH_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /** True for a terse product-stock follow-up such as "库存还有多少？". */
    public static boolean isBareProductStockFollowUp(String question) {
        return question != null && BARE_PRODUCT_STOCK_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /**
     * Carry the trusted item identity from the previous answer into a
     * {@code report_stock} lookup. Only the identity comes from the prior turn;
     * the absence of a period means the live snapshot.
     */
    public static Map<String, String> bareProductStockSlots(String previousIntent, Map<String, String> previous) {
        if (previous == null || previous.isEmpty()) return Map.of();
        String name = blankToNull(previous.get("focus_product_name"));
        String id = blankToNull(previous.get("focus_product_id"));
        if (name == null && "report_stock".equals(previousIntent)) {
            name = blankToNull(previous.get("query"));
        }
        if (name == null && (isReportIntent(previousIntent))) {
            name = blankToNull(previous.get("product_name"));
        }
        if (name == null) return Map.of();
        Map<String, String> slots = new HashMap<>();
        slots.put("query", name);
        if (id != null) slots.put("product_id", id);
        return slots;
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
     * True for a payment-mix refinement that carries no period of its own, such
     * as "现金占比多少？" after "昨天哪个支付方式最多？". A question with its own
     * period ("今天现金占比多少") is resolved normally instead.
     */
    public static boolean isPaymentMixShareFollowUp(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String value = question.trim();
        return (PAYMENT_MIX_SHARE_FOLLOW_UP.matcher(value).find()
                || SHARE_SUPERLATIVE_FOLLOW_UP.matcher(value).find())
                && !PERIOD_HINT.matcher(value).find();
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

    /**
     * Recognise a sales/quantity/stock question about the specific item from
     * the preceding ranking.  Only the reference and metric are interpreted
     * here; the product name/id must come from the trusted previous result.
     */
    public static String productReferenceIntent(String question) {
        if (question == null || !PRODUCT_REFERENCE.matcher(question).find()) {
            return null;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (q.matches("(?is).*(?:库存|存货|还有多少|还剩多少|剩多少|还剩|in stock|stock left|stock level|on hand"
                + "|how much (?:stock|inventory)|how many .*(?:stock|left|on hand|in stock)).*")
                && !q.matches("(?is).*(?:卖了多少|卖了多少钱|销量|销售|sold|sales|revenue).*")) {
            return "report_stock";
        }
        if (q.matches("(?is).*(?:有多少人|多少人|多少位|顾客数|客户数|buyers|people bought|customers bought).*")) {
            return null;
        }
        if (q.matches("(?is).*(?:销售额|营业额|营收|销售收入|卖了多少(?:钱|金额)|收入|revenue|sales value|sales amount|how much did .* sell).*")) {
            return "report_top_product_revenue";
        }
        if (q.matches("(?is).*(?:销量|卖了多少|卖了几|售出|售了多少|卖出多少|卖了多少件|卖了多少瓶|卖了多少罐|units sold|how many .*?(?:sell|sold)|quantity sold|sold).*")) {
            return "report_qty";
        }
        return null;
    }

    /** Carry the trusted product identity, not a guess parsed from the pronoun. */
    public static Map<String, String> productReferenceSlots(
            String question, String previousIntent, Map<String, String> previous) {
        if (question == null || previous == null || previous.isEmpty()) return Map.of();
        String name = blankToNull(previous.get("focus_product_name"));
        String id = blankToNull(previous.get("focus_product_id"));
        if (name == null && isReportIntent(previousIntent)) {
            name = blankToNull(previous.get("product_name"));
        }
        if (name == null) return Map.of();
        Map<String, String> slots = new HashMap<>();
        slots.put("product_name", name);
        if (id != null) slots.put("product_id", id);
        if (!PERIOD_HINT.matcher(question).find()) {
            for (String key : new String[] {"from", "to", "days"}) {
                String prior = previous.get(key);
                if (prior != null && !prior.isBlank()) slots.put(key, prior);
            }
        }
        return slots;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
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

    /** Recognize the assistant's bilingual "tell me the forecast horizon" clarification. */
    public static boolean hasForecastClarificationContext(String history) {
        if (history == null || history.isBlank()) {
            return false;
        }
        String normalized = history.toLowerCase(Locale.ROOT);
        return normalized.contains("store-level net sales and net units")
                || normalized.contains("store outlook supports 1")
                || normalized.contains("门店级的未来净销售额")
                || normalized.contains("预测支持 1");
    }

    /** True when the whole utterance is only a forecast horizon. */
    public static boolean isForecastHorizonFollowUp(String question) {
        return question != null && FORECAST_HORIZON_FOLLOW_UP.matcher(question.trim()).matches();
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

    private static boolean keepsProductScope(String intent) {
        return "report_sales".equals(intent) || "report_qty".equals(intent);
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
                // Sales and units are additive over the same product scope, so
                // "那销量呢 / 那营业额呢" stays inside the previous category or
                // product. Average ticket has no category scope and rankings
                // keep their own filters.
                String metricIntent = metricOnlyIntent(question);
                if (keepsProductScope(metricIntent) && keepsProductScope(previousIntent)) {
                    for (String key : new String[] {"category", "product_name", "product_id"}) {
                        String existing = out.get(key);
                        String prior = previous.get(key);
                        if ((existing == null || existing.isBlank()) && prior != null && !prior.isBlank()) {
                            out.put(key, prior);
                        }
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
        if (isSameDayLastWeekFollowUp(question)) {
            applySameDayLastWeek(out, previous);
        }
        int weekday = weekdayOf(question);
        if (weekday > 0) {
            applyWeekday(out, previous, weekday, question);
        }
        return out;
    }

    private static void applySameDayLastWeek(Map<String, String> out, Map<String, String> previous) {
        if (previous == null) return;
        try {
            LocalDate from = LocalDate.parse(previous.get("from")).minusWeeks(1);
            String priorTo = previous.get("to");
            LocalDate to = priorTo == null || priorTo.isBlank()
                    ? from : LocalDate.parse(priorTo).minusWeeks(1);
            out.put("from", from.toString());
            out.put("to", to.toString());
            out.remove("days");
        } catch (DateTimeParseException | NullPointerException ignored) {
            // Keep the current slots when the prior report has no valid date anchor.
        }
    }

    /**
     * Resolve "上周二" / "周二" / "last Monday" against the previous report's
     * resolved start date. "上周X" is always X inside the previous ISO week;
     * "last Monday" is the most recent strictly earlier Monday (or X in the
     * prior week when the anchor is Monday itself).
     */
    private static void applyWeekday(Map<String, String> out, Map<String, String> previous,
                                     int weekday, String question) {
        if (previous == null) return;
        String raw = previous.get("from");
        if (raw == null || raw.isBlank()) return;
        try {
            LocalDate anchor = LocalDate.parse(raw);
            LocalDate monday = anchor.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            boolean previousWeek = false;
            boolean englishLast = false;
            if (question != null) {
                Matcher matcher = WEEKDAY_FOLLOW_UP.matcher(question.trim());
                if (matcher.matches()) {
                    previousWeek = matcher.group(1) != null;
                    englishLast = matcher.group(4) != null
                            && matcher.group(4).equalsIgnoreCase("last");
                }
            }
            LocalDate target;
            if (englishLast) {
                // "last Monday" is the most recent strictly earlier Monday.
                LocalDate candidate = monday.plusDays(weekday - 1);
                target = candidate.isBefore(anchor) ? candidate : candidate.minusWeeks(1);
            } else {
                LocalDate weekStart = previousWeek ? monday.minusWeeks(1) : monday;
                target = weekStart.plusDays(weekday - 1);
            }
            out.put("from", target.toString());
            out.put("to", target.toString());
            out.remove("days");
        } catch (DateTimeParseException | NullPointerException ignored) {
            // Keep the current slots when the prior report has no valid date anchor.
        }
    }

    /** ISO weekday 1..7 from a weekday follow-up, or -1 when the wording is not one. */
    private static int weekdayOf(String question) {
        if (question == null) return -1;
        Matcher matcher = WEEKDAY_FOLLOW_UP.matcher(question.trim());
        if (!matcher.matches()) return -1;
        String cn = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
        if (cn != null) {
            return switch (cn) {
                case "一" -> 1;
                case "二" -> 2;
                case "三" -> 3;
                case "四" -> 4;
                case "五" -> 5;
                case "六" -> 6;
                case "日", "天", "七", "7" -> 7;
                default -> Integer.parseInt(cn);
            };
        }
        String en = matcher.group(5);
        return switch (en.toLowerCase(Locale.ROOT)) {
            case "monday" -> 1;
            case "tuesday" -> 2;
            case "wednesday" -> 3;
            case "thursday" -> 4;
            case "friday" -> 5;
            case "saturday" -> 6;
            default -> 7;
        };
    }

    private static boolean isPreviousDayFollowUp(String question) {
        return question != null && PREVIOUS_DAY_FOLLOW_UP.matcher(question.trim()).matches();
    }

    private static boolean isTwoDaysBeforeFollowUp(String question) {
        return question != null && TWO_DAYS_BEFORE_FOLLOW_UP.matcher(question.trim()).matches();
    }

    /** True when the question itself names a business period (so no prior period should be inherited). */
    public static boolean hasPeriodHint(String question) {
        return question != null && PERIOD_HINT.matcher(question).find();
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
