package com.orithos.modules.ai;

import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.context.StoreContextPack;
import com.orithos.modules.ai.report.ReportAdhocRouter;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds a source-backed first step to two requests that the legacy classifier
 * could only refuse or send to an advice page.
 *
 * <p>The generated step is deliberately narrow: it is accepted only when the
 * existing deterministic report router resolves it to a supported report. The
 * user's original wording is kept as the second step so privacy/capability
 * boundaries are still applied by the normal guard and advice response.</p>
 */
public final class AssistantGroundedQuestionPlanner {

    private static final String CHINESE_PERIOD_REGEX =
            "(?:最近|过去|近)\\s*(?:\\d+|[〇零一二两三四五六七八九十]+)\\s*(?:天|日|周|星期|礼拜|个月|月)"
                    + "|(?:上|本|这|下)(?:个)?(?:周|星期|礼拜|月)"
                    + "|昨天|昨日|前天|今天|今日"
                    + "|\\d{4}年\\d{1,2}月(?:\\d{1,2}[日号])?"
                    + "|\\d{1,2}月\\d{1,2}[日号]";
    private static final String ENGLISH_PERIOD_REGEX =
            "\\b(?:(?:the\\s+)?(?:last|past|previous|next|this)\\s+"
                    + "(?:(?:\\d+|[a-z]+(?:[- ][a-z]+)?)\\s+)?(?:days?|weeks?|months?|weekends?)|yesterday|today)\\b";
    private static final Pattern CHINESE_PERIOD = Pattern.compile(CHINESE_PERIOD_REGEX);
    private static final Pattern ENGLISH_PERIOD = Pattern.compile(ENGLISH_PERIOD_REGEX, Pattern.CASE_INSENSITIVE);
    private static final Pattern CJK = Pattern.compile("[\\u3400-\\u9fff]");

    private static final Pattern CHINESE_BUYER_PREFIX = Pattern.compile(
            "^\\s*(?:请问|那么|那|还有|另外)?[，,]?\\s*(" + CHINESE_PERIOD_REGEX + ")?\\s*"
                    + "(?:现在|目前|本店|这家店|我们店)?\\s*(?:有)?(?:多少|几)\\s*(?:个|位|名)?"
                    + "\\s*(?:人|顾客|客户|买家|客人|会员)"
                    + "\\s*(?:买了|买过|购买了|购买过|购买|买|消费过|消费了|消费)\\s*(.+?)"
                    + "\\s*[?？。.!！]*\\s*$");
    private static final Pattern CHINESE_BUYER_SUFFIX = Pattern.compile(
            "^\\s*(?:请问|那么|那|还有|另外)?[，,]?\\s*(.+?)"
                    + "\\s*(?:有|一共)?(?:多少|几)\\s*(?:个|位|名)?\\s*(?:人|顾客|客户|买家|客人|会员)"
                    + "\\s*(?:买了|买过|购买了|购买过|购买|买|消费过|消费了|消费)\\s*[?？。.!！]*\\s*$");
    private static final Pattern ENGLISH_BUYER_PREFIX = Pattern.compile(
            "(?i)^\\s*(?:please\\s+)?(?:how\\s+many|the\\s+number\\s+of)\\s+"
                    + "(?:people|persons|shoppers?|customers?|clients?|buyers?|patrons?|users?|members?|consumers?)\\s+"
                    + "(?:(?:have|had)\\s+)?(?:bought|purchased|ordered|buy|purchase|order)\\s+"
                    + "(?:the\\s+)?(.+?)\\s*[?.!]*\\s*$");
    /**
     * A punctuation-separated version of the two-clause screenshot question, e.g.
     * 「昨天卖得最好的商品是，有多少人买了这个商品？」. The legacy decomposer only
     * splits some coordinating words, so keep the supported ranking and the
     * pronoun reference as two ordered clauses here.
     */
    private static final Pattern CHINESE_RANKING_THEN_HEADCOUNT = Pattern.compile(
            "^\\s*(.+?)\\s*[，,；;]\\s*((?:又|另外|还有)?\\s*(?:有|一共)?\\s*(?:多少|几)\\s*"
                    + "(?:个|位|名)?\\s*(?:人|顾客|客户|买家|客人|会员)\\s*"
                    + "(?:买了|买过|购买了|购买过|购买|买|消费过|消费了|消费).+?)\\s*$");

    private static final Pattern COMPARISON = Pattern.compile(
            "(?i)对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|相比|比起|分别|各自|\\bcompare\\b|\\bversus\\b|\\bvs\\.?\\b|\\beach\\b|\\brespectively\\b");

    private AssistantGroundedQuestionPlanner() {}

    /**
     * Returns a compound plan for a supported first step, or {@code null} to
     * leave the existing classifier/guard path completely unchanged.
     */
    static AssistantQuestionDecomposer.Plan plan(String question, StoreContextPack pack) {
        if (question == null || question.isBlank()) {
            return null;
        }
        String original = question.trim();
        AssistantQuestionDecomposer.Plan buyer = buyerHeadcountPlan(original, pack);
        if (buyer != null) {
            return buyer;
        }
        return revenueAdvicePlan(original);
    }

    /**
     * "How many people bought yesterday's best seller?" can answer its supported
     * sales-ranking part first. The count itself remains with the existing
     * customer-linkage guard, which can now anchor to the first answer's product.
     */
    private static AssistantQuestionDecomposer.Plan buyerHeadcountPlan(String original, StoreContextPack pack) {
        if (CustomerQuestionScope.classify(original) != CustomerQuestionScope.Kind.BUYER_HEADCOUNT) {
            return null;
        }
        Matcher coordinated = CHINESE_RANKING_THEN_HEADCOUNT.matcher(original);
        if (coordinated.matches()) {
            AssistantQuestionDecomposer.Plan plan = validatedBuyerRankingPlan(
                    coordinated.group(1).trim(), coordinated.group(2).trim(), pack);
            if (plan != null) {
                return plan;
            }
        }
        String derived = deriveRankingQuestion(original);
        return validatedBuyerRankingPlan(derived, original, pack);
    }

    private static AssistantQuestionDecomposer.Plan validatedBuyerRankingPlan(
            String derived, String buyerQuestion, StoreContextPack pack) {
        if (derived == null || derived.isBlank()
                || CustomerQuestionScope.classify(derived) != null) {
            return null;
        }
        if (!AssistantQuestionDecomposer.hasExplicitTime(derived) && pack != null) {
            String from = pack.lastSlots().get("report_period_from");
            String to = pack.lastSlots().get("report_period_to");
            if (from != null && !from.isBlank() && to != null && !to.isBlank()) {
                derived = AssistantQuestionDecomposer.inheritPeriod(derived, from, to);
            }
        }
        if (!AssistantQuestionDecomposer.hasExplicitTime(derived)) {
            return null;
        }
        String route = ReportAdhocRouter.maybeOverride(derived, null);
        if (!"report_top_product".equals(route) && !"report_top_product_revenue".equals(route)) {
            return null;
        }
        return new AssistantQuestionDecomposer.Plan(List.of(derived, buyerQuestion), false);
    }

    private static String deriveRankingQuestion(String question) {
        String derived = null;
        Matcher prefix = CHINESE_BUYER_PREFIX.matcher(question);
        if (prefix.matches()) {
            String time = prefix.group(1);
            String desired = prefix.group(2);
            derived = time == null ? desired : time + desired;
        }
        if (derived == null) {
            derived = lastGroup(CHINESE_BUYER_SUFFIX, question);
        }
        if (derived == null) {
            derived = lastGroup(ENGLISH_BUYER_PREFIX, question);
        }
        if (derived == null) {
            return null;
        }
        derived = derived.replaceAll("[?？。.!！]+\\s*$", "").replaceAll("\\s+", " ").trim();
        return derived.isBlank() ? null : derived;
    }

    private static String lastGroup(Pattern pattern, String question) {
        Matcher matcher = pattern.matcher(question);
        return matcher.matches() ? matcher.group(1).trim() : null;
    }

    /**
     * "Give me purchasing advice based on the last week's revenue" previously
     * reached an advice page without consulting the sales ledger. Resolve one
     * explicit, non-comparative period into the existing daily sales report;
     * then answer the original advice request independently.
     */
    private static AssistantQuestionDecomposer.Plan revenueAdvicePlan(String original) {
        if (!WorkflowRouteRouter.isRevenueGroundedReplenishmentAdvice(original)
                || COMPARISON.matcher(original).find()) {
            return null;
        }
        String period = explicitPeriod(original);
        if (period == null) {
            return null;
        }
        String derived;
        if (CJK.matcher(original).find()) {
            derived = period + "每天的营业额是多少？";
        } else {
            derived = "What was the daily revenue for " + period + "?";
        }
        if (!"report_sales_by_day".equals(ReportAdhocRouter.maybeOverride(derived, null))) {
            return null;
        }
        return new AssistantQuestionDecomposer.Plan(List.of(derived, original), false);
    }

    private static String explicitPeriod(String question) {
        Matcher chinese = CHINESE_PERIOD.matcher(question);
        if (chinese.find()) {
            return chinese.group().trim();
        }
        Matcher english = ENGLISH_PERIOD.matcher(question);
        return english.find() ? english.group().trim() : null;
    }

    /**
     * A revenue-grounded advice request that does not name an exact period is
     * ambiguous about the requested result. Answer once with the two supported
     * choices instead of splitting it into separate clarification messages.
     */
    public static boolean needsRevenueAdviceClarification(String question) {
        return question != null && !question.isBlank()
                && WorkflowRouteRouter.isRevenueGroundedReplenishmentAdvice(question)
                && explicitPeriod(question) == null;
    }

    public static String revenueAdviceClarification(String question) {
        if (!needsRevenueAdviceClarification(question)) {
            return null;
        }
        if (CJK.matcher(question).find()) {
            return "这可以分两种看：① 查某段时间的每日营业额变化，请给出具体起止日期或直接说“最近一周”；"
                    + "② 打开补货建议，按近期销量、当前库存和交期估算，营业额本身不会直接换算成进货量。"
                    + "请选择一种，或直接问“看最近一周每天的营业额”或“打开补货建议”，我不会替你猜日期。";
        }
        return "There are two supported ways to help: (1) show daily revenue for a period you specify, or "
                + "(2) open replenishment suggestions estimated from recent sales, current stock and lead times. "
                + "Revenue is not converted directly into order quantities. Tell me which one you want and, "
                + "for revenue, give the dates; I will not guess the period.";
    }
}
