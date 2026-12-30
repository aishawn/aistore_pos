package com.orithos.modules.ai.context;

import com.orithos.modules.ai.dto.ReportTable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Structured carry-over from a deterministic report row so the next turn can
 * explain metrics in plain language without reclassifying numbers as product SKUs.
 */
public final class ReportAnswerContext {

    static final String SLOT_INTENT = "ctx_report_intent";

    private static final Pattern PLAIN_LANGUAGE = Pattern.compile(
            "(?is).*(?:大白话|通俗易懂|说人话|听不懂|没听懂|没明白|不明白|什么意思|啥意思|是什么意思|代表什么|指什么"
                    + "|explain\\s+(?:this|it|that)\\s+(?:in\\s+)?plain\\s+(?:english|language)"
                    + "|plain\\s+language|simpler\\s+terms|what\\s+does\\s+that\\s+mean).*");
    private static final Pattern METRIC_NUMBER = Pattern.compile(
            "(?is)^\\s*(\\d{2,5})(?:\\s*(?:个|种|款|件))?"
                    + "(?:是什么(?:商品|产品|货)?|什么意思|代表什么|指什么|是啥|是哪个|什么商品|什么产品|哪个商品)?\\s*[？?]?$");
    private static final Pattern METRIC_COMPARE = Pattern.compile(
            "(?is)(\\d{2,5})\\s*(?:和|与|跟|及)\\s*(\\d{2,5})\\s*(?:的)?(?:区别|差别|不同|差异|相比|对比)[？?]?");

    private ReportAnswerContext() {}

    public static Map<String, String> captureIntoSlots(String intent, ReportTable table) {
        if (intent == null || intent.isBlank() || table == null || table.rows().isEmpty()) {
            return Map.of();
        }
        Map<String, Object> row = table.rows().getFirst();
        Map<String, String> out = new LinkedHashMap<>();
        out.put(SLOT_INTENT, intent);
        switch (intent) {
            case "report_stock_summary" -> {
                putLong(out, "ctx_total_skus", row.get("totalSkus"));
                putLong(out, "ctx_positive_skus", row.get("positiveSkus"));
                putLong(out, "ctx_positive_units", row.get("positiveUnits"));
                putLong(out, "ctx_negative_skus", row.get("negativeSkus"));
            }
            case "report_inventory_health" -> {
                putLong(out, "ctx_tracked_skus", row.get("trackedSkus"));
                putLong(out, "ctx_positive_skus", row.get("positiveSkus"));
                putLong(out, "ctx_positive_units", row.get("positiveUnits"));
                putLong(out, "ctx_negative_skus", row.get("negativeSkus"));
                putLong(out, "ctx_zero_recorded_skus", row.get("zeroRecordedSkus"));
                putLong(out, "ctx_missing_inventory_rows", row.get("missingInventoryRows"));
            }
            default -> {
                return ReportMetricContext.capture(intent, table);
            }
        }
        return Map.copyOf(out);
    }

    public static Optional<String> tryAnswer(
            String question, String lastIntent, Map<String, String> lastSlots, boolean chinese) {
        if (question == null || question.isBlank() || lastSlots == null || lastSlots.isEmpty()) {
            return Optional.empty();
        }
        String ctxIntent = lastSlots.get(SLOT_INTENT);
        if (ctxIntent == null || ctxIntent.isBlank()) {
            ctxIntent = FollowUpSupport.isReportIntent(lastIntent) ? lastIntent : null;
        }
        if (ctxIntent == null) {
            return Optional.empty();
        }
        // Terse difference follow-ups ("差多少？", "涨了多少？") are answered from
        // the two values the previous answer already showed instead of being
        // reclassified as an ad-hoc question.
        Optional<String> delta = ReportMetricContext.tryAnswer(question, lastSlots, chinese);
        if (delta.isPresent()) {
            return delta;
        }
        if (PLAIN_LANGUAGE.matcher(question.trim()).matches()) {
            // Only the inventory templates are deterministic. For every other report
            // ("上周营业额是多少?" -> "说大白话") fall through to the main assistant,
            // which rewrites the previous answer with the conversation history; the old
            // canned meta-reply ("Please name the number you mean") did not answer the
            // request at all and ignored the numbers already on screen.
            String plain = plainLanguage(ctxIntent, lastSlots, chinese);
            return plain == null || plain.isBlank() ? Optional.empty() : Optional.of(plain);
        }
        Matcher compare = METRIC_COMPARE.matcher(question.trim());
        if (compare.find()) {
            String left = compare.group(1);
            String right = compare.group(2);
            if (matchesStoredMetric(left, lastSlots) && matchesStoredMetric(right, lastSlots)) {
                return Optional.of(compareMetrics(left, right, ctxIntent, lastSlots, chinese));
            }
        }
        Matcher number = METRIC_NUMBER.matcher(question.trim());
        if (number.find()) {
            String value = number.group(1);
            if (matchesStoredMetric(value, lastSlots)) {
                return Optional.of(defineMetric(value, ctxIntent, lastSlots, chinese));
            }
            if (chinese && question.matches("(?is).*(?:商品|产品|货).*(?:是什么|啥).*" )
                    && matchesStoredMetric(value, lastSlots)) {
                return Optional.of(defineMetric(value, ctxIntent, lastSlots, chinese));
            }
        }
        return Optional.empty();
    }

    private static boolean matchesStoredMetric(String value, Map<String, String> slots) {
        if (value == null) {
            return false;
        }
        String normalized = value.replaceAll(",", "");
        for (String key : slots.keySet()) {
            if (!key.startsWith("ctx_") || SLOT_INTENT.equals(key)) {
                continue;
            }
            String stored = slots.get(key);
            if (stored != null && stored.replaceAll(",", "").equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static String metricKeyForValue(String value, Map<String, String> slots) {
        String normalized = value.replaceAll(",", "");
        for (Map.Entry<String, String> entry : slots.entrySet()) {
            if (!entry.getKey().startsWith("ctx_") || SLOT_INTENT.equals(entry.getKey())) {
                continue;
            }
            if (entry.getValue() != null && entry.getValue().replaceAll(",", "").equals(normalized)) {
                return entry.getKey();
            }
        }
        return "";
    }

    private static String defineMetric(
            String value, String intent, Map<String, String> slots, boolean chinese) {
        String key = metricKeyForValue(value, slots);
        if (chinese) {
            return switch (key) {
                case "ctx_total_skus" -> value + " 不是某一款商品，而是有效商品（SKU）总数：目录里当前跟踪、可售的商品种类数。";
                case "ctx_positive_skus" -> value + " 不是单个商品名称，而是目前有正库存的商品种类数：至少还有 1 件在手库存的 SKU 数量。";
                case "ctx_positive_units" -> value + " 是正库存件数合计（所有 SKU 的 on-hand 数量相加），不是商品种类数。";
                case "ctx_negative_skus" -> value + " 是库存为负的商品种类数，属于数据异常，需要核对库存记录。";
                case "ctx_tracked_skus" -> value + " 是跟踪库存的活跃 SKU 数。";
                case "ctx_zero_recorded_skus" -> value + " 是库存记录为 0 的商品种类数；有记录为 0，不等于一定要补货。";
                default -> value + " 是上一轮报表里的一个统计数字，不是商品名称。可以说「用大白话解释」或「" + value + " 和另一个数字的区别」。";
            };
        }
        return switch (key) {
            case "ctx_total_skus" -> value + " is not a product name. It is the total number of active SKUs in the catalogue.";
            case "ctx_positive_skus" -> value + " is not one product. It is how many SKUs currently have positive on-hand stock.";
            case "ctx_positive_units" -> value + " is the sum of positive on-hand units across SKUs, not a SKU count.";
            case "ctx_negative_skus" -> value + " is how many SKUs have negative stock — a data anomaly to review.";
            case "ctx_tracked_skus" -> value + " is the number of active tracked SKUs.";
            case "ctx_zero_recorded_skus" -> value + " is how many SKUs have a recorded zero quantity.";
            default -> value + " is a metric from the previous report, not a product name.";
        };
    }

    private static String compareMetrics(
            String left, String right, String intent, Map<String, String> slots, boolean chinese) {
        String leftKey = metricKeyForValue(left, slots);
        String rightKey = metricKeyForValue(right, slots);
        if (chinese) {
            if ("report_stock_summary".equals(intent)
                    && Set.of("ctx_total_skus", "ctx_positive_skus").contains(leftKey)
                    && Set.of("ctx_total_skus", "ctx_positive_skus").contains(rightKey)) {
                long total = parseLong(slots.get("ctx_total_skus"));
                long positive = parseLong(slots.get("ctx_positive_skus"));
                long gap = Math.max(0, total - positive - parseLong(slots.get("ctx_negative_skus")));
                return left + "（" + label(leftKey, true) + "）和 " + right + "（" + label(rightKey, true) + "）的区别：\n"
                        + "• " + total + " = 目录里有效 SKU 总数。\n"
                        + "• " + positive + " = 其中目前有正库存的 SKU 数。\n"
                        + "• 其余约 " + gap + " 种目前没有正库存（多为 0 或未显示在手），不等于都要补货。\n"
                        + "若要「要补多少种」，应问补货建议，而不是把总数当作补货种类。";
            }
            return left + "（" + label(leftKey, true) + "）和 " + right + "（" + label(rightKey, true) + "）来自上一轮不同统计口径，不能直接比大小决定补货；请分别理解每个指标的含义。";
        }
        return "Difference between " + left + " (" + label(leftKey, false) + ") and " + right
                + " (" + label(rightKey, false) + "): they are different inventory metrics from the last answer, not two product names. "
                + "Ask for replenishment if you need how many SKUs to order.";
    }

    private static String plainLanguage(String intent, Map<String, String> slots, boolean chinese) {
        if ("report_stock_summary".equals(intent)) {
            long total = parseLong(slots.get("ctx_total_skus"));
            long positive = parseLong(slots.get("ctx_positive_skus"));
            long units = parseLong(slots.get("ctx_positive_units"));
            long negative = parseLong(slots.get("ctx_negative_skus"));
            long noPositive = Math.max(0, total - positive - negative);
            if (chinese) {
                return "用大白话说上一轮库存概况：\n"
                        + "• 店里约有 " + total + " 种有效商品在目录里。\n"
                        + "• 其中 " + positive + " 种现在还有货（合计 " + units + " 件）。\n"
                        + "• " + negative + " 种库存为负（属异常，要核对）。\n"
                        + "• 大约 " + noPositive + " 种目前没有正库存，不等于都要进货。\n"
                        + "若关心「要补多少种」，请问「哪些商品需要补货」。";
            }
            return "In plain terms: " + total + " active SKUs in the catalogue; " + positive
                    + " have stock (" + units + " units total); " + negative
                    + " have negative stock; about " + noPositive
                    + " have no positive stock right now — that is not automatically a reorder list. "
                    + "Ask which items need restocking for replenishment counts.";
        }
        if ("report_inventory_health".equals(intent)) {
            if (chinese) {
                return "用大白话说：这是库存健康快照——分别统计有货、负库存、记录为 0、缺库存行的 SKU 数，不包含补货建议或库存金额。";
            }
            return "In plain terms: that was an inventory health snapshot — counts of SKUs with stock, negative stock, recorded zero, and missing rows. It is not replenishment advice.";
        }
        // Not a templated report: let the main assistant explain the previous answer
        // in plain language from the conversation history.
        return null;
    }

    private static String label(String key, boolean chinese) {
        if (chinese) {
            return switch (key) {
                case "ctx_total_skus" -> "有效 SKU 总数";
                case "ctx_positive_skus" -> "有正库存的 SKU 数";
                case "ctx_positive_units" -> "正库存件数";
                case "ctx_negative_skus" -> "负库存 SKU 数";
                case "ctx_tracked_skus" -> "跟踪库存 SKU 数";
                case "ctx_zero_recorded_skus" -> "记录为 0 的 SKU 数";
                default -> "报表指标";
            };
        }
        return switch (key) {
            case "ctx_total_skus" -> "total active SKUs";
            case "ctx_positive_skus" -> "SKUs with positive stock";
            case "ctx_positive_units" -> "positive units";
            case "ctx_negative_skus" -> "negative-stock SKUs";
            case "ctx_tracked_skus" -> "tracked SKUs";
            case "ctx_zero_recorded_skus" -> "recorded-zero SKUs";
            default -> "report metric";
        };
    }

    private static void putLong(Map<String, String> out, String key, Object value) {
        if (value == null) {
            return;
        }
        String plain = String.valueOf(value).trim();
        if (plain.isEmpty()) {
            return;
        }
        try {
            double numeric = Double.parseDouble(plain.replace(",", ""));
            out.put(key, String.valueOf((long) numeric));
        } catch (NumberFormatException ignored) {
            out.put(key, plain);
        }
    }

    private static long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            return (long) Double.parseDouble(value.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}