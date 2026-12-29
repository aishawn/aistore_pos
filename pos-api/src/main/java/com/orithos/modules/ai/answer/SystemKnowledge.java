package com.orithos.modules.ai.answer;

import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.replenishment.InventoryDailySnapshotService;
import com.orithos.modules.integration.shopfrontai.ShopfrontAiSyncService;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Source-backed answers about how the assistant and its synced data work.
 *
 * <p>These are not business metrics and must never be answered by the LLM from
 * memory. Each topic is declared once here with a stable id; the answer text is
 * generated on the server from the sync/retention constants so the wording
 * cannot drift from the code that implements the policy.</p>
 */
public final class SystemKnowledge {

    public static final String SALES_HISTORY_RETENTION = "data_policy_sales_history";

    public record Topic(String id, String purpose) {
    }

    public record Answer(String topicId, String answer, String source) {
    }

    private static final List<Topic> TOPICS = List.of(new Topic(
            SALES_HISTORY_RETENTION,
            "How long Orithos keeps synced sales history, the history start date it syncs back to, and what the "
                    + "90-day sales90d coverage target means (it is a readiness threshold, not a retention limit)"));

    private static final Pattern SALES_SCOPE = Pattern.compile(
            "(?is).*(?:\\bsales\\b|\\bsale\\b|\\brevenue\\b|\\bturnover\\b|销售|销量|营业额|营收|流水).*");
    private static final Pattern RETENTION_ASK = Pattern.compile(
            "(?is).*(?:存了?多久|保存了?多久|保留(?:了)?多久|留存(?:了)?多久|存几?年|存多少年|保存几?年|保存多少年"
                    + "|保留几?年|保留多少年|多久的|多少年的|几年的|保留期|保存期|留存期|保留多少|保存多少"
                    + "|retention|how\\s+long|how\\s+many\\s+years|how\\s+much\\s+history|keep\\b|kept\\b|stored|archive\\b"
                    + "|\\b(?:1|2|3|5|10|12|24|36)\\s*年|\\b(?:1|2|3|5|10|12|24|36)\\s*years?\\b).*");

    private SystemKnowledge() {
    }

    public static List<Topic> topics() {
        return TOPICS;
    }

    /** Deterministic match for a plain-language retention question. */
    public static Optional<Answer> answer(String question) {
        if (question == null || question.isBlank()) return Optional.empty();
        if (SALES_SCOPE.matcher(question).matches() && RETENTION_ASK.matcher(question).matches()) {
            return answerFor(SALES_HISTORY_RETENTION, AssistantResponseLanguage.containsChinese(question));
        }
        return Optional.empty();
    }

    /** Topic lookup used when the query planner selects a knowledge topic by id. */
    public static Optional<Answer> answerFor(String topicId, boolean chinese) {
        if (!SALES_HISTORY_RETENTION.equals(topicId)) return Optional.empty();
        return Optional.of(new Answer(SALES_HISTORY_RETENTION, salesHistoryRetention(chinese), "sync_policy"));
    }

    private static String salesHistoryRetention(boolean chinese) {
        int initialDays = ShopfrontAiSyncService.INITIAL_SALES_DAYS;
        int chunkDays = ShopfrontAiSyncService.HISTORY_CHUNK_DAYS;
        String start = ShopfrontAiSyncService.HISTORY_TARGET_START.toString();
        int snapshotDays = InventoryDailySnapshotService.RETENTION_DAYS;
        if (chinese) {
            return "不是的，销售记录没有 2 年的保存上限，也没有按 90 天自动删除的策略。"
                    + "Orithos 的销售历史同步目标是回溯到 " + start + "，并按 " + chunkDays + " 天一段分批回填；"
                    + "销售覆盖目标（sales90d）的 " + initialDays + " 天只是首次同步和“已就绪”的覆盖门槛，不是销售数据的保留期。"
                    + "另外，每日库存快照保留 " + snapshotDays + " 天。"
                    + "某个门店或日期现在能不能查到，取决于这一段 Shopfront 历史是否已经同步完成；"
                    + "如果还没回填到，我会说明缺口，不会用其他数字代替。"
                    + "数据来源：Orithos 同步配置与保留策略（代码常量）。";
        }
        return "No. Sales records do not have a 2-year storage cap and are not automatically deleted after 90 days. "
                + "The Orithos sales-history sync targets back to " + start + ", backfilled in " + chunkDays + "-day chunks. "
                + "The " + initialDays + " days used by the sales90d coverage target are only the initial-sync/readiness threshold, not a sales retention period. "
                + "Daily inventory snapshots are kept for " + snapshotDays + " days. "
                + "Whether a given store or date is queryable today depends on whether that Shopfront history segment has finished syncing; if it has not, the assistant will name the gap rather than substitute other numbers. "
                + "Source: Orithos sync configuration and retention policy (code constants).";
    }

    /** Manifest lines for the query-agent planner; ids are selected by the model, text is produced by the server. */
    public static String promptManifest() {
        StringBuilder out = new StringBuilder();
        for (Topic topic : TOPICS) {
            out.append("- ").append(topic.id()).append(": ").append(topic.purpose()).append('\n');
        }
        return out.toString();
    }
}
