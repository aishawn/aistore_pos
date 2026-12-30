package com.orithos.modules.ai.context;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Deterministic answers for questions about how fresh / up to date the data behind a
 * previous answer is ("昨天的数据什么时候更新的", "这些数字准吗",
 * "When was this data last updated?").
 *
 * <p>The answer only uses the provenance captured with the previous answer
 * ({@code ctx_data_as_of}, {@code ctx_data_source}, {@code ctx_data_status},
 * {@code ctx_period_from/to}, {@code ctx_time_zone}). It never promises a fixed
 * automatic refresh schedule, because none is guaranteed by the platform.</p>
 */
public final class DataFreshnessAnswer {

    private static final String DEFAULT_ZONE = "Australia/Melbourne";
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final Pattern FRESHNESS_QUESTION = Pattern.compile("(?is)(?:"
            + "(?:数据|数字|报表|结果|库存).{0,14}(?:什么时候|何时|几点|多久|最新|(?:更新|刷新|同步)(?:的|过|了|时间)?)"
            + "|(?:昨天|今天|刚才|上一轮|上面).{0,14}(?:数据|数字|报表|结果|库存).{0,18}(?:什么时候|何时|几点|更新|刷新|同步|最新)"
            + "|(?:这些|那些|上面的?|刚才的?|上一轮的?)(?:数字|数据|结果|报表|报告|库存|数|内容|说法).{0,8}"
            + "(?:准吗|准确吗|准不准|准确不准确|可靠吗|可信吗|真的吗|对吗|准|准确|可靠|可信|实时|最新|更新|刷新|什么时候|多久)"
            + "|^这个(?:数字|数据).{0,8}(?:准吗|准确吗|可靠吗|可信吗|对吗|实时|最新)"
            + "|\\bwhen\\s+(?:was|were|is|are|do|does).{0,40}(?:updated|refreshed|synced|last\\s+updated|"
            + "data|numbers|figures|report|stock)"
            + "|\\bhow\\s+(?:fresh|old|current|recent|up.?to.?date)\\s+(?:is|are)\\s+(?:this|the|these|that).{0,24}"
            + "(?:data|numbers|figures|report|results|stock|information)"
            + "|\\b(?:is|are)\\s+(?:this|these|the|that).{0,4}(?:data|numbers|figures|report|results|stock)"
            + ".{0,24}(?:fresh|current|up.?to.?date|accurate|reliable|real.?time|stale)"
            + "|\\bhow\\s+accurate\\s+are\\s+(?:these|those|the|this)"
            + ")");
    /** Retention / history-window questions ("数据存了多久", "how long do you keep sales data")
     * are about the data policy, not about how fresh the previous answer is. */
    private static final Pattern RETENTION_QUESTION = Pattern.compile("(?is)(?:"
            + "(?:数据|记录|历史记录|销售记录|交易|账|订单).{0,10}(?:保存|保留|留存|存储|存)(?:了|放)?(?:多久|多长时间|几年|几年了|多少年|几个月|多长时间了)"
            + "|(?:保存|保留|留存|存储)(?:期|期限|时长|多久|多长时间)"
            + "|\\bhow\\s+long\\s+(?:is|are|do|does|can|will|would|did)\\s+.{0,40}\\b(?:kept|retained|stored|saved|held|keep|retain|store|save|hold)\\b"
            + "|\\b(?:keep|retain|store|save|hold)\\b.{0,30}\\bhow\\s+long\\b"
            + ")");

    private DataFreshnessAnswer() {
    }

    public static boolean isFreshnessQuestion(String question) {
        if (question == null) return false;
        String trimmed = question.trim();
        if (RETENTION_QUESTION.matcher(trimmed).find()) return false;
        return FRESHNESS_QUESTION.matcher(trimmed).find();
    }

    /**
     * Builds a deterministic freshness answer from the previous answer's provenance.
     * Callers must check {@link #isFreshnessQuestion(String)} first.
     */
    public static String answer(String question, Map<String, String> lastSlots) {
        boolean chinese = containsChinese(question);
        String asOf = slot(lastSlots, "ctx_data_as_of");
        String source = slot(lastSlots, "ctx_data_source");
        String status = slot(lastSlots, "ctx_data_status");
        String periodFrom = slot(lastSlots, "ctx_period_from");
        String periodTo = slot(lastSlots, "ctx_period_to");
        String zone = slot(lastSlots, "ctx_time_zone");
        if (zone.isBlank()) zone = DEFAULT_ZONE;

        if (asOf.isBlank()) {
            return chinese
                    ? "我这边没有上一轮回答的数据截止时间记录，所以不能确认具体是几点更新的，也不会编造一个固定的自动更新时间。"
                            + "Orithos 报表在返回数据时会附带「数据截至 …（门店时区）」；如果这条回答里没有显示，请以报表页面上的生成/更新时间为准。"
                    : "I do not have a data-as-of timestamp recorded for the previous answer, so I cannot confirm a specific refresh time and will not invent one. "
                            + "Orithos reports show a data-as-of time (in the store time zone) when they return data; if this answer did not show one, use the generation/update time on the report page.";
        }

        String shownAsOf = formatAsOf(asOf, zone);
        String sourceLabel = sourceLabel(source, chinese);
        StringBuilder text = new StringBuilder();
        if (chinese) {
            text.append("上一轮回答的数据来自 ").append(sourceLabel)
                    .append("，数据截至 ").append(shownAsOf).append("（").append(zone).append("，门店当地时间）。");
            if (!periodFrom.isBlank() || !periodTo.isBlank()) {
                text.append("\n- 统计期间是 ").append(periodFrom).append(" 至 ").append(periodTo).append("。");
            }
            text.append("\n- 这不是实时刷新承诺：回答按门店数据库当时已记录的数据生成，库存和同步可能有延迟。");
            appendStatus(text, status, true);
        } else {
            text.append("The previous answer's data (").append(sourceLabel).append(")")
                    .append(" is current as of ").append(shownAsOf).append(" (").append(zone).append(", store local time).");
            if (!periodFrom.isBlank() || !periodTo.isBlank()) {
                text.append("\n- Reporting period: ").append(periodFrom).append(" to ").append(periodTo).append(".");
            }
            text.append("\n- No fixed live refresh is promised: answers are computed from what the store database had recorded at that time, and stock or sync may lag.");
            appendStatus(text, status, false);
        }
        return text.toString();
    }

    private static void appendStatus(StringBuilder text, String status, boolean chinese) {
        String normalized = status == null ? "" : status.trim().toLowerCase();
        if (normalized.isBlank()) return;
        switch (normalized) {
            case "incomplete" -> text.append(chinese
                    ? "\n- 数据质量标记为不完整，部分口径可能缺失，建议以报表页面核对。"
                    : "\n- The data is marked incomplete; some figures may be missing, so check the report page.");
            case "unavailable" -> text.append(chinese
                    ? "\n- 上一轮的数据源当时不可用。"
                    : "\n- A data source was unavailable for the previous answer.");
            case "no_data" -> text.append(chinese
                    ? "\n- 上一轮在该期间没有查到数据。"
                    : "\n- The previous answer found no data for that period.");
            default -> {
                // available
            }
        }
    }

    private static String sourceLabel(String source, boolean chinese) {
        if (source == null || source.isBlank()) {
            return chinese ? "Orithos 门店数据" : "Orithos store data";
        }
        String lower = source.toLowerCase();
        if (lower.contains("catalog")) {
            return chinese ? "Orithos 门店商品目录" : "Orithos store product catalogue";
        }
        return chinese ? "Orithos 门店数据" : "Orithos store data";
    }

    static String formatAsOf(String raw, String zoneId) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        ZoneId zone;
        try {
            zone = ZoneId.of(zoneId);
        } catch (RuntimeException invalidZone) {
            zone = ZoneId.of(DEFAULT_ZONE);
        }
        try {
            Instant instant = Instant.parse(value);
            return DISPLAY.format(instant.atZone(zone));
        } catch (RuntimeException ignored) {
            // fall through to local date-time parsing
        }
        try {
            LocalDateTime local = LocalDateTime.parse(value);
            return DISPLAY.format(local);
        } catch (RuntimeException ignored) {
            return value;
        }
    }

    private static String slot(Map<String, String> slots, String key) {
        if (slots == null) return "";
        String value = slots.get(key);
        return value == null ? "" : value.trim();
    }

    private static boolean containsChinese(String text) {
        return text != null && text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }
}
