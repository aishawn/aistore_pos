package com.orithos.modules.ai.customer;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fail-closed guard for customer-directory wording that is not implemented
 * reliably yet. A parsed request must never be answered by dropping a filter,
 * reversing a negation, or ignoring a product qualifier.
 */
public final class CustomerDirectoryGuard {

    public enum Reason {
        NUMERIC_CONDITION("customer_directory_numeric_clarify"),
        NEGATED_OR_INACTIVE_PURCHASE("customer_directory_inactive_clarify"),
        ATTRIBUTE_CONDITION("customer_directory_attribute_clarify"),
        PRODUCT_SCOPED_RANKING("customer_directory_product_scope_clarify");

        private final String fastPathId;

        Reason(String fastPathId) {
            this.fastPathId = fastPathId;
        }

        public String fastPathId() {
            return fastPathId;
        }
    }

    private static final Pattern NUMERIC_CONDITION = Pattern.compile(
            "(?is)(?:超过|高于|大于|低于|小于|少于|多于|至少|至多|不低于|不高于|大于等于|小于等于|>=|<=|>|<)"
                    + "\\s*(?:A\\$|\\$|￥|¥|aud)?\\s*\\d"
                    + "|\\d+(?:\\.\\d+)?\\s*(?:元|块|分|件|次|天|个月)?\\s*(?:以上|以下|以内|及以上|及以下|或以上|或以下)"
                    + "|\\b(?:over|above|more\\s+than|less\\s+than|under|below|at\\s+least|at\\s+most|greater\\s+than|"
                    + "fewer\\s+than|no\\s+more\\s+than|no\\s+less\\s+than|>=|<=|>|<)\\s*(?:aud|a\\$|\\$)?\\s*\\d");

    private static final Pattern NEGATED_OR_INACTIVE_PURCHASE = Pattern.compile(
            "(?is)(?:没|未|没有|不曾|从未|好久没|很久没|长期没|好久未|很久未|长期未|从未曾|不常|不来|不再)"
                    + ".{0,8}(?:购买|买过|买|消费|下单|光顾|到店)"
                    + "|(?:没有|无|没)(?:购买|消费|下单)(?:记录|过|的客户)"
                    + "|\\b(?:not|never|no|hasn'?t|haven'?t|hadn'?t|without|don'?t|doesn'?t|didn'?t|stopped)\\b"
                    + ".{0,16}\\b(?:purchas(?:e|ed|ing)|buy|bought|order(?:ed|ing)?|shop(?:ped|ping)?|visit(?:ed|ing)?)\\b"
                    + "|\\b(?:inactive|dormant|churn(?:ed|ing)?|lapsed)\\s+(?:customers?|buyers?|clients?)\\b");

    private static final Pattern ATTRIBUTE_FILTER = Pattern.compile(
            "(?is)(?:本月|这个月|当月|下个月|下月|这个月|今天|今日|本周|这周|今年|去年).{0,6}(?:生日|出生|过生日)"
                    + "|(?:生日|出生).{0,6}(?:在本月|在这个月|在当月|在下月|是本月|是下月|今天|今日|本周|这周|今年)"
                    + "|\\bbirthday\\b.{0,12}\\b(?:this|next|current)\\s+month\\b"
                    + "|(?:本月|这个月|当月|今年|上周|本周|最近).{0,8}(?:新增|新注册|加入|注册|创建).{0,4}(?:客户|顾客|用户|会员)"
                    + "|(?:新增|新注册|新加入|新创建)(?:的)?(?:客户|顾客|用户|会员)"
                    + "|(?:属于|是|为|等于|不等于|排除|除了|只(?:看|要|查|有)?|仅(?:看|要|查|有)?|按).{0,8}"
                    + "(?:客户组|分组|会员等级|等级|group|tier|vip)"
                    + "|(?:客户组|分组|会员等级|等级|group|tier).{0,5}(?:是|为|等于|不等于|=|不是|属于)"
                    + "|(?:有|没有|无|还欠|尚有|存在|缺少).{0,6}(?:欠款|欠账|余额|积分|信用额度|忠诚度|点数)"
                    + "|(?:欠款|欠账|余额|积分|信用额度|额度).{0,5}(?:超过|高于|大于|低于|小于|最多|最高|排行|排名|为|是)"
                    + "|(?:订阅|同意|拒绝|接收|接受).{0,8}(?:营销|市场|促销|推广).{0,4}(?:邮件|信息)"
                    + "|(?:营销|市场).{0,4}(?:已订阅|未订阅|订阅|退出|opt.?in|opt.?out)"
                    + "|\\b(?:subscribed|unsubscribed|opted[ -]?in|opted[ -]?out|marketing opt[ -]?in|marketing opt[ -]?out)\\b"
                    + "|(?:住在|居住在|位于|邮编|哪个城市|哪个区|哪个州|住在哪个|所在城市|所在区|地址(?:是|为|在|包含|含有)|post\\s*code|postcode|suburb|which\\s+city|which\\s+suburb)"
                    + "|\\b(?:live|lives|living|located)\\s+in\\b"
                    + "|\\b(?:postcode|post\\s*code|suburb|city|address)\\s+(?:is|equals|contains)\\b"
                    + "|(?:姓名|名字|客户名称|公司|编号|代码|性别|生日|出生日期|会员等级|客户分组|分组|积分|欠款|余额|"
                    + "信用额度|电话|手机号?|邮箱|地址|创建时间|更新时间|name|company|gender|birthday|phone|mobile|"
                    + "email|address|group|points?|owing|balance|limit).{0,6}"
                    + "(?:是|为|等于|不等于|不是|包含|含有|以|开头|结尾|在|属于|叫|叫做|匹配|大于|小于|超过|低于|高于|"
                    + "starts?\\s+with|ends?\\s+with|contains?|equals?|\\bis\\b|\\bare\\b|\\bunder\\b|\\bover\\b|\\babove\\b|\\bbelow\\b)");

    private static final Pattern PRODUCT_BEFORE_RANKING = Pattern.compile(
            "(?is)(?:客户|顾客|用户|会员|消费者|买家|客人)[^，。！？?]{0,14}?"
                    + "(?:购买|消费|买|花)(?:了|过|的)?([^，。！？?]{0,12}?)(?:最多|最高|排行|排名)");

    private static final Set<String> GENERIC_RANKING_OBJECTS = Set.of(
            "", "得", "的", "了", "过", "东西", "货品", "货物", "物品", "商品", "产品",
            "钱", "金额", "花费", "消费", "购买", "次数", "笔数", "数量", "订单", "订单数");

    private static final Pattern ENGLISH_PRODUCT_SCOPE = Pattern.compile(
            "(?is)\\btop\\s+(?:\\d+\\s+)?(?:customers?|clients?|buyers?|shoppers?|spenders?|members?)"
                    + "\\s+(?:by|for|in)\\s+([^?.!,;]+)");
    private static final Pattern ENGLISH_GENERIC_RANKING_OBJECT = Pattern.compile(
            "(?is)^(?:spend(?:ing)?|sales(?:\\s+(?:amount|value))?|revenue|value|order(?:s|\\s+count)?|"
                    + "purchas(?:e|es|ing)(?:\\s+count)?|transactions?|units?|items?|products?)(?:\\s+(?:this|last|past)\\b.*)?$");

    private CustomerDirectoryGuard() {}

    public static Optional<Reason> check(String question, CustomerDirectoryQuestion query) {
        if (question == null || query == null) return Optional.empty();
        if (isNegatedOrInactivePurchase(question)) {
            return Optional.of(Reason.NEGATED_OR_INACTIVE_PURCHASE);
        }
        if (NUMERIC_CONDITION.matcher(question).find()) {
            return Optional.of(Reason.NUMERIC_CONDITION);
        }
        if (query.mode() != CustomerDirectoryQuestion.Mode.SPECIFIC
                && hasAttributeFilter(question, query)) {
            return Optional.of(Reason.ATTRIBUTE_CONDITION);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS
                && hasProductScopedRanking(question, query)) {
            return Optional.of(Reason.PRODUCT_SCOPED_RANKING);
        }
        return Optional.empty();
    }

    static boolean isNegatedOrInactivePurchase(String question) {
        return question != null && NEGATED_OR_INACTIVE_PURCHASE.matcher(question).find();
    }

    public static String message(Reason reason, boolean chinese) {
        return switch (reason) {
            case NUMERIC_CONDITION -> chinese
                    ? "目前还不能按金额、数量或天数阈值筛选客户。为避免把未筛选的名单当成结果，我没有执行这条查询。可以改问“列出所有客户的欠款/积分/生日”，或指定客户姓名查看。"
                    : "Numeric customer filters (for example owing over 100 or points above 500) are not supported yet. I did not run this query because returning an unfiltered list would be misleading. Ask to list a field for all customers or name a customer instead.";
            case NEGATED_OR_INACTIVE_PURCHASE -> chinese
                    ? "目前还不能筛选“没购买”或“一段时间未购买”的客户，我不会把它当成“最近购买客户”来回答。可以改问最近购买客户，或指定客户查看最近购买日期。"
                    : "I cannot reliably filter customers who have not purchased or have been inactive for a period yet. I will not turn that into a recent-buyer answer. Ask for recent buyers or name a customer to see their last purchase date.";
            case ATTRIBUTE_CONDITION -> chinese
                    ? "目前还不能按生日月份、分组、注册时间、欠款/积分、地址或营销订阅等条件筛选客户。为避免返回未筛选的名单，我没有执行这条查询。可以先问“列出所有客户的生日/分组”等字段，或指定客户查看完整资料。"
                    : "I cannot filter customers reliably by birthday month, group, signup date, owing/points, address or marketing subscription yet. I did not run this query because an unfiltered list would be misleading. List a field for all customers or name a customer to view their profile instead.";
            case PRODUCT_SCOPED_RANKING -> chinese
                    ? "目前还不能按某个商品或品类给客户排行，我不会改用全店客户排行来回答。请改问“哪些客户买过某个商品”或查看该商品的销售排行。"
                    : "I cannot yet rank customers for a specific product or category. I will not substitute an all-store customer ranking. Ask which customers bought a named product, or use the product sales ranking instead.";
        };
    }

    private static boolean hasAttributeFilter(String question, CustomerDirectoryQuestion query) {
        EnumSet<CustomerField> fields = query.fields();
        boolean hasAttributeField = fields.stream().anyMatch(field ->
                field != CustomerField.ORDER_COUNT
                        && field != CustomerField.TOTAL_SPENT
                        && field != CustomerField.LAST_PURCHASE);
        return hasAttributeField && ATTRIBUTE_FILTER.matcher(question).find();
    }

    private static boolean hasProductScopedRanking(String question, CustomerDirectoryQuestion query) {
        Matcher zh = PRODUCT_BEFORE_RANKING.matcher(question);
        while (zh.find()) {
            String object = zh.group(1) == null ? "" : zh.group(1).trim();
            object = object.replaceAll("^[得了过的\\s]+|[得了过的\\s]+$", "").trim();
            if (!GENERIC_RANKING_OBJECTS.contains(object)) return true;
        }
        Matcher en = ENGLISH_PRODUCT_SCOPE.matcher(question);
        if (en.find()) {
            String object = en.group(1).trim();
            if (!ENGLISH_GENERIC_RANKING_OBJECT.matcher(object).matches()) return true;
        }
        return false;
    }
}
