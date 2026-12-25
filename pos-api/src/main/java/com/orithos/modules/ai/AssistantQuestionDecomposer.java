package com.orithos.modules.ai;

import com.orithos.modules.ai.context.FollowUpSupport;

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
            "(?is)^[\\s,，、和及与跟&]+$|^\\s*(?:and|以及|还有)\\s*$");
    private static final Pattern TIME_ONLY_FOLLOW_UP = Pattern.compile(
            "(?is)^(?:那|还有|and\\s+|what\\s+about\\s+|how\\s+about\\s+)?\\s*"
                    + "(?:" + TIME_TERM_REGEX + ")\\s*(?:呢|吗|啊)?$");
    private static final Pattern EXPLICIT_VAGUE_TIME = Pattern.compile(
            "(?i)最近|近期|近来|这段时间|最近一段时间|\\blately\\b|\\brecently\\b|"
                    + "现在|目前|当前|\\bnow\\b|\\bcurrently\\b|\\bcurrent\\b");

    private static final String METRIC_REGEX = String.join("|",
            "gross\\s+profit", "gross\\s+margin", "average\\s+order\\s+value",
            "average\\s+ticket", "average\\s+sale", "average\\s+transaction\\s+value",
            "units?\\s+sold", "unit\\s+sales", "quantity\\s+sold", "unit\\s+volume",
            "revenue", "sales", "turnover", "takings", "income", "cash\\s*flow", "profit", "aov",
            "transactions", "orders",
            "平均每单", "平均客单价", "平均订单价值", "客单价", "营业额", "销售额", "销售收入",
            "销售金额", "营收", "流水", "进账", "收入", "毛利", "毛利润", "利润", "销量",
            "销售量", "售出件数", "销售件数", "件数", "成交笔数", "交易笔数", "交易数", "订单数",
            "订单量");
    private static final Pattern METRIC = Pattern.compile(
            "(?i)(?<![a-z])(?:" + METRIC_REGEX + ")(?![a-z])");
    private static final Pattern METRIC_COORDINATOR_GAP = Pattern.compile(
            "(?is)^[\\s,，、和及与跟/&]+$|^\\s*(?:and|plus)\\s*$");
    private static final Pattern QTY_METRIC = Pattern.compile(
            "(?i)^(?:units?\\s+sold|unit\\s+sales|quantity\\s+sold|unit\\s+volume|销量|销售量|售出件数|销售件数|件数)$");
    private static final Pattern AOV_METRIC = Pattern.compile(
            "(?i)^(?:average\\s+order\\s+value|average\\s+ticket|average\\s+sale|"
                    + "average\\s+transaction\\s+value|aov|transactions|orders|平均每单|平均客单价|"
                    + "平均订单价值|客单价|成交笔数|交易笔数|交易数|订单数|订单量)$");
    private static final Pattern COMPARATIVE = Pattern.compile(
            "(?is)(?:哪个|哪一种|哪一款|哪款|哪一类|哪类|谁).{0,10}(?:更高|更多|更好|更畅销|"
                    + "更受欢迎|更大|更强|最(?:高|多|好|畅销|受欢迎|大|强))|"
                    + "(?i)\\bwhich\\b.{0,24}\\b(?:higher|better|more|bigger|stronger|greater)\\b|"
                    + "(?i)\\b(?:higher|better|greater)\\s+than\\b|"
                    + "(?i)\\b(?:compared?\\s+(?:to|with)|versus|vs\\.?)\\b|"
                    + "(?:相比|对比|比较|比起|比昨天|比前天|比今天).{0,24}"
                    + "(?:更高|更多|更好|高多少|多多少|增长|下降|高低|如何|怎么样)");

    private static final Pattern ANALYTICAL_CUE = Pattern.compile(
            "(?is)销量|销售(?:额|收入|金额|情况|表现)?|营业额|营收|流水|进账|收入|毛利|利润|"
                    + "生意|业绩|经营(?:情况|表现)?|"
                    + "客单价|平均每单|订单(?:数|量|几个)?|交易|成交|件数|售出|卖出|卖了|卖得|卖的|"
                    + "最好卖|最畅销|最热卖|最受欢迎|冠军|排名|排行|滞销|卖不动|库存|"
                    + "(?i)\\b(?:sales|revenue|profit|margin|turnover|takings|income|cash\\s*flow|"
                    + "sold|seller|best[- ]selling|top[- ]selling|top\\s*\\d+|ranking|ranked|"
                    + "most popular|units?|quantity|average\\s+(?:order|ticket|sale)|transactions?|"
                    + "orders?|inventory|stock|dead\\s+stock|slow[- ]moving)\\b|"
                    + "(?i)\\bhow\\s+did\\s+(?:we|sales|trade)\\s+do\\b|"
                    + "(?i)\\bhow\\s+much\\s+did\\s+we\\s+(?:make|take|sell)\\b");
    private static final Pattern INTERROGATIVE_CUE = Pattern.compile(
            "(?is)多少|几(?:个|款|件|瓶|罐|种|家|天|周|月|单|笔|次|位)?|如何|怎么样|怎样|"
                    + "什么|哪一个|哪一位|哪一件|哪一瓶|哪个|哪款|哪一种|哪类|哪些|哪里|谁|呢|吗|有没有|是不是|是否|"
                    + "(?i)\\b(?:what|which|who|when|where|why|how|is|are|was|were|do|does|did|"
                    + "can|could|will|would|should|any|show|list|tell|give)\\b");
    private static final Pattern CONTEXT_FOLLOW_UP = Pattern.compile(
            "(?is)^(?:那|还有|再看|换成|换|再(?:看|查)?|只(?:看|要|查)?|"
                    + "给(?:我)?(?:看|查)?|\\band\\b|\\bwhat\\s+about\\b|\\bhow\\s+about\\b|"
                    + "\\bonly\\b|\\bfilter(?:ed)?\\s+to\\b).{1,32}"
                    + "(?:呢|吗|啊|[?？])?$");

    private static final Pattern LEADING_FILLER = Pattern.compile(
            "(?is)^(?:嗯+|呃+|额+|啊+|哦+|唉+|哎+|噢+|喂+|请问(?:一下)?|麻烦(?:你)?(?:帮我)?|"
                    + "帮我(?:看看|查查|查一下|查一查)?|我想(?:知道|问一下|问下)?|想问(?:一下)?|问一下|"
                    + "um+|uh+|well|okay|ok|so|please|hey)[，,、:\\s]*");
    private static final Pattern LEADING_CONNECTOR = Pattern.compile(
            "(?is)^(?:另外|此外|同时|顺便(?:问一下|问下|问一句|问问|问)?|然后|接着|再者|"
                    + "第二(?:个)?问题(?:是)?|再问(?:一下|下)?|以及|"
                    + "and\\s+also|also|plus|additionally|and\\s+then|and|"
                    + "what\\s+about|how\\s+about)[，,、:\\s]+");
    private static final Pattern TRAILING_POLITENESS = Pattern.compile(
            "(?is)(?:[，,、\\s]*(?:谢谢(?:你)?|感谢|多谢|thanks?|thank\\s+you|please))+[.!?。！？]*$");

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
        LinkedHashSet<String> questions = new LinkedHashSet<>();
        for (String sentence : splitSentences(original)) {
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
                || isContextualFollowUp(clause)) {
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
        return TIME_TERM.matcher(text).find() || EXPLICIT_VAGUE_TIME.matcher(text).find();
    }

    static boolean isContextualFollowUp(String text) {
        if (text == null) {
            return false;
        }
        String value = cleanClause(text);
        return FollowUpSupport.isLimitOnlyFollowUp(value)
                || TIME_ONLY_FOLLOW_UP.matcher(value).matches()
                || CONTEXT_FOLLOW_UP.matcher(value).matches();
    }

    private static List<String> expand(String segment, int depth) {
        if (depth >= MAX_EXPANSION_DEPTH) {
            return List.of(segment);
        }
        List<String> timeVariants = expandCoordinatedTimes(segment);
        if (timeVariants.size() > 1) {
            return flattenExpanded(timeVariants, depth + 1);
        }
        List<String> connectorParts = splitAtConnectors(segment);
        if (connectorParts.size() > 1
                && connectorParts.stream().allMatch(part -> looksAnalytical(cleanClause(part)))) {
            return flattenExpanded(connectorParts, depth + 1);
        }
        List<String> commaParts = splitAtQuestionCommas(segment);
        if (commaParts.size() > 1) {
            return flattenExpanded(commaParts, depth + 1);
        }
        List<String> metricVariants = expandCoordinatedMetrics(segment);
        if (metricVariants.size() > 1) {
            return flattenExpanded(metricVariants, depth + 1);
        }
        if (metricVariants.size() == 1 && !metricVariants.getFirst().equals(segment)) {
            return metricVariants;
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
                    || ch == ';' || ch == '；' || ch == '。';
            if (!boundary && ch == '.') {
                boolean followedBySpace = i + 1 >= value.length() || Character.isWhitespace(value.charAt(i + 1));
                boolean betweenDigits = i > 0 && i + 1 < value.length()
                        && Character.isDigit(value.charAt(i - 1)) && Character.isDigit(value.charAt(i + 1));
                boolean nextStartsSentence = i + 1 >= value.length()
                        || Character.isWhitespace(value.charAt(i + 1)) || containsCjk(value.substring(i + 1, Math.min(value.length(), i + 4)));
                boundary = followedBySpace && !betweenDigits && nextStartsSentence;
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
                if (next == '?' || next == '？' || next == '!' || next == '！' || next == '。') {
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
            if (!before.isBlank()) {
                parts.add(before);
            }
            int connectorEnd = connectorEnd(segment, boundary);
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

    private static final Pattern CN_QUESTION_CONNECTOR = Pattern.compile(
            "(?is)(?:[，,;；]\\s*)?(?:另外|此外|同时|顺便(?:问一下|问下|问一句|问问|问)?|然后|接着|"
                    + "再者|第二(?:个)?问题(?:是)?|再问(?:一下|下)?)(?:[，,：:\\s]+|"
                    + "(?=哪|谁|什|怎|多|几|有|能|是|卖|昨|今|前|库|现|营|销|毛|客|平|订|交|件|上|这|本|大))");
    private static final Pattern EN_QUESTION_CONNECTOR = Pattern.compile(
            "(?is)(?:[,;]\\s*)?(?:\\band\\s+also\\b|\\balso\\b|\\bplus\\b|\\badditionally\\b|"
                    + "\\band\\s+then\\b|\\band\\b)\\s+"
                    + "(?=(?:what|which|who|when|where|why|how|did|do|does|was|were|is|are|can|"
                    + "could|will|would|should|any|show|give|tell|list|please|also|what's|how's)\\b)");

    private static List<String> splitAtQuestionCommas(String segment) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (ch != ',' && ch != '，') {
                continue;
            }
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
        if (parts.size() < 2
                || parts.stream().anyMatch(part -> !looksAnalytical(part) || !looksInterrogative(part))) {
            return List.of(segment);
        }
        return parts;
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
            String before = segment.substring(0, run.getFirst().start());
            String after = segment.substring(run.getLast().end());
            String joiner = containsCjk(segment) ? "和" : " and ";
            List<String> variants = new ArrayList<>();
            for (List<String> terms : byFamily.values()) {
                variants.add(stripDistributiveWording(
                        normalizeWhitespace(before + String.join(joiner, terms) + after)));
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
        return "sales";
    }

    private static boolean looksAnalytical(String clause) {
        if (clause == null || clause.isBlank()) {
            return false;
        }
        return isContextualFollowUp(clause) || ANALYTICAL_CUE.matcher(clause).find();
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
        String value = normalizeWhitespace(raw);
        value = value.replaceFirst("^[\\s,，、;；:：]+", "");
        value = TRAILING_POLITENESS.matcher(value).replaceFirst("").trim();
        for (int pass = 0; pass < 3; pass++) {
            String before = value;
            value = LEADING_FILLER.matcher(value).replaceFirst("").trim();
            Matcher connector = LEADING_CONNECTOR.matcher(value);
            if (connector.lookingAt()) {
                value = value.substring(connector.end()).trim();
            }
            value = value.replaceFirst("^[\\s,，、;；:：]+", "");
            value = value.replaceFirst("[\\s,，、;；:：?？!！。]+$", "").trim();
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
        String value = raw.replaceAll("(?i)\\s*,?\\s*\\brespectively\\b", "");
        value = value.replaceAll("分别|各自", "");
        value = value.replace("各是多少", "是多少").replace("各有多少", "有多少");
        return normalizeWhitespace(value);
    }

    private static boolean containsCjk(String text) {
        return text != null && CJK.matcher(text).find();
    }

    private record Span(int start, int end, String text) {}
}
