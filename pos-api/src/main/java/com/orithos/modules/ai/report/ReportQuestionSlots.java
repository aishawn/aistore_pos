package com.orithos.modules.ai.report;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;
import java.util.Map;

/** Deterministic slot extraction from cashier phrasing (no LLM). */
public final class ReportQuestionSlots {

    private static final int MAX_TOP_PRODUCTS = 50;
    private static final Pattern TOP_LIMIT_NUMBER = Pattern.compile(
            "(?i)(?:\\btop|\\bbest|\\bfirst)\\s*(\\d+|[〇零一二两三四五六七八九十百]+)"
                    + "|(?:前|头)\\s*(\\d+|[〇零一二两三四五六七八九十百]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TOP_LIMIT_QUANTIFIER = Pattern.compile(
            "(\\d+|[〇零一二两三四五六七八九十百]+)\\s*(?:款|个|种|件|名|位|支)");
    private static final String NUMBER_WORD = "(?i:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|"
            + "thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty)";
    private static final Pattern TOP_LIMIT_WORD = Pattern.compile(
            "(?i)(?:\\btop|\\bbest|\\bfirst|\\bwhich|\\bwhat|\\bshow\\s+me|\\bgive\\s+me|\\blist|\\bname)"
                    + "\\s+(?:the\\s+)?(" + NUMBER_WORD + "(?:[ -]" + NUMBER_WORD + ")?)\\b");
    private static final Pattern TOP_LIMIT_WORD_BEFORE = Pattern.compile(
            "\\b(" + NUMBER_WORD + "(?:[ -]" + NUMBER_WORD + ")?)"
                    + "\\s+(?:best[- ]selling|best[- ]sellers?|top[- ]selling|most[- ]popular|most[- ]sold|hottest)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Map<String, Integer> NUMBER_WORDS = Map.ofEntries(
            Map.entry("one", 1), Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4),
            Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7), Map.entry("eight", 8),
            Map.entry("nine", 9), Map.entry("ten", 10), Map.entry("eleven", 11), Map.entry("twelve", 12),
            Map.entry("thirteen", 13), Map.entry("fourteen", 14), Map.entry("fifteen", 15),
            Map.entry("sixteen", 16), Map.entry("seventeen", 17), Map.entry("eighteen", 18),
            Map.entry("nineteen", 19), Map.entry("twenty", 20), Map.entry("thirty", 30),
            Map.entry("forty", 40), Map.entry("fifty", 50)
    );
    private static final Pattern BEST_SINGLE = Pattern.compile(
            "(?i)卖[得的]?最好|销量最高|卖[得的]?最多|最好卖|最畅销|最热卖|最受欢迎|销量冠军|销售冠军|销冠|最抢手|最走俏"
             + "|卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖"
             + "|卖[得的]?最火|最火爆|最走量|最跑量|卖爆(?:了)?|卖疯(?:了)?|抢疯(?:了)?"
             + "|best[- ]?sell(?:er|ing)?\\b|top[- ]?sell(?:er|ing)?\\b|sold (?:the )?(?:most|best)|hottest|most popular|number one seller"
             + "|(?:flew|fly|flies|flying)\\s+off\\s+(?:the\\s+)?shelves?|sell(?:s|ing)?\\s+like\\s+hotcakes?"
             + "|销售额最高|营业收入最高|营收最高"
             + "|利润最高|毛利最高|毛利率最高|利润率最高|最赚钱|最会赚钱"
                    + "|most profitable|most\\s+(?:gross\\s+)?profit|highest (?:gross )?profit|highest (?:gross )?margin",
            Pattern.CASE_INSENSITIVE);
    /**
     * "哪些商品卖得最好" asks for a list, not the single winner. Explicit
     * limits ("三款", "top five") are parsed before this plural check, so an
     * explicit count still wins; only the bare superlative default is widened.
     */
    private static final Pattern BEST_SELLER_PLURAL = Pattern.compile(
            "(?i)(?:哪些|哪几(?:款|个|种)?)"
                    + "|\\b(?:which|what)\\s+(?:products|items|goods|skus|wines|beers|brands|categories)\\b"
                    + "|\\b(?:best[- ]?sell\\w*|top[- ]?sell\\w*|most popular|sold most|bestsellers?)\\b.{0,24}"
                    + "\\b(?:products|items|goods|skus|wines|beers|brands)\\b"
                    + "|\\b(?:products|items|goods|skus|wines|beers|brands)\\b.{0,24}"
                    + "\\b(?:sold|sell|sells|selling|best[- ]?sell\\w*|top[- ]?sell\\w*|popular|profit|revenue)\\b");
    private static final Pattern DEAD_WINE = Pattern.compile(
            "(?i)(?:哪款|哪一款|哪些|什么).{0,12}(?:葡萄酒|红酒|白酒|啤酒|威士忌|酒)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAD_CATEGORY_SUFFIX = Pattern.compile(
            "(?:啤酒|葡萄酒|红酒|白酒|威士忌|零食|饮料|可乐)(?:类)?(?:的)?(?:滞销|死库存)",
            Pattern.CASE_INSENSITIVE);
    private static final String CATEGORY_HINT = "红葡萄酒|白葡萄酒|葡萄酒|苹果酒|软饮料|威士忌|啤酒|红酒|白酒|可乐|零食|饮料|软饮|烈酒|洋酒";
    private static final String RANKING_CUE = "最畅销|最热卖|最受欢迎|最好卖|最抢手|最走俏|销量冠军|销售冠军|销冠"
            + "|卖[得的]?最好|卖[得的]?最多|卖[得的]?好|卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖|销量|排行|排名|销售额最高|营业收入最高|营收最高|销售额排行|销售额排名"
            + "|利润最高|毛利最高|毛利率最高|利润率最高|毛利额最高|利润额最高|毛利最大|利润最大"
            + "|最赚钱|最会赚钱|最盈利|毛利额排行|利润排行|毛利排行|毛利润排行|毛利率排行|利润率排行"
            + "|top\\s*\\d+|前\\s*[\\d一二两三四五六七八九十]+";
    private static final Pattern SALES_CATEGORY = Pattern.compile(
            "(?i)(" + CATEGORY_HINT + ")(?:类)?"
                    + "(?=.{0,24}(?:" + RANKING_CUE + "))"
    );
    /** Any explicit Chinese category word, independent of ranking vocabulary. */
    private static final Pattern EXPLICIT_CATEGORY = Pattern.compile(
            "(?i)(" + CATEGORY_HINT + ")(?:类)?");
    private static final Pattern SALES_CATEGORY_AFTER = Pattern.compile(
            "(?i)(?:" + RANKING_CUE + ").{0,10}(" + CATEGORY_HINT + ")(?:类)?"
    );
    private static final Pattern SALES_CATEGORY_EN = Pattern.compile(
            "(?i)\\b(red wines?|white wines?|wines?|beers?|ales?|lagers?|whisk(?:y|ies|ey|eys)|ciders?|snacks?|chips|soft\\s*drinks?|drinks?|beverages?|colas?|cokes?|spirits?|liquor)\\b"
    );
    private static final Pattern EXPLICIT_LOOKBACK = Pattern.compile(
            "(?i)(?:\\d+|[〇零一二两三四五六七八九十百]+)\\s*(?:天|日|周|星期|礼拜|个月)"
                    + "|\\b(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|"
                    + "thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty)"
                    + "[ -]?(?:days?|weeks?|months?)\\b"
    );

    private ReportQuestionSlots() {}

    public static int topProductLimit(String question) {
        return topProductLimit(question, null);
    }

    /**
     * Explicit wording in the utterance beats a model hint. The hint is still
     * useful for less regular phrasings the fast intent router understands.
     */
    public static int topProductLimit(String question, String modelHint) {
        Integer explicit = explicitLimit(question);
        if (explicit != null) {
            return clamp(explicit);
        }
        if (question != null && BEST_SELLER_PLURAL.matcher(question).find()) {
            return 10;
        }
        Integer hinted = positiveInteger(modelHint);
        if (hinted != null) {
            return clamp(hinted);
        }
        if (question == null || question.isBlank()) {
            return 10;
        }
        if (BEST_SINGLE.matcher(question).find()) {
            return 1;
        }
        return 10;
    }

    private static Integer explicitLimit(String question) {
        if (question == null || question.isBlank()) return null;
        Matcher number = TOP_LIMIT_NUMBER.matcher(question);
        if (number.find()) {
            String token = firstNonBlank(number.group(1), number.group(2));
            Integer parsed = parseNumber(token);
            if (parsed != null) return parsed;
        }
        Matcher quantifier = TOP_LIMIT_QUANTIFIER.matcher(question);
        if (quantifier.find()) {
            Integer parsed = parseNumber(firstNonBlank(quantifier.group(1)));
            if (parsed != null) return parsed;
        }
        Matcher word = TOP_LIMIT_WORD.matcher(question);
        while (word.find()) {
            Integer parsed = parseEnglishWords(word.group(1));
            if (parsed != null) return parsed;
        }
        Matcher before = TOP_LIMIT_WORD_BEFORE.matcher(question);
        while (before.find()) {
            Integer parsed = parseEnglishWords(before.group(1));
            if (parsed != null) return parsed;
        }
        return null;
    }

    private static Integer positiveInteger(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer parseNumber(String token) {
        if (token == null || token.isBlank()) return null;
        if (token.chars().allMatch(Character::isDigit)) return positiveInteger(token);
        int total = 0;
        int current = 0;
        boolean sawDigit = false;
        for (char c : token.toCharArray()) {
            Integer digit = switch (c) {
                case '〇', '零' -> 0;
                case '一' -> 1;
                case '二', '两' -> 2;
                case '三' -> 3;
                case '四' -> 4;
                case '五' -> 5;
                case '六' -> 6;
                case '七' -> 7;
                case '八' -> 8;
                case '九' -> 9;
                default -> null;
            };
            if (digit != null) {
                current = digit;
                sawDigit = true;
            } else if (c == '十') {
                total += (sawDigit && current > 0 ? current : 1) * 10;
                current = 0;
                sawDigit = true;
            } else if (c == '百') {
                total += (sawDigit && current > 0 ? current : 1) * 100;
                current = 0;
                sawDigit = true;
            } else {
                return null;
            }
        }
        int parsed = total + current;
        return sawDigit && parsed > 0 ? parsed : null;
    }

    static Integer parseEnglishWords(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        Integer whole = NUMBER_WORDS.get(normalized);
        if (whole != null) return whole;
        String[] tensAndOnes = normalized.split("[ -]");
        if (tensAndOnes.length == 2) {
            Integer tens = NUMBER_WORDS.get(tensAndOnes[0]);
            Integer ones = NUMBER_WORDS.get(tensAndOnes[1]);
            if (tens != null && tens >= 20 && ones != null && ones >= 1 && ones <= 9) {
                return tens + ones;
            }
        }
        return null;
    }

    public static String salesCategoryHint(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        Matcher sales = SALES_CATEGORY.matcher(question);
        if (sales.find()) {
            String token = sales.group(1).trim();
            return token.isBlank() ? null : token;
        }
        sales = SALES_CATEGORY_AFTER.matcher(question);
        if (sales.find()) {
            String token = sales.group(1).trim();
            if (!token.isBlank()) return token;
        }
        Matcher english = SALES_CATEGORY_EN.matcher(question);
        if (english.find()) return english.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return null;
    }

    /**
     * Canonical category actually written by the cashier, without applying a
     * ranking-only lookahead. Quantity reports use this so a model guess such as
     * "红酒" cannot narrow an explicit "葡萄酒" to red wine only.
     */
    public static String explicitCategoryHint(String question) {
        if (question == null || question.isBlank()) return null;
        Matcher chinese = EXPLICIT_CATEGORY.matcher(question);
        if (chinese.find()) return chinese.group(1).trim();
        Matcher english = SALES_CATEGORY_EN.matcher(question);
        if (english.find()) return english.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return null;
    }

    public static String deadStockCategory(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        if (question.matches("(?is).*(?:卖[得的]?最好|卖[得的]?最多|卖[得的]?好|卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖|sold most|best.?sell).*")) {
            return null;
        }
        Matcher wine = DEAD_WINE.matcher(question);
        if (wine.find()) {
            String fragment = wine.group(0);
            if (fragment.contains("啤酒")) {
                return "啤酒";
            }
            if (fragment.contains("威士忌")) {
                return "威士忌";
            }
            return "酒";
        }
        Matcher suffix = DEAD_CATEGORY_SUFFIX.matcher(question);
        if (suffix.find()) {
            String token = suffix.group(0);
            if (token.startsWith("啤酒")) {
                return "啤酒";
            }
            if (token.startsWith("威士忌")) {
                return "威士忌";
            }
            if (token.startsWith("可乐")) {
                return "可乐";
            }
            return token.replaceAll("(?:类)?(?:的)?(?:滞销|死库存)", "").trim();
        }
        return null;
    }

    public static boolean asksWhy(String question) {
        return question != null && question.matches("(?is).*为什么.*");
    }

    /** True only when the cashier explicitly supplied a lookback length. */
    public static boolean hasExplicitLookback(String question) {
        return question != null && EXPLICIT_LOOKBACK.matcher(question).find();
    }

    /**
     * A broad "酒" is useful for dead-stock wording but is not a catalogue
     * category: filtering a product ranking by LIKE '%酒%' can silently drop
     * every English-named category. For rankings, prefer the overall leader
     * unless the user named a concrete class or the model supplied one.
     */
    public static boolean isVagueRankingCategory(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replaceAll("类$", "");
        return java.util.Set.of("酒", "酒水", "酒类", "酒精饮料", "alcohol", "alcoholic drinks",
                "drink", "drinks", "beverage", "beverages").contains(normalized);
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(MAX_TOP_PRODUCTS, limit));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
