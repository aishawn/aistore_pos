package com.orithos.modules.ai.customer;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses product-scoped customer questions and a named customer's purchase
 * history. The parser only selects bounded fields; product names are resolved
 * against the store's own catalogue by the reader.
 */
public final class CustomerActivityQuestionParser {

    private static final List<Pattern> PRODUCT_TOP_PATTERNS = List.of(
            Pattern.compile("(?is)(?:客户|顾客|用户|会员|消费者|买家|客人|人|谁)[^，。！？?]{0,12}?"
                    + "(?:购买|消费|买|花|喝)(?:了|过|的|得)?\\s*([^，。！？?]{0,24}?)\\s*(?:最多|最高|排行|排名)"),
            Pattern.compile("(?is)(?:最近|近期|过去|近)?[^，。！？?]{0,10}?"
                    + "(?:购买|消费|买|花|喝)(?:了|过|的|得)?\\s*([^，。！？?]{0,24}?)\\s*(?:最多|最高|排行|排名)"
                    + "(?:的)?(?:前\\s*\\d{1,3}\\s*(?:位|名|个)?的?)?(?:客户|顾客|用户|会员|消费者|买家|客人|人)")
    );

    private static final List<Pattern> PRODUCT_TOP_ENGLISH = List.of(
            Pattern.compile("(?is)\\b(?:who|which\\s+(?:customer|client|buyer|shopper|member|user))\\s+"
                    + "(?:has\\s+|have\\s+)?(?:bought|purchased|ordered)\\s+(?:the\\s+)?most\\s+(.+?)[?.!]*$"),
            Pattern.compile("(?is)\\b(?:who|which\\s+(?:customer|client|buyer|shopper|member|user))\\s+"
                    + "(?:has\\s+|have\\s+)?(?:bought|purchased|ordered)\\s+(.+?)\\s+(?:the\\s+)?most\\b"),
            Pattern.compile("(?is)\\b(?:who|which\\s+(?:customer|client|buyer|shopper|member|user))\\s+"
                    + "(?:has\\s+|have\\s+)?(?:spent|spend)\\s+(?:the\\s+)?most\\s+(?:on\\s+)?(.+?)[?.!]*$")
    );

    private static final Pattern BUYERS_ZH_SUBJECT = Pattern.compile(
            "(?is)(?:哪些(?:客户|顾客|用户|会员|消费者|买家|客人|人)?|哪个(?:客户|顾客|用户|会员|消费者|买家|客人|人)?|"
                    + "哪位(?:客户|顾客|用户|会员|消费者|买家|客人|人)?|哪几位(?:客户|顾客|用户|会员|消费者|买家|客人|人)?|"
                    + "谁|哪些人|什么(?:客户|顾客|用户|会员|消费者|买家|客人|人)?|有没有(?:客户|顾客|用户|会员|人)?)"
                    + "[^，。！？?]{0,10}?(?:买过|购买过|购买了|买了|购买|消费过|消费|下过单|下单过|下单|喝过|喝)"
                    + "\\s*([^，。！？?]{1,32}?)(?:的(?:客户|顾客|用户|会员|消费者|买家|客人)|[？?。!！]|$)");

    private static final Pattern BUYERS_ZH_VERB_FIRST = Pattern.compile(
            "(?is)^(?:最近|近期|刚刚|上个月|上月|本月|这个月|本周|今年|去年|昨天|今天|\\d+\\s*(?:天|周|个月))?\\s*"
                    + "(?:买过|购买过|购买了|买了|购买|消费过|消费|下过单|下单过|下单|喝过|喝)"
                    + "\\s*([^，。！？?]{1,32}?)\\s*的(?:客户|顾客|用户|会员|消费者|买家|客人)"
                    + "(?:有哪些|是谁|是哪些|有哪些人)?[？?。!！]*$");

    private static final List<Pattern> BUYERS_ENGLISH = List.of(
            Pattern.compile("(?is)\\b(?:which|what)\\s+(?:customers?|clients?|buyers?|users?|members?|people)\\s+"
                    + "(?:have\\s+|had\\s+)?(?:bought|purchased|ordered)\\s+(.+?)[?.!]*$"),
            Pattern.compile("(?is)\\bwho\\s+(?:has\\s+|have\\s+)?(?:bought|purchased|ordered)\\s+([^?.!]+?)[?.!]*$"),
            Pattern.compile("(?is)\\b(?:customers?|clients?|buyers?|users?|members?|people)\\s+who\\s+"
                    + "(?:have\\s+|had\\s+)?(?:bought|purchased|ordered)\\s+([^?.!]+?)[?.!]*$"),
            Pattern.compile("(?is)\\b(?:customers?|clients?|buyers?)\\s+(?:who\\s+)?(?:bought|purchased|ordered)\\s+([^?.!]+?)[?.!]*$")
    );

    private static final Pattern HISTORY_TRIGGER_ZH = Pattern.compile(
            "(?is)(?:(?:最近|近期|上次|上个月|上月|本月|这个月|本周|这周|今年|去年|昨天|今天)?\\s*的?\\s*"
                    + "(?:购买了?什么(?:商品|东西)?|买了什么(?:商品|东西)?|买过什么(?:商品|东西)?|"
                    + "买了哪些(?:商品|东西)?|购买了哪些(?:商品|东西)?|买过哪些(?:商品|东西)?|"
                    + "购买记录|购买明细|购买历史|消费记录|消费明细|消费历史|订单记录|订单明细|订单历史|"
                    + "历史订单|最近订单|最近购买记录|最近一次购买|下单记录|下单明细|发票记录))");

    private static final Pattern HISTORY_TRIGGER_EN = Pattern.compile(
            "(?is)(?:what\\s+(?:did|has|have)\\s+.+?\\s+(?:buy|bought|purchase|purchased|order|ordered)(?:\\s+(?:recently|lately))?\\b"
                    + "|(?:recent\\s+|latest\\s+)?(?:purchases?|purchase\\s+history|orders?|order\\s+history|buying\\s+history|"
                    + "transaction\\s+history|what\\s+they\\s+bought))[?.!]*$");

    private static final Pattern HISTORY_DIRECT_EN = Pattern.compile(
            "(?is)^(?:what|which)\\s+(?:items?|products?)?\\s*(?:did|has|have)\\s+"
                    + "(.+?)\\s+(?:buy|bought|purchase|purchased|order|ordered)(?:\\s+(?:recently|lately))?[?.!]*$");

    private static final Pattern HISTORY_LIMIT = Pattern.compile(
            "(?is)(?:最近|最新|近|latest|last|recent)\\s*(\\d{1,2})\\s*(?:笔|条|单|次|orders?|items?|purchases?|transactions?)"
                    + "|(?:前|first|top)\\s*(\\d{1,2})\\s*(?:笔|条|单|orders?|items?|purchases?)");

    private static final Pattern TRAILING_PRODUCT_NOUN = Pattern.compile(
            "(?is)\\s*(?:这个|这款|那款|那种|这些|那些)?(?:商品|产品|东西)\\s*$");
    private static final Pattern LEADING_MEASURE = Pattern.compile(
            "^(?:瓶|罐|箱|盒|包|支|杯|件|个|提|打)\\s*(?=\\S)");
    private static final Pattern TOP_SPEND_SUFFIX = Pattern.compile(
            "(?is)^(.+?)(?:的)?(?:消费金额|花费金额|消费额|花钱|花费|金额|钱|销售额|sales\\s*amount|spend|spent|revenue)\\s*$");
    private static final Pattern TOP_ORDERS_SUFFIX = Pattern.compile(
            "(?is)^(.+?)(?:的)?(?:购买次数|购买笔数|次数|笔数|订单数|单数|orders?|times|order\\s*count)\\s*$");
    private static final Pattern TOP_UNITS_SUFFIX = Pattern.compile(
            "(?is)^(.+?)(?:的)?(?:数量|件数|瓶数|units?)\\s*$");

    private static final List<String> GENERIC_OBJECTS = List.of(
            "", "得", "的", "了", "过", "东西", "货品", "货物", "物品", "商品", "产品",
            "钱", "金额", "花费", "消费", "购买", "次数", "笔数", "数量", "订单", "订单数",
            "什么", "哪些", "哪个", "多少", "这个", "那个", "这些", "那些", "什么商品", "哪些商品",
            "什么产品", "哪些产品", "什么货", "什么东西", "the most", "most", "things", "items", "products",
            "stuff", "anything", "something", "what", "which", "the", "a", "an", "this", "that", "of", "on"
    );

    private CustomerActivityQuestionParser() {}

    public static Optional<CustomerActivityQuestion> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String question = raw.trim().replaceAll("\\s+", " ");
        if (CustomerDirectoryGuard.isNegatedOrInactivePurchase(question)) return Optional.empty();

        Optional<CustomerActivityQuestion> top = parseProductTop(question);
        if (top.isPresent()) return top;
        Optional<String> buyers = parseBuyersProduct(question);
        if (buyers.isPresent()) {
            int limit = defaultLimit(CustomerDirectoryQuestionParser.limitHint(question), 50);
            return Optional.of(new CustomerActivityQuestion(
                    CustomerActivityQuestion.Kind.CUSTOMERS_BY_PRODUCT, buyers.get(), null,
                    CustomerActivityQuestion.Metric.UNITS,
                    CustomerDirectoryQuestionParser.periodHint(question), limit));
        }
        Optional<String> historyCustomer = parsePurchaseHistoryCustomer(question);
        if (historyCustomer.isPresent()) {
            int limit = parseHistoryLimit(question);
            return Optional.of(new CustomerActivityQuestion(
                    CustomerActivityQuestion.Kind.CUSTOMER_PURCHASE_HISTORY, null, historyCustomer.get(),
                    CustomerActivityQuestion.Metric.UNITS,
                    CustomerDirectoryQuestionParser.periodHint(question), limit));
        }
        return Optional.empty();
    }

    private static Optional<CustomerActivityQuestion> parseProductTop(String question) {
        for (Pattern pattern : PRODUCT_TOP_PATTERNS) {
            Matcher matcher = pattern.matcher(question);
            if (!matcher.find()) continue;
            TopObject parsed = topObject(matcher.group(1));
            if (parsed == null) continue;
            CustomerActivityQuestion.Metric metric = parsed.metric();
            if (metric == CustomerActivityQuestion.Metric.UNITS) metric = metricFromQuestion(question);
            CustomerDirectoryQuestion.Period period = CustomerDirectoryQuestionParser.periodHint(question);
            if (period == null && CustomerDirectoryQuestionParser.mentionsRecent(question)) {
                period = new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, 30);
            }
            int limit = defaultLimit(CustomerDirectoryQuestionParser.limitHint(question), 10);
            return Optional.of(new CustomerActivityQuestion(
                    CustomerActivityQuestion.Kind.TOP_BUYERS_BY_PRODUCT, parsed.term(), null,
                    metric, period, limit));
        }
        for (Pattern pattern : PRODUCT_TOP_ENGLISH) {
            Matcher matcher = pattern.matcher(question);
            if (!matcher.find()) continue;
            String term = cleanProductTerm(matcher.group(1));
            if (!isUsableProductTerm(term)) continue;
            CustomerActivityQuestion.Metric metric =
                    question.matches("(?is).*\\b(?:spent|spend)\\b.*")
                            ? CustomerActivityQuestion.Metric.SPEND : metricFromQuestion(question);
            CustomerDirectoryQuestion.Period period = CustomerDirectoryQuestionParser.periodHint(question);
            if (period == null && CustomerDirectoryQuestionParser.mentionsRecent(question)) {
                period = new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.LAST_DAYS, 30);
            }
            int limit = defaultLimit(CustomerDirectoryQuestionParser.limitHint(question), 10);
            return Optional.of(new CustomerActivityQuestion(
                    CustomerActivityQuestion.Kind.TOP_BUYERS_BY_PRODUCT, term, null,
                    metric, period, limit));
        }
        return Optional.empty();
    }

    private static Optional<String> parseBuyersProduct(String question) {
        Matcher subject = BUYERS_ZH_SUBJECT.matcher(question);
        if (subject.find()) {
            String term = cleanProductTerm(subject.group(1));
            if (isUsableProductTerm(term)) return Optional.of(term);
        }
        Matcher verbFirst = BUYERS_ZH_VERB_FIRST.matcher(question);
        if (verbFirst.find()) {
            String term = cleanProductTerm(verbFirst.group(1));
            if (isUsableProductTerm(term)) return Optional.of(term);
        }
        for (Pattern pattern : BUYERS_ENGLISH) {
            Matcher matcher = pattern.matcher(question);
            if (!matcher.find()) continue;
            String term = cleanProductTerm(matcher.group(1));
            if (isUsableProductTerm(term)) return Optional.of(term);
        }
        return Optional.empty();
    }

    private static Optional<String> parsePurchaseHistoryCustomer(String question) {
        Matcher direct = HISTORY_DIRECT_EN.matcher(question);
        if (direct.find()) {
            String candidate = CustomerDirectoryQuestionParser.cleanCustomerNameCandidate(direct.group(1));
            if (candidate != null) return Optional.of(candidate);
        }
        Matcher trigger = HISTORY_TRIGGER_ZH.matcher(question);
        int start = -1;
        if (trigger.find()) start = trigger.start();
        Matcher english = HISTORY_TRIGGER_EN.matcher(question);
        int englishStart = english.find() ? english.start() : -1;
        if (englishStart >= 0 && (start < 0 || englishStart < start)) start = englishStart;
        if (start <= 0) return Optional.empty();
        String candidate = CustomerDirectoryQuestionParser.cleanCustomerNameCandidate(
                question.substring(0, start));
        if (candidate == null || candidate.isBlank()) return Optional.empty();
        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\b(?:customers?|clients?|buyers?|users?|members?|people|who|which|what)\\b.*")) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }

    private static TopObject topObject(String raw) {
        if (raw == null) return null;
        String value = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim();
        CustomerActivityQuestion.Metric metric = null;
        Matcher spend = TOP_SPEND_SUFFIX.matcher(value);
        Matcher orders = TOP_ORDERS_SUFFIX.matcher(value);
        Matcher units = TOP_UNITS_SUFFIX.matcher(value);
        if (spend.matches()) { metric = CustomerActivityQuestion.Metric.SPEND; value = spend.group(1); }
        else if (orders.matches()) { metric = CustomerActivityQuestion.Metric.ORDERS; value = orders.group(1); }
        else if (units.matches()) { metric = CustomerActivityQuestion.Metric.UNITS; value = units.group(1); }
        String term = cleanProductTerm(value);
        if (!isUsableProductTerm(term)) return null;
        return new TopObject(term, metric == null ? CustomerActivityQuestion.Metric.UNITS : metric);
    }

    private static CustomerActivityQuestion.Metric metricFromQuestion(String question) {
        if (question.matches("(?is).*(?:消费金额|花费|花钱|金额|spent|spend|revenue|sales\\s+value).*")) {
            return CustomerActivityQuestion.Metric.SPEND;
        }
        if (question.matches("(?is).*(?:次数|笔数|订单数|orders?|transactions?|times).*")) {
            return CustomerActivityQuestion.Metric.ORDERS;
        }
        return CustomerActivityQuestion.Metric.UNITS;
    }

    private static String cleanProductTerm(String raw) {
        if (raw == null) return "";
        String term = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim();
        term = term.replaceAll("^[\\p{Punct}\\s，。！？、：；“”\"'（）()]+|[\\p{Punct}\\s，。！？、：；“”\"'（）()]+$", "").trim();
        term = term.replaceFirst("(?is)^(?:的|了|过|得)\\s*", "");
        term = term.replaceAll("(?is)\\s*(?:的)?\\s*$", "").trim();
        term = TRAILING_PRODUCT_NOUN.matcher(term).replaceFirst("").trim();
        term = LEADING_MEASURE.matcher(term).replaceFirst("").trim();
        term = term.replaceFirst("(?is)\\s+(?:today|yesterday|this\\s+(?:week|month|year)|"
                + "last\\s+(?:week|month|year)|past\\s+\\d+\\s+(?:days?|weeks?|months?|years?))$", "").trim();
        term = term.replaceAll("\\s+", " ");
        return term;
    }

    private static boolean isUsableProductTerm(String term) {
        if (term == null || term.isBlank() || term.length() > 60) return false;
        String lower = term.toLowerCase(Locale.ROOT);
        if (GENERIC_OBJECTS.contains(lower)) return false;
        if (lower.startsWith("什么") || lower.startsWith("哪些") || lower.startsWith("哪个")
                || lower.startsWith("多少") || lower.startsWith("是否") || lower.startsWith("有没有")) return false;
        if (lower.contains("最多") || lower.contains("最高") || lower.contains("排行")
                || lower.contains("排名") || lower.contains("最常") || lower.contains("最喜欢")) return false;
        if (lower.matches("^(?:the\\s+)?(?:most|least|best|worst)(?:\\s+.*)?$")) return false;
        if (!term.matches(".*[\\p{L}\\p{N}].*")) return false;
        return true;
    }

    private static int parseHistoryLimit(String question) {
        Matcher matcher = HISTORY_LIMIT.matcher(question);
        if (matcher.find()) {
            String value = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            try {
                return Math.max(1, Math.min(50, Integer.parseInt(value)));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 20;
    }

    private static int defaultLimit(Integer explicit, int fallback) {
        return explicit == null ? fallback : Math.max(1, Math.min(50, explicit));
    }

    private record TopObject(String term, CustomerActivityQuestion.Metric metric) {}
}
