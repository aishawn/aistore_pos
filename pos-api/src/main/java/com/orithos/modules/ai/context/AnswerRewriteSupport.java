package com.orithos.modules.ai.context;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Recognises answer-only follow-ups ("把上面的结果做成表格", "用一句话说", "换成英文说",
 * "Say it in English", "as a table") and builds the prompts that rewrite the previous
 * assistant answer instead of running a new report query.
 *
 * <p>Detection is deliberately conservative: a turn is treated as a rewrite only when
 * the wording asks for a format/language/length change and does not introduce a new
 * metric, period or entity. Anything that asks for new data keeps flowing through the
 * normal classifier, planner and report path.</p>
 */
public final class AnswerRewriteSupport {

    public static final String MODE_TABLE = "table";
    public static final String MODE_ENGLISH = "english";
    public static final String MODE_CHINESE = "chinese";
    public static final String MODE_ONE_SENTENCE = "one_sentence";
    public static final String MODE_BULLETS = "bullets";
    public static final String MODE_PLAIN = "plain";
    public static final String MODE_CONCISE = "concise";

    /** Phrases that point back at the previous answer; removed before checking for new data words. */
    private static final Pattern BACK_REFERENCE = Pattern.compile(
            "(?i)(?:把|将)?(?:上面|上述|刚才|刚刚|上一轮|上一个|以上|前面)(?:的)?"
                    + "(?:结果|回答|答案|内容|数据|报表|报告|表格|文字)?"
                    + "|(?:这个|这些|这份|那个|那些)(?:结果|回答|答案|内容|数据|表格|文字|数字|报表|报告)"
                    + "|\\b(?:the\\s+)?(?:above|previous|last)(?:\\s+(?:answer|result|response|reply|output|table|text))\\b"
                    + "|\\b(?:that|this)\\s+(?:answer|result|response|reply|output|table|text)\\b"
                    + "|\\bthese\\s+(?:results|numbers|figures)\\b"
                    + "|\\b(?:it|them)\\b");

    /**
     * Words that introduce new data needs. If any survives back-reference removal the
     * utterance is a new question, not a pure rewrite.
     */
    private static final Pattern DATA_WORDS = Pattern.compile(
            "(?is)昨天|今天|前天|本周|这周|上周|这个月|本月|上个月|去年|今年|最近|近期|过去|"
                    + "销量|销售额|营业额|收入|毛利|利润|平均客单|客户单|库存|商品|产品|顾客|客户|品类|分类|"
                    + "订单|采购|退款|供应商|条码|多少个|多少|几[个笔件瓶种箱盒]|多少钱|"
                    + "\\b(?:yesterday|today|tomorrow|this week|last week|this month|last month|"
                    + "sales|revenue|profit|margin|stock|inventory|product|products|customer|customers|"
                    + "category|order|orders|refund|supplier|barcode|how many|how much|price)\\b");

    private static final Pattern ENGLISH_WORDS = Pattern.compile(
            "(?i)\\b(?:yesterday|today|this week|last week|this month|last month|"
                    + "last\\s+\\d+\\s+days?|past\\s+\\d+\\s+days?)\\b");

    private static final Pattern TABLE = Pattern.compile(
            "(?is)(?:做成|改成|变成|整理成|列成|弄成|用|以)(?:一个|一份|个)?(?:表格|表)(?:形式|格式|呈现|展示)?"
                    + "|(?:表格|表)格?(?:形式|格式)"
                    + "|列(?:个|一个)?表(?:格)?"
                    + "|\\b(?:as|in|into|using)\\s+a\\s+(?:markdown\\s+)?table\\b"
                    + "|\\btable\\s+format\\b"
                    + "|\\b(?:make|turn|put|format|convert)\\s+(?:it|this|that|them)?\\s*(?:into|to|in)?\\s*a\\s+table\\b");

    private static final Pattern ENGLISH = Pattern.compile(
            "(?is)(?:换成|改成|转成|翻译成|翻成|用|以|说成|写成|改写为)\\s*(?:英文|英语)"
                    + "|(?:英文|英语)(?:说|回答|回复|表述|表达|呈现|版|版本)"
                    + "|(?:说|回答|回复|写|翻译|转成|用)\\s*(?:英文|英语)"
                    + "|^\\s*(?:英文|英语|english)\\s*[?？。.!]*$"
                    + "|\\b(?:in|into|to)\\s+english\\b"
                    + "|\\b(?:say|answer|reply|respond|write|translate|explain|put)\\s+"
                    + "(?:(?:it|that|this|them)\\s+)?(?:in|into|to)\\s+english\\b");

    private static final Pattern CHINESE = Pattern.compile(
            "(?is)(?:换成|改成|转成|翻译成|翻成|用|以)\\s*(?:中文|汉语|普通话)"
                    + "|(?:中文|汉语|普通话)(?:说|回答|回复|表述|表达|呈现)"
                    + "|(?:说|回答|回复|写|翻译|转成|用)\\s*(?:中文|汉语|普通话)"
                    + "|^\\s*(?:中文|汉语|chinese)\\s*[?？。.!]*$"
                    + "|\\b(?:in|into|to)\\s+chinese\\b"
                    + "|\\b(?:say|answer|reply|respond|write|translate|explain|put)\\s+"
                    + "(?:(?:it|that|this|them)\\s+)?(?:in|into|to)\\s+chinese\\b");

    private static final Pattern ONE_SENTENCE = Pattern.compile(
            "(?is)一句话|用一句|一句概括|一句话说完|一句话总结|简短(?:说|回答|概括|总结|一点)|"
                    + "简单(?:说|回答|讲)(?:一点|点)?|简洁(?:一点|点|回答|说|点)|精炼|精简|言简意赅|长话短说|"
                    + "别(?:这么|太)?啰嗦|不要(?:这么|太)?长|短一点|说短点|点到为止|"
                    + "\\b(?:in|as|using)\\s+(?:one|a single|a short|a brief)\\s+sentence\\b"
                    + "|\\bone[- ]sentence\\b"
                    + "|\\bsummari[sz]e\\s+(?:it|that|this)\\s+(?:in\\s+)?(?:one|a)\\s+sentence\\b"
                    + "|\\bkeep\\s+it\\s+(?:short|brief)\\b"
                    + "|\\b(?:be|make\\s+it)\\s+(?:brief|short|concise)\\b");

    private static final Pattern BULLETS = Pattern.compile(
            "(?is)分点|列点|分条|条列|用要点|要点形式|项目符号|列成(?:一个)?列表|做成列表|用列表|列表形式"
                    + "|\\bbullet(?:ed|\\s+points?)?\\b|\\bas\\s+a\\s+list\\b|\\bin\\s+(?:a\\s+)?list\\s+form\\b");

    private static final Pattern PLAIN = Pattern.compile(
            "(?is)说人话|大白话|通俗(?:一点|点|易懂)?|别用术语|不要术语|用日常(?:语言|说法)"
                    + "|换个说法|换种说法|重新表述|简单解释|解释一下"
                    + "|\\bplain\\s+english\\b|\\bin\\s+plain\\s+(?:words|language)\\b|\\brephrase\\b"
                    + "|\\bsimplify\\s+(?:it|that|this)\\b|\\b(?:simpler|dumb\\s+it\\s+down)\\b");

    private static final Pattern CONCISE = Pattern.compile(
            "(?is)再短|更短|短些|简短|简洁|精炼一点|精简一点|\\bmore\\s+concise\\b|\\bshorter\\b|\\bbriefly\\b");

    private static final Pattern QUESTION_ONLY_PUNCT = Pattern.compile("[\\s?？。.!！,，~～]+");

    private AnswerRewriteSupport() {
    }

    /**
     * Returns the rewrite mode ({@code table}, {@code english}, {@code chinese},
     * {@code one_sentence}, {@code bullets}, {@code plain}, {@code concise}) or
     * {@code null} when the question is not an answer-format follow-up.
     */
    public static String rewriteMode(String question) {
        if (question == null) return null;
        String q = question.trim();
        if (q.isEmpty()) return null;
        // A period-bearing English question is a new data request, never a rewrite.
        if (!AnswerRewriteSupport.containsChinese(q) && ENGLISH_WORDS.matcher(q).find()) return null;
        String stripped = BACK_REFERENCE.matcher(q).replaceAll(" ");
        stripped = QUESTION_ONLY_PUNCT.matcher(stripped).replaceAll(" ").trim();
        if (DATA_WORDS.matcher(stripped).find()) return null;
        String lower = stripped.toLowerCase(Locale.ROOT);
        if (TABLE.matcher(stripped).find()) return MODE_TABLE;
        if (ENGLISH.matcher(lower).find()) return MODE_ENGLISH;
        if (CHINESE.matcher(lower).find()) return MODE_CHINESE;
        if (ONE_SENTENCE.matcher(stripped).find()) return MODE_ONE_SENTENCE;
        if (BULLETS.matcher(lower).find()) return MODE_BULLETS;
        if (PLAIN.matcher(lower).find()) return MODE_PLAIN;
        if (CONCISE.matcher(lower).find()) return MODE_CONCISE;
        return null;
    }

    private static boolean containsChinese(String text) {
        return text != null && text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }

    /** Short deterministic message when no previous answer exists to rewrite. */
    public static String unavailableMessage(boolean chinese) {
        return chinese
                ? "目前没有可以改写的上一轮回答。请先提出一个查询问题（例如“昨天销量如何”），再说想用表格、一句话或英文表达。"
                : "There is no previous answer to rewrite yet. Ask a question first (for example \"How were sales yesterday?\"), then say you want the answer as a table, one sentence, or in English.";
    }

    /** System prompt for the rewrite-only model call. */
    public static String systemPrompt() {
        return "You are a formatting assistant for Orithos POS. You only rewrite the previous answer the user already received.\n"
                + "Never call tools. Never invent, recalculate, drop or change any number, currency amount, product name or date.\n"
                + "Keep the same language unless the user asks to switch language. Keep the store currency as A$.\n"
                + "Return only the rewritten answer: no preamble, no explanation of what you did, and no code fence around the whole answer.";
    }

    /** Instruction describing the requested rewrite mode. */
    public static String modeInstruction(String mode) {
        if (mode == null) return "Rewrite the answer following the user's requested style.";
        return switch (mode) {
            case MODE_TABLE -> "Render the answer as a Markdown table. Include a header row, a separator row (---), and one row per item. "
                    + "Keep every number and currency amount from the previous answer unchanged. Do not add new data and do not drop existing figures.";
            case MODE_ENGLISH -> "Rewrite the answer in English. Keep all figures, product names, store names and currency exactly; keep A$ for money.";
            case MODE_CHINESE -> "Rewrite the answer in Simplified Chinese. Keep all figures, product names, store names and currency exactly; keep A$ for money.";
            case MODE_ONE_SENTENCE -> "Rewrite the answer as one short sentence (you may append one short data-as-of caveat if the previous answer had one). Keep the key figures.";
            case MODE_BULLETS -> "Rewrite the answer as a concise bullet list using '- ' markers.";
            case MODE_PLAIN -> "Rewrite the answer in plain, everyday language for a store owner. Keep exactly the same facts and figures.";
            case MODE_CONCISE -> "Make the answer noticeably shorter while keeping the key figures.";
            default -> "Rewrite the answer following the user's requested style.";
        };
    }

    /** User prompt for the rewrite-only model call. */
    public static String userPrompt(String mode, String question, String previousAnswer) {
        return "User's rewrite request: " + (question == null ? "" : question.trim()) + "\n"
                + "Instruction: " + modeInstruction(mode) + "\n"
                + "Previous answer (authoritative source — rewrite only, do not add facts):\n"
                + "<<<ANSWER\n" + (previousAnswer == null ? "" : previousAnswer.trim()) + "\nANSWER>>>\n";
    }

    /** Removes an outer code fence the model may wrap around the rewritten answer. */
    public static String cleanAnswer(String raw) {
        if (raw == null) return "";
        String text = raw.trim();
        if (text.startsWith("```") && text.endsWith("```") && text.length() > 6) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0) {
                text = text.substring(firstNewline + 1, text.length() - 3).trim();
            }
        }
        return text;
    }
}
