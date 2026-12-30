package com.orithos.modules.ai;

import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.context.FollowUpSupport;
import com.orithos.modules.ai.report.ReportPeriodResolver;
import com.orithos.modules.ai.report.RelativePeriodComparison;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits one spoken/typed turn into independently answerable questions without asking a model.
 *
 * <p>The splitter is deliberately conservative: it only accepts explicit sentence/list
 * boundaries, coordinated time/metric frames, and short contextual follow-ups. Anything that
 * may be a comparison, an action request, or an enumeration stays on the existing single-question
 * path. Minimum decomposition matters: sales plus gross profit belongs to one report and is not
 * split into two requests.</p>
 */
public final class AssistantQuestionDecomposer {

    static final int MAX_QUESTIONS = 4;
    private static final int MAX_EXPANSION_DEPTH = 6;

    private static final String TIME_TERM_REGEX = String.join("|",
            "the\\s+day\\s+before\\s+yesterday", "day\\s+before\\s+yesterday",
            "last\\s+night", "this\\s+morning", "tonight",
            "(?:last|past|previous)\\s+(?:\\d+|[a-z]+(?:[- ][a-z]+)?)\\s+(?:days?|weeks?)",
            "last\\s+weekend", "this\\s+weekend", "previous\\s+weekend",
            "this\\s+week", "last\\s+week", "next\\s+week", "this\\s+month", "last\\s+month",
            "yesterday", "today", "the\\s+day\\s+before", "previous\\s+day",
            "大前天", "前天", "昨天", "昨日", "昨晚", "昨夜", "今天", "今日", "今晚",
            "上周末", "上个周末", "上上个周末", "本周末", "这个周末",
            "本周", "这周", "本星期", "这个星期", "这星期",
            "上周", "上星期", "上个星期", "上礼拜", "上个礼拜",
            "本月", "这个月", "这月", "上个月", "上月", "下个月",
            "(?:最近|近|过去)\\s*(?:\\d+|[〇零一二两三四五六七八九十]+)\\s*(?:天|日|周|星期|礼拜)",
            "\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}",
            "\\d{1,2}/\\d{1,2}/\\d{4}",
            "\\d{1,2}月\\d{1,2}[日号]",
            "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|"
                    + "aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "[\\s,./-]+\\d{1,2}(?:st|nd|rd|th)?(?:[\\s,./-]+\\d{4})?",
            "\\d{1,2}(?:st|nd|rd|th)?[\\s,./-]+"
                    + "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|"
                    + "aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "(?:[\\s,./-]+\\d{4})?");
    private static final Pattern TIME_TERM = Pattern.compile(
            "(?i)(?<![a-z])(?:" + TIME_TERM_REGEX + ")(?![a-z])");
    private static final Pattern TIME_COORDINATOR_GAP = Pattern.compile(
            "(?is)^(?:[\\s,，、和及与跟同&]+|\\s*(?:and|以及|还有)\\s*)$");
    private static final Pattern TIME_ONLY_FOLLOW_UP = Pattern.compile(
            "(?is)^(?:那|还有|and\\s+|what\\s+about\\s+|how\\s+about\\s+)?\\s*"
                    + "(?:" + TIME_TERM_REGEX + ")\\s*(?:的)?\\s*(?:呢|吗|啊|多少|怎么样|如何|怎样)?$");
    private static final Pattern EXPLICIT_VAGUE_TIME = Pattern.compile(
            "(?i)最近|近期|近来|这段时间|最近一段时间|\\blately\\b|\\brecently\\b|"
                    + "现在|目前|当前|\\bnow\\b|\\bcurrently\\b|\\bcurrent\\b");
    private static final Pattern LIVE_STOCK_CUE = Pattern.compile(
            "(?i)库存|存货|补货|进货|订货|备货|缺货|断货|采购|"
                    + "\\binventory\\b|\\bstock\\b|slow[- ]?moving|dead\\s+stock|滞销|卖不动");

    private static final String METRIC_REGEX = String.join("|",
            "gross\\s+profit", "gross\\s+margin", "average\\s+order\\s+value",
            "average\\s+ticket", "average\\s+sale", "average\\s+transaction\\s+value",
            "units?\\s+sold", "unit\\s+sales", "quantity\\s+sold", "unit\\s+volume",
            "revenue", "sales", "turnover", "takings", "income", "cash\\s*flow", "profit", "aov",
            "transactions", "orders", "ticket\\s+count", "transaction\\s+count", "number\\s+of\\s+(?:transactions|orders|tickets)",
            "inventory\\s+value", "stock\\s+value",
            "平均每单", "平均客单价", "平均订单价值", "客单价", "营业额", "销售额", "销售收入",
            "销售金额", "营收", "流水", "进账", "收入", "毛利", "毛利润", "利润", "销量",
            "销售量", "售出件数", "销售件数", "件数", "成交笔数", "交易笔数", "交易数", "订单数",
            "订单量", "成交单数", "订单数量", "单数", "多少单", "几单", "多少笔", "几笔",
            "库存值", "库存金额", "存货价值", "库存总价值", "库存价值");
    private static final Pattern METRIC = Pattern.compile(
            "(?i)(?<![a-z])(?:" + METRIC_REGEX + ")(?![a-z])");
    private static final Pattern METRIC_COORDINATOR_GAP = Pattern.compile(
            "(?is)^(?:[\\s,，、和及与跟同/／&]+|\\s*(?:and|plus|以及|还有|再加上|加上)\\s*)$");
    private static final Pattern QTY_METRIC = Pattern.compile(
            "(?i)^(?:units?\\s+sold|unit\\s+sales|quantity\\s+sold|unit\\s+volume|销量|销售量|售出件数|销售件数|件数)$");
    private static final Pattern AOV_METRIC = Pattern.compile(
            "(?i)^(?:average\\s+order\\s+value|average\\s+ticket|average\\s+sale|"
                    + "average\\s+transaction\\s+value|aov|transactions|orders|平均每单|平均客单价|"
            + "平均订单价值|客单价|成交笔数|交易笔数|交易数|订单数|订单量|成交单数|订单数量|"
                    + "单数|多少单|几单|多少笔|几笔|ticket\\s+count|transaction\\s+count|"
                    + "number\\s+of\\s+(?:transactions|orders|tickets))$");
    private static final Pattern TICKET_COUNT_METRIC = Pattern.compile(
            "(?i)^(?:ticket\\s+count|transaction\\s+count|number\\s+of\\s+(?:transactions|orders|tickets)|"
                    + "transactions|orders|成交单数|订单数量|单数|多少单|几单|多少笔|几笔|"
                    + "成交笔数|交易笔数|交易数|订单数|订单量)$");
    private static final Pattern EXPLICIT_RESPECTIVELY = Pattern.compile("(?i)\\brespectively\\b");
    private static final Pattern COMPARATIVE = Pattern.compile(
            "(?is)(?:哪个|哪一种|哪一款|哪款|哪一类|哪类|谁|哪一个).{0,12}(?:更高|更多|更好|更畅销|"
                    + "更受欢迎|更大|更强|最(?:高|多|好|畅销|受欢迎|大|强)|(?:更)?(?:高|多|好|低|少))|"
                    + "(?i)\\bwhich\\b.{0,30}\\b(?:higher|better|more|lower|less|bigger|stronger|greater|"
                    + "outsell\\w*|sold\\s+more|sells\\s+more)\\b|"
                    + "(?i)\\b(?:higher|better|greater)\\s+than\\b|"
                    + "(?i)\\b(?:compared?\\s+(?:to|with)|versus|vs\\.?)\\b|"
                    + "(?:相比|对比|比较|比起).{0,30}(?:如何|怎么样|哪个|谁|更高|更多|更好|高多少|多多少|增长|下降|差多少)|"
                    + "(?:销量|销售额|营业额|利润|毛利|客单价|件数|成交|订单).{0,18}比.{0,18}"
                    + "(?:更高|更多|更好|高|多|好|低|少|高多少|多多少|增长|下降|差多少|贵|便宜)");

    private static final Pattern ANALYTICAL_CUE = Pattern.compile(
            "(?is)销量|销售(?:额|收入|金额|情况|表现)?|营业额|营收|流水|进账|收入|毛利|利润|"
                    + "生意|业绩|经营(?:情况|表现)?|"
                    + "客单价|平均每单|订单(?:数|量|几个)?|交易|成交|件数|售出|卖出|卖了|卖得|卖的|"
                    + "多少单|几单|多少笔|几笔|最好卖|最畅销|最热卖|最受欢迎|冠军|排名|排行|滞销|卖不动|库存|"
                    + "进货|补货|订货|备货|缺货|断货|采购|"
                    + "(?i)\\b(?:sales|revenue|profit|margin|turnover|takings|income|cash\\s*flow|"
                    + "sold|seller|sellers|aov|tickets?|best[- ]sell(?:er|ing)|top[- ]sell(?:er|ing)|"
                    + "top\\s+(?:\\d+|one|two|three|four|five|ten)\\b|top\\s+(?:product|products|item|items|seller|sellers)|"
                    + "ranking|ranked|"
                    + "most popular|units?|quantity|average\\s+(?:order|ticket|sale)|transactions?|"
                    + "orders?|inventory|stock|dead\\s+stock|slow[- ]moving)\\b|"
                    + "(?i)\\bhow\\s+did\\s+(?:we|sales|trade)\\s+do\\b|"
                    + "(?i)\\bhow\\s+much\\s+did\\s+we\\s+(?:make|take|sell)\\b");
    private static final Pattern INTERROGATIVE_CUE = Pattern.compile(
            "(?is)多少|几(?:个|款|件|瓶|罐|种|家|天|周|月|单|笔|次|位)?|如何|怎么样|怎样|"
                    + "什么|啥|哪一个|哪一位|哪一件|哪一瓶|哪几个|哪几款|哪几种|哪个|哪款|哪一种|哪类|哪些|哪里|谁|"
                    + "为什么|为何|呢|吗|有没有|是不是|是否|能不能|可不可以|可否|"
                    + "(?i)\\b(?:what|which|who|when|where|why|how|is|are|was|were|do|does|did|"
                    + "can|could|will|would|should|any|show|list|tell|give)\\b");
    private static final Pattern CONTEXT_FOLLOW_UP = Pattern.compile(
            "(?is)^(?:那|还有|再看|换成|换|再(?:看|查)?|只(?:看|要|查)?|"
                    + "给(?:我)?(?:看|查)?|\\band\\b|\\bwhat\\s+about\\b|\\bhow\\s+about\\b|"
                    + "\\bonly\\b|\\bfilter(?:ed)?\\s+to\\b).{1,32}"
                    + "(?:呢|吗|啊|[?？])?$");
    private static final Pattern BARE_FILTER_FOLLOW_UP = Pattern.compile(
            "(?is)^(?:那|还有)?\\s*(?:啤酒|红酒|白葡萄酒|葡萄酒|威士忌|零食|饮料|汽水|苹果酒|白酒|可乐|软饮|烈酒|洋酒|"
                    + "beer|wine|whisky|snacks?|soft\\s+drinks?|cider|cola|drinks?)"
                    + "(?:类|类商品)?\\s*(?:呢|吗|的|吧|[?？])?$");

    private static final Pattern LEADING_FILLER = Pattern.compile(
            // “这个商品/这个产品/这个货/这个酒” is a concrete anaphor, not
            // conversational filler. Removing 这个 used to hide the product
            // reference from deterministic follow-up routing.
            "(?is)^(?:嗯+|呃+|额+|啊+|哦+|唉+|哎+|噢+|喂+|那个啥|那个|这个(?!月|星期|周|礼拜|商品|产品|货|酒)|就是(?:说)?|"
                    + "好的|好吧|行吧|对了|請問(?:一下)?|请问(?:一下)?|"
                    + "麻烦(?:你)?(?:帮我)?(?:查一下|查查|查下|看一下|看下|看看|告诉我)?|"
                    + "帮我(?:看看|查查|查一下|查一查|查下|看一下|看下)?|"
                    + "能不能告诉我|可以告诉我|能否告诉我|你可以告诉我|请告诉我|告诉我|给我(?:说下|讲下|讲讲|查下|查一下)|"
                    + "查一下|查查|查下|看一下|看下|看看|我想(?:知道|问一下|问下)?|想问(?:一下)?|问一下|"
                    + "\\bwould\\s+you\\b|\\bcould\\s+you\\b|\\bcan\\s+you\\b|\\bwill\\s+you\\b|"
                    + "\\btell\\s+me\\b|\\bshow\\s+me\\b|\\bgive\\s+me\\b|\\blet\\s+me\\s+know\\b|"
                    + "\\bi(?:'d|\\s+would)?\\s+like\\s+to\\s+know\\b|\\bi\\s+want\\s+to\\s+know\\b|"
                    + "um+|uh+|well|okay|ok|so|please|hey|"
                    + "\\b(?:please\\s+)?(?:also\\s+)?(?:tell\\s+me|show\\s+me)\\b)[，,、:\\s]*");
    private static final Pattern LEADING_CONNECTOR = Pattern.compile(
            "(?is)^(?:另外(?:再)?|此外|同时|还有一个(?:问题)?|还有(?!多少|几)|以及|"
                    + "顺便(?:问一下|问下|问一句|问问|问|看一下|看下|看看|帮我查一下|帮我查下|查一下|查下)?|"
                    + "然后(?:再)?|接着|再者|再问(?:一下|下)?|又(?:问(?:一下|下)?|想知道|想问)?|"
                    + "再帮我(?:看看|查一下|查下|查查)|"
                    + "再告诉我|顺便告诉我|另一个问题|第二(?:个)?问题(?:是)?|对了(?:还有)?|"
                    + "and\\s+also\\b|also\\b|furthermore\\b|moreover\\b|additionally\\b|besides\\b|on\\s+top\\s+of\\s+that\\b|"
                    + "plus\\b|and\\s+then\\b|and\\b|what\\s+about\\b|how\\s+about\\b|while\\s+you(?:'re|\\s+are)\\s+at\\s+it\\b|by\\s+the\\s+way\\b|btw\\b)"
                    + "[，,、:\\s]*");
    private static final Pattern LEADING_LIST_MARKER = Pattern.compile(
            "(?is)^(?:[\\u2460-\\u2473\\u2776-\\u2793\\u24EA-\\u24FF]\\s*|"
                    + "\\d{1,2}[.)、．]\\s+|[-–—*•·●○▪◦★☆]+\\s+|"
                    + "第[一二三四五六七八九十\\d]+(?:个问题|个点|点|条|项)?[，,、:：.．\\s]+|"
                    + "(?:首先|其次|再次|最后|另外)[，,、:：\\s]+)");
    private static final Pattern EDGE_DECORATION = Pattern.compile(
            "^[\\s\\p{So}\\p{Sk}\\p{Cf}•·●○▪◦★☆♦◆◇▶►➤➣✓✔✅❌❗❓]+|"
                    + "[\\s\\p{So}\\p{Sk}\\p{Cf}•·●○▪◦★☆♦◆◇▶►➤➣✓✔✅❌❗❓]+$");
    private static final Pattern TRAILING_DISCOURSE = Pattern.compile(
            "(?is)(?:呀|啊|吧|哦|哈|嘛|啦|呐|来着|嗯)+$");
    private static final Pattern TRAILING_POLITENESS = Pattern.compile(
            "(?is)(?:[，,、\\s]*(?:谢谢(?:你)?|感谢|多谢|thanks?|thank\\s+you|please))+[.!?。！？]*$");
    private static final Pattern SPOKEN_QUESTION_END = Pattern.compile(
            "(?is)(?:多少(?:钱|件|瓶|罐|盒|箱|个|款|种|家|单|笔|次|位|天|周|月|年)?|"
                    + "几(?:个|款|件|瓶|罐|种|家|单|笔|次|位|天|周|月|年)?|如何|怎么样|怎样|"
                    + "什么|哪个|哪一个|哪款|哪些|谁|为什么|为何|是否|有没有|是不是|"
                    + "卖得最好|卖得最多|卖得好|最畅销|最热卖|最受欢迎|最抢手|最走俏|"
                    + "呢|吗|好吗|行吗)(?:呀|啊|吧|哦|哈|嘛|啦|呐|来着|嗯)*$");
    private static final Pattern SPOKEN_CLAUSE_START = Pattern.compile(
            "(?is)^(?:[\\u2460-\\u2473\\u2776-\\u2793\\u24EA-\\u24FF\\p{So}\\p{Sk}\\p{Pc}]+\\s*)*"
                    + "(?:" + TIME_TERM_REGEX + "|现在|目前|当前|"
                    + "库存(?:值|金额|价值|总价值|数量)?|营业额|销售额|销售收入|销售金额|营收|流水|进账|收入|"
                    + "毛利|毛利润|利润|销量|销售量|售出件数|销售件数|件数|客单价|平均客单价|平均每单|"
                    + "订单(?:数|量)?|成交(?:多少笔|几笔|单数|笔数)?|交易(?:数|笔数)?|"
                    + "卖(?:了|出|掉|得|的).*?|最畅销|最热卖|最受欢迎|哪款|哪个|哪类|哪种|哪些|谁|什么|"
                    + "还有|另外|同时|顺便|然后|一共|总共|合计)");
    /**
     * A clause that ends in a conjunction is only half of a sentence (for
     * example "…没卖出去，但" + "还有库存"). Splitting there loses the
     * contrast and can turn the second half into an unrelated navigation
     * request.
     */
    private static final Pattern DANGLING_CONJUNCTION = Pattern.compile(
            "(?is)(?:以及|并且|而且|同时|但(?:是)?|不过|可是|然而|而|还有|或者|或|和|与|跟|\\b(?:and|but|or|yet|while|although|though)\\b)\\s*$");
    private static final Pattern CJK = Pattern.compile("[\\u3400-\\u9fff]");
    private static final Pattern WHITESPACE = Pattern.compile("[\\u3000\\s]+");

    private AssistantQuestionDecomposer() {}

    public record Plan(List<String> questions, boolean truncated) {
        public Plan {
            questions = questions == null ? List.of() : List.copyOf(questions);
        }

        public boolean compound() {
            return questions.size() >= 2;
        }
    }

    /**
     * Returns two or more complete questions only when decomposition is high-confidence.
     * A single-element plan means "use the existing single-question path unchanged".
     */
    public static Plan plan(String question) {
        if (question == null || question.isBlank()) {
            return new Plan(List.of(), false);
        }
        String original = question.trim();
        String canonical = normalizeTraditional(original);
        LinkedHashSet<String> questions = new LinkedHashSet<>();
        for (String sentence : splitSentences(canonical)) {
            String candidate = cleanClause(sentence);
            if (candidate.isBlank() || isFiller(candidate)) {
                continue;
            }
            if (!looksAnalytical(candidate)) {
                return new Plan(List.of(original), false);
            }
            for (String expanded : expand(candidate, 0)) {
                String clause = cleanClause(expanded);
                if (clause.isBlank() || isFiller(clause)) {
                    continue;
                }
                if (!looksAnalytical(clause)) {
                    return new Plan(List.of(original), false);
                }
                questions.add(clause);
            }
        }
        if (questions.isEmpty()) {
            return new Plan(List.of(original), false);
        }
        if (questions.size() == 1) {
            // A recognised coordinated frame may have been rewritten into one report
            // (sales + gross profit). Let the normal single-question path use that wording.
            return new Plan(List.of(questions.iterator().next()), false);
        }
        List<String> all = new ArrayList<>(questions);
        boolean truncated = all.size() > MAX_QUESTIONS;
        if (truncated) {
            all = new ArrayList<>(all.subList(0, MAX_QUESTIONS));
        }
        return new Plan(all, truncated);
    }

    /**
     * Adds the previous sub-answer's resolved business-date range to a clause that did not
     * specify a period. Existing contextual follow-ups such as "那只看啤酒呢" are left intact
     * for {@link FollowUpSupport}; they rely on the carried intent/slots rather than a date token.
     */
    public static String inheritPeriod(String clause, String from, String to) {
        if (clause == null || clause.isBlank() || from == null || from.isBlank()
                || to == null || to.isBlank() || hasExplicitTime(clause)
                || isContextualFollowUp(clause) || LIVE_STOCK_CUE.matcher(clause).find()) {
            return clause == null ? "" : clause.trim();
        }
        boolean chinese = containsCjk(clause);
        String prefix;
        if (from.equals(to)) {
            prefix = chinese ? from + " " : "On " + from + ", ";
        } else {
            prefix = chinese ? "从" + from + "到" + to + " " : "From " + from + " to " + to + ", ";
        }
        return prefix + clause.trim();
    }

    static boolean hasExplicitTime(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return TIME_TERM.matcher(text).find() || EXPLICIT_VAGUE_TIME.matcher(text).find()
                || ReportPeriodResolver.mentionsMonthPeriod(text);
    }

    static boolean isContextualFollowUp(String text) {
        if (text == null) {
            return false;
        }
        String value = cleanClause(text);
        return FollowUpSupport.isLimitOnlyFollowUp(value)
                || TIME_ONLY_FOLLOW_UP.matcher(value).matches()
                || BARE_FILTER_FOLLOW_UP.matcher(value).matches()
                || CONTEXT_FOLLOW_UP.matcher(value).matches();
    }

    private static List<String> expand(String segment, int depth) {
        if (depth >= MAX_EXPANSION_DEPTH) {
            return List.of(segment);
        }
        // A comparison between two named relative periods is one question. Splitting it
        // into one clause per period would bypass the relative-period comparison guard
        // and answer each period separately (or not at all).
        if (RelativePeriodComparison.looksLikePeriodComparison(segment)) {
            return List.of(segment);
        }
        if (EXPLICIT_RESPECTIVELY.matcher(segment).find()) {
            // "revenue and AOV for yesterday and today respectively" pairs two lists;
            // a Cartesian split would answer four questions the user did not ask.
            return List.of(segment);
        }
        List<String> conjunctionParts = splitAtInterrogativeConjunctions(segment);
        if (conjunctionParts.size() > 1) {
            return flattenExpanded(conjunctionParts, depth + 1);
        }
        List<String> commaParts = splitAtQuestionCommas(segment);
        if (commaParts.size() > 1) {
            return flattenExpanded(commaParts, depth + 1);
        }
        List<String> spokenParts = splitSpokenBoundaries(segment);
        if (spokenParts.size() > 1) {
            return flattenExpanded(spokenParts, depth + 1);
        }
        List<String> timeVariants = expandCoordinatedTimes(segment);
        if (timeVariants.size() > 1) {
            return flattenExpanded(timeVariants, depth + 1);
        }
        List<String> metricVariants = expandCoordinatedMetrics(segment);
        if (metricVariants.size() > 1) {
            return flattenExpanded(metricVariants, depth + 1);
        }
        if (metricVariants.size() == 1 && !metricVariants.getFirst().equals(segment)) {
            return metricVariants;
        }
        List<String> connectorParts = splitAtConnectors(segment);
        if (connectorParts.size() > 1
                && connectorParts.stream().allMatch(part -> looksAnalytical(cleanClause(part)))) {
            return flattenExpanded(connectorParts, depth + 1);
        }
        return List.of(segment);
    }

    private static List<String> flattenExpanded(List<String> parts, int depth) {
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            out.addAll(expand(part, depth));
        }
        return out;
    }

    private static List<String> splitSentences(String text) {
        String value = text.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            boolean boundary = ch == '\n' || ch == '?' || ch == '？' || ch == '!' || ch == '！'
                    || ch == ';' || ch == '；' || ch == '。' || ch == '…'
                    || isEnclosedNumber(ch) && i > start && !value.substring(start, i).isBlank();
            if (!boundary && ch == '.') {
                boolean ellipsis = (i > 0 && value.charAt(i - 1) == '.')
                        || (i + 1 < value.length() && value.charAt(i + 1) == '.');
                boolean listMarkerDot = i > start && value.substring(start, i).trim().matches("\\d{1,2}");
                boolean followedBySpace = i + 1 >= value.length() || Character.isWhitespace(value.charAt(i + 1));
                boolean betweenDigits = i > 0 && i + 1 < value.length()
                        && Character.isDigit(value.charAt(i - 1)) && Character.isDigit(value.charAt(i + 1));
                boolean nextStartsSentence = i + 1 >= value.length()
                        || Character.isWhitespace(value.charAt(i + 1)) || containsCjk(value.substring(i + 1, Math.min(value.length(), i + 4)));
                boundary = ellipsis || followedBySpace && !betweenDigits && nextStartsSentence && !listMarkerDot;
            }
            if (!boundary) {
                continue;
            }
            String piece = cleanClause(value.substring(start, i));
            if (!piece.isBlank()) {
                out.add(piece);
            }
            while (i + 1 < value.length()) {
                char next = value.charAt(i + 1);
                if (next == '?' || next == '？' || next == '!' || next == '！' || next == '。'
                        || next == '.' || next == '…') {
                    i++;
                } else if (Character.isWhitespace(next)) {
                    i++;
                } else {
                    break;
                }
            }
            start = i + 1;
        }
        if (start < value.length()) {
            String tail = cleanClause(value.substring(start));
            if (!tail.isBlank()) {
                out.add(tail);
            }
        }
        return out;
    }

    private static boolean isEnclosedNumber(char ch) {
        return ch >= '\u2460' && ch <= '\u2473'
                || ch >= '\u2776' && ch <= '\u2793'
                || ch >= '\u24EA' && ch <= '\u24FF';
    }

    private static List<String> splitAtConnectors(String segment) {
        List<String> parts = new ArrayList<>();
        int cursor = 0;
        int searchFrom = 0;
        while (searchFrom < segment.length()) {
            int boundary = findConnectorBoundary(segment, searchFrom);
            if (boundary < 0) {
                break;
            }
            String before = segment.substring(cursor, boundary).trim();
            int connectorEnd = connectorEnd(segment, boundary);
            if (connectorEnd > boundary && DANGLING_CONJUNCTION.matcher(cleanClause(before)).find()) {
                // "没卖出去，但还有库存" is one availability condition. The
                // additive-looking "还有" after 但 is not a new question.
                searchFrom = connectorEnd;
                continue;
            }
            if (!before.isBlank()) {
                parts.add(before);
            }
            if (connectorEnd <= boundary) {
                break;
            }
            cursor = connectorEnd;
            searchFrom = connectorEnd;
        }
        if (parts.isEmpty()) {
            return List.of(segment);
        }
        String tail = segment.substring(cursor).trim();
        if (!tail.isBlank()) {
            parts.add(tail);
        }
        return parts.size() > 1 ? parts : List.of(segment);
    }

    private static int findConnectorBoundary(String segment, int from) {
        Pattern[] patterns = {CN_QUESTION_CONNECTOR, EN_QUESTION_CONNECTOR};
        int best = -1;
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(segment);
            matcher.region(from, segment.length());
            if (matcher.find() && matcher.start() > 0
                    && (best < 0 || matcher.start() < best)) {
                best = matcher.start();
            }
        }
        return best;
    }

    private static int connectorEnd(String segment, int boundary) {
        int best = boundary;
        for (Pattern pattern : new Pattern[]{CN_QUESTION_CONNECTOR, EN_QUESTION_CONNECTOR}) {
            Matcher matcher = pattern.matcher(segment);
            matcher.region(boundary, segment.length());
            if (matcher.lookingAt()) {
                best = Math.max(best, matcher.end());
            }
        }
        return best;
    }

    /**
     * "以及/同时/并且" can join either list items or complete questions. Split here only when
     * both sides are already full analytical questions; list roles are left to the time/metric
     * coordinators.
     */
    private static List<String> splitAtInterrogativeConjunctions(String segment) {
        Matcher matcher = INTERROGATIVE_CONJUNCTION.matcher(segment);
        List<String> rawParts = new ArrayList<>();
        int cursor = 0;
        while (matcher.find()) {
            if (matcher.start() == 0 || matcher.end() >= segment.length()) {
                continue;
            }
            rawParts.add(segment.substring(cursor, matcher.start()));
            cursor = matcher.end();
        }
        if (rawParts.isEmpty()) {
            return List.of(segment);
        }
        rawParts.add(segment.substring(cursor));
        List<String> cleaned = new ArrayList<>();
        for (String raw : rawParts) {
            String part = cleanClause(raw);
            if (part.isBlank() || !looksAnalytical(part) || !looksInterrogative(part)) {
                return List.of(segment);
            }
            cleaned.add(part);
        }
        return cleaned.size() > 1 ? cleaned : List.of(segment);
    }

    private static final Pattern CN_QUESTION_CONNECTOR = Pattern.compile(
            "(?is)(?:[，,;；、]\\s*)?(?:"
                    + "另外(?:再)?|此外|同时|顺便(?:问一下|问下|问一句|问问|问|看一下|看下|看看|帮我查一下|帮我查下|查一下|查下)?|"
                    + "然后(?:再)?|接着|再者|再问(?:一下|下)?|"
                    + "又(?:问(?:一下|下)?|想知道|想问)?(?=(?:有|多少|几|谁|什么|哪|怎么|如何|是否|可以|能|会|要|还))|"
                    + "再帮我(?:看看|查一下|查下|查查)|再告诉我|"
                    + "还有一个(?:问题)?|另一个问题|第二(?:个)?问题(?:是)?|对了(?:还有)?|"
                    + "还有(?!多少|几)(?=哪|谁|什|怎|多|有|能|是|卖|昨|今|前|库|现|营|销|毛|客|平|订|交|件|上|这|本|大|一共|总)"
                    + ")(?:[，,：:\\s]+|(?=[\\u3400-\\u9fff]))");
    private static final Pattern EN_QUESTION_CONNECTOR = Pattern.compile(
            "(?is)(?:[,;]\\s*)?(?:\\band\\s+also\\b|\\balso\\b|\\bplus\\b|\\bin\\s+addition\\b|"
                    + "\\badditionally\\b|\\bfurthermore\\b|\\bmoreover\\b|\\bbesides\\b|"
                    + "\\bon\\s+top\\s+of\\s+that\\b|\\bwhile\\s+you(?:'re|\\s+are)\\s+at\\s+it\\b|"
                    + "\\bby\\s+the\\s+way\\b|\\bbtw\\b|\\band\\s+then\\b|\\band\\b|"
                    + "\\bwhat\\s+about\\b|\\bhow\\s+about\\b)\\s+"
                    + "(?=(?:what|which|who|when|where|why|how|did|do|does|was|were|is|are|can|"
                    + "could|will|would|should|any|show|give|tell|list|please|also|what's|how's|"
                    + "today|yesterday|this|next|last|the|best|top|average|total|inventory)\\b)");
    private static final Pattern INTERROGATIVE_CONJUNCTION = Pattern.compile(
            "(?is)\\s*(?:[，,]\\s*)?(?:以及|并且|而且|同时)\\s*");

    private static List<String> splitAtQuestionCommas(String segment) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        boolean strict = false;
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (ch != ',' && ch != '，' && ch != '、' && ch != '/' && ch != '／' && ch != '|' && ch != '｜') {
                continue;
            }
            strict |= ch != ',' && ch != '，';
            String piece = cleanClause(segment.substring(start, i));
            if (!piece.isBlank()) {
                parts.add(piece);
            }
            start = i + 1;
        }
        String tail = cleanClause(segment.substring(start));
        if (!tail.isBlank()) {
            parts.add(tail);
        }
        boolean strictSeparator = strict;
        if (parts.size() < 2
                || parts.stream().anyMatch(part -> !looksAnalytical(part) || !looksInterrogative(part)
                || strictSeparator && !ANALYTICAL_CUE.matcher(part).find())) {
            return List.of(segment);
        }
        return parts;
    }

    /**
     * Recovers clause boundaries from ASR text that omitted punctuation, e.g.
     * "昨天销量怎么样营业额多少". A split is accepted only when the left side ends with a
     * question cue and the right side is itself an interrogative analytical clause.
     */
    private static List<String> splitSpokenBoundaries(String segment) {
        if (!containsCjk(segment)) {
            return List.of(segment);
        }
        List<String> pieces = new ArrayList<>();
        int start = 0;
        for (int i = start + 1; i < segment.length(); i++) {
            Matcher candidate = SPOKEN_CLAUSE_START.matcher(segment);
            candidate.region(i, segment.length());
            if (!candidate.lookingAt()) {
                continue;
            }
            String left = cleanClause(segment.substring(start, i));
            if (left.isBlank() || DANGLING_CONJUNCTION.matcher(left).find()
                    || !looksAnalytical(left) || !SPOKEN_QUESTION_END.matcher(left).find()) {
                continue;
            }
            String right = cleanClause(segment.substring(i));
            if (right.isBlank() || !looksAnalytical(right) || !looksInterrogative(right)) {
                continue;
            }
            if (startsWithSameMetricFamily(left, right)) {
                continue;
            }
            pieces.add(left);
            start = i;
        }
        if (pieces.isEmpty()) {
            return List.of(segment);
        }
        String tail = cleanClause(segment.substring(start));
        if (!tail.isBlank()) {
            pieces.add(tail);
        }
        return pieces.size() > 1 ? pieces : List.of(segment);
    }

    private static boolean startsWithSameMetricFamily(String left, String right) {
        LinkedHashSet<String> leftFamilies = new LinkedHashSet<>();
        Matcher leftMetrics = METRIC.matcher(left);
        while (leftMetrics.find()) {
            leftFamilies.add(metricFamily(leftMetrics.group()));
        }
        if (leftFamilies.size() != 1) {
            return false;
        }
        Matcher rightMetrics = METRIC.matcher(right);
        if (!rightMetrics.find()) {
            return false;
        }
        String prefix = right.substring(0, rightMetrics.start())
                .replaceAll("[\\s\\p{So}\\p{Sk}\\p{Cf}]+", "");
        return prefix.isEmpty() && leftFamilies.contains(metricFamily(rightMetrics.group()));
    }

    private static List<String> expandCoordinatedTimes(String segment) {
        if (COMPARATIVE.matcher(segment).find()) {
            return List.of(segment);
        }
        List<Span> matches = new ArrayList<>();
        Matcher matcher = TIME_TERM.matcher(segment);
        while (matcher.find()) {
            matches.add(new Span(matcher.start(), matcher.end(), matcher.group()));
        }
        for (int i = 0; i + 1 < matches.size(); i++) {
            List<Span> run = new ArrayList<>();
            run.add(matches.get(i));
            int j = i + 1;
            while (j < matches.size()) {
                String gap = segment.substring(run.get(run.size() - 1).end(), matches.get(j).start());
                if (!TIME_COORDINATOR_GAP.matcher(gap).matches()) {
                    break;
                }
                run.add(matches.get(j));
                j++;
            }
            if (run.size() < 2) {
                continue;
            }
            int runStart = run.getFirst().start();
            int runEnd = run.getLast().end();
            String before = segment.substring(0, runStart);
            String after = segment.substring(runEnd);
            List<String> variants = new ArrayList<>();
            for (Span term : run) {
                variants.add(stripDistributiveWording(
                        normalizeWhitespace(before + normalizeCoordinatedTime(term.text()) + after)));
            }
            return variants;
        }
        return List.of(segment);
    }

    private static String normalizeCoordinatedTime(String raw) {
        String value = raw.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if ("the day before".equals(lower) || "previous day".equals(lower)) {
            return "the day before yesterday";
        }
        if ("前一天".equals(value)) {
            return "前天";
        }
        return value;
    }

    private static List<String> expandCoordinatedMetrics(String segment) {
        if (COMPARATIVE.matcher(segment).find()) {
            return List.of(segment);
        }
        List<Span> matches = new ArrayList<>();
        Matcher matcher = METRIC.matcher(segment);
        while (matcher.find()) {
            matches.add(new Span(matcher.start(), matcher.end(), matcher.group()));
        }
        for (int i = 0; i + 1 < matches.size(); i++) {
            List<Span> run = new ArrayList<>();
            run.add(matches.get(i));
            int j = i + 1;
            while (j < matches.size()) {
                String gap = segment.substring(run.get(run.size() - 1).end(), matches.get(j).start());
                if (!METRIC_COORDINATOR_GAP.matcher(gap).matches()) {
                    break;
                }
                run.add(matches.get(j));
                j++;
            }
            if (run.size() < 2) {
                continue;
            }
            Map<String, List<String>> byFamily = new LinkedHashMap<>();
            for (Span metric : run) {
                byFamily.computeIfAbsent(metricFamily(metric.text()), ignored -> new ArrayList<>()).add(metric.text());
            }
            if (byFamily.size() < 2) {
                // Sales and gross profit are already returned together by report_sales.
                return List.of(stripDistributiveWording(segment));
            }
            if (byFamily.size() == 2 && byFamily.containsKey("sales") && byFamily.containsKey("aov")
                    && byFamily.get("aov").stream().allMatch(term -> TICKET_COUNT_METRIC.matcher(term).matches())) {
                // The sales template can include transaction count alongside sales/profit.
                return List.of(stripDistributiveWording(segment));
            }
            String before = segment.substring(0, run.getFirst().start());
            String after = segment.substring(run.getLast().end());
            List<String> variants = new ArrayList<>();
            for (List<String> terms : byFamily.values()) {
                variants.add(stripDistributiveWording(
                        normalizeWhitespace(before + terms.getFirst() + after)));
            }
            return variants;
        }
        return List.of(segment);
    }

    private static String metricFamily(String raw) {
        if (QTY_METRIC.matcher(raw).matches()) {
            return "qty";
        }
        if (AOV_METRIC.matcher(raw).matches()) {
            return "aov";
        }
        if (raw != null && raw.toLowerCase(Locale.ROOT).matches(
                "(?:inventory|stock)\\s+value|库存(?:值|金额|价值|总价值|价值)")) {
            return "stock_value";
        }
        return "sales";
    }

    private static boolean looksAnalytical(String clause) {
        if (clause == null || clause.isBlank()) {
            return false;
        }
        return isContextualFollowUp(clause) || ANALYTICAL_CUE.matcher(clause).find()
                || CustomerQuestionScope.classify(clause) == CustomerQuestionScope.Kind.BUYER_HEADCOUNT;
    }

    private static boolean looksInterrogative(String clause) {
        return clause != null && (isContextualFollowUp(clause)
                || INTERROGATIVE_CUE.matcher(clause).find());
    }

    private static boolean isFiller(String clause) {
        if (clause == null) {
            return true;
        }
        String cleaned = TRAILING_POLITENESS.matcher(clause.trim()).replaceFirst("").trim();
        return cleaned.isBlank() || cleaned.matches("(?is)(?:谢谢(?:你)?|感谢|多谢|thanks?|thank\\s+you)");
    }

    private static String cleanClause(String raw) {
        if (raw == null) {
            return "";
        }
        String value = normalizeWhitespace(normalizeTraditional(raw));
        value = EDGE_DECORATION.matcher(value).replaceAll("").trim();
        value = value.replaceFirst("^[\\s,，、;；:：]+", "");
        value = TRAILING_POLITENESS.matcher(value).replaceFirst("").trim();
        for (int pass = 0; pass < 4; pass++) {
            String before = value;
            value = LEADING_FILLER.matcher(value).replaceFirst("").trim();
            Matcher listMarker = LEADING_LIST_MARKER.matcher(value);
            if (listMarker.lookingAt()) {
                value = value.substring(listMarker.end()).trim();
            }
            Matcher connector = LEADING_CONNECTOR.matcher(value);
            if (connector.lookingAt()) {
                value = value.substring(connector.end()).trim();
            }
            value = EDGE_DECORATION.matcher(value).replaceAll("").trim();
            value = value.replaceFirst("^[\\s,，、;；:：]+", "");
            value = TRAILING_DISCOURSE.matcher(value).replaceFirst("").trim();
            value = value.replaceFirst("[\\s,，、;；:：?？!！。.…—–-]+$", "").trim();
            if (value.equals(before)) {
                break;
            }
        }
        return normalizeWhitespace(value);
    }

    private static String normalizeWhitespace(String raw) {
        return raw == null ? "" : WHITESPACE.matcher(raw.trim()).replaceAll(" ");
    }

    /** After splitting a coordinated frame, each variant is an ordinary single question. */
    private static String stripDistributiveWording(String raw) {
        String value = raw.replaceAll("(?i)\\s*,?\\s*\\b(?:respectively|apiece)\\b", "");
        value = value.replaceAll("(?i)\\s+each\\b", "");
        value = value.replaceAll("分别|各自", "");
        value = value.replaceAll("(?<![这那每])各(?=是|有|为|卖|售|做|完成|多少|几)", "");
        return normalizeWhitespace(value);
    }

    /** Character-for-character normalization for detection; it does not reorder or change tone. */
    private static String normalizeTraditional(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw == null ? "" : raw;
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            out.append(simplifyTraditional(raw.charAt(i)));
        }
        return out.toString();
    }

    private static char simplifyTraditional(char ch) {
        return switch (ch) {
            case '營' -> '营';
            case '業' -> '业';
            case '額' -> '额';
            case '銷' -> '销';
            case '賣' -> '卖';
            case '價' -> '价';
            case '單' -> '单';
            case '來' -> '来';
            case '這' -> '这';
            case '個' -> '个';
            case '還' -> '还';
            case '與' -> '与';
            case '嗎' -> '吗';
            case '麼' -> '么';
            case '樣' -> '样';
            case '問' -> '问';
            case '順' -> '顺';
            case '時' -> '时';
            case '見' -> '见';
            case '話' -> '话';
            case '為' -> '为';
            case '總' -> '总';
            case '計' -> '计';
            case '數' -> '数';
            case '筆' -> '笔';
            case '場' -> '场';
            case '庫' -> '库';
            case '貨' -> '货';
            case '週' -> '周';
            case '兒' -> '儿';
            case '後' -> '后';
            case '進' -> '进';
            case '賬' -> '账';
            default -> ch;
        };
    }

    private static boolean containsCjk(String text) {
        return text != null && CJK.matcher(text).find();
    }

    private record Span(int start, int end, String text) {}
}
