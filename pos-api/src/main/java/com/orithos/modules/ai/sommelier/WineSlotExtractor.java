package com.orithos.modules.ai.sommelier;

import com.orithos.modules.ai.sommelier.dto.RecommendRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic question-to-slots extraction for the sommelier chat entry point.
 *
 * <p>This runs without an LLM so the wine brief keeps working when AI is disabled,
 * stays free of provider cost, and can be asserted in unit tests. When the question
 * names a varietal, that varietal's style prior fills the taste dimensions so
 * "recommend a Shiraz" ranks by Shiraz-like structure instead of by price alone.
 */
public final class WineSlotExtractor {

    private WineSlotExtractor() {}

    /** "under $30", "under A$30", "35 澳元以内", "预算50澳元以内". */
    private static final Pattern UNDER_BUDGET = Pattern.compile(
            "(?:under|below|less than|no more than|up to|最多|不超过|以内)\\s*(?:AUD\\s*|A?\\$\\s*)?(\\d+(?:\\.\\d{1,2})?)|"
                    + "\\$?(\\d+(?:\\.\\d{1,2})?)\\s*(?:元|澳元|刀|块)?\\s*(?:以内|以下)",
            Pattern.CASE_INSENSITIVE);
    /** "between $20 and $30", "$20-$30", "预算$20到$30". */
    private static final Pattern RANGE_BUDGET = Pattern.compile(
            "(?:between|from)\\s*(?:A?\\$\\s*)?(\\d+(?:\\.\\d{1,2})?)\\s*(?:-|–|to|and)\\s*\\$?(\\d+(?:\\.\\d{1,2})?)|"
                    + "\\$?(\\d+(?:\\.\\d{1,2})?)\\s*(?:-|–|到|至|~)\\s*\\$?(\\d+(?:\\.\\d{1,2})?)",
            Pattern.CASE_INSENSITIVE);
    /** "over $50", "at least $40", "50澳元以上". */
    private static final Pattern OVER_BUDGET = Pattern.compile(
            "(?:over|above|more than|at least|minimum|min)\\s*(?:AUD\\s*|A?\\$\\s*)?(\\d+(?:\\.\\d{1,2})?)|"
                    + "(\\d+(?:\\.\\d{1,2})?)\\s*(?:元|澳元|刀|块)?\\s*(?:以上|起)",
            Pattern.CASE_INSENSITIVE);
    /** "around $50", "about 50 dollars", "预算50左右". */
    private static final Pattern AROUND_BUDGET = Pattern.compile(
            "(?:around|about|roughly|approximately|approx(?:imately)?|in the region of|budget of|预算)\\s*"
                    + "(?:AUD\\s*|A?\\$\\s*)?(\\d+(?:\\.\\d{1,2})?)|"
                    + "(\\d+(?:\\.\\d{1,2})?)\\s*(?:元|澳元|刀|块)?\\s*(?:左右|上下|差不多)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern RED = Pattern.compile("\\bred\\b|红(?:葡萄)?酒", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHITE = Pattern.compile(
            "\\bwhite\\b|\\bblanc\\b|白葡萄酒|白葡萄", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPARKLING = Pattern.compile(
            "\\bsparkling\\b|\\bchampagne\\b|\\bbubbles\\b|香槟|起泡(?:酒)?|气泡", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROSE = Pattern.compile(
            "\\bros[eé]s?(?![a-z0-9])|桃红|粉红", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORTIFIED = Pattern.compile(
            "\\bfortified\\b|\\bport\\b|\\bsherry\\b|波特酒|雪莉", Pattern.CASE_INSENSITIVE);

    private static final Pattern LESS_SWEET = Pattern.compile(
            "\\b(?:not too sweet|less sweet|not sweet|dry|drier|off[- ]dry)\\b|"
                    + "不太甜|不要太甜|少甜|不甜|偏干|干型|干一点",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SWEETER = Pattern.compile(
            "\\b(?:sweet|sweeter|sweet wine)\\b|偏甜|甜一点|喜欢甜|甜型", Pattern.CASE_INSENSITIVE);

    private static final Pattern OAK_LIGHT = Pattern.compile(
            "\\b(?:low|light|no|not too much|without)\\s+oak\\b|\\bunoaked\\b|不要.{0,4}橡木|少.{0,2}橡木|橡木味不",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OAK_HEAVY = Pattern.compile(
            "\\boaky\\b|\\boaked\\b|橡木味重|重橡木", Pattern.CASE_INSENSITIVE);
    private static final Pattern BODY_FULL = Pattern.compile(
            "\\bfull[- ]?bodied\\b|\\bfull body\\b|酒体饱满|酒体厚重|饱满|厚重", Pattern.CASE_INSENSITIVE);
    private static final Pattern BODY_LIGHT = Pattern.compile(
            "\\blight[- ]?bodied\\b|\\blight body\\b|\\blight\\b|轻盈|清淡|轻酒体", Pattern.CASE_INSENSITIVE);
    private static final Pattern TANNIN_LOW = Pattern.compile(
            "\\blow[- ]tannin\\b|\\bsoft tannin\\b|低单宁|单宁低|不涩", Pattern.CASE_INSENSITIVE);
    private static final Pattern TANNIN_HEAVY = Pattern.compile(
            "\\btannic\\b|\\bbig tannin\\b|单宁明显|单宁重|单宁强|涩", Pattern.CASE_INSENSITIVE);
    private static final Pattern FRUITY = Pattern.compile(
            "\\bfruity\\b|\\bfruit[- ]forward\\b|果香|果味", Pattern.CASE_INSENSITIVE);

    private static final Pattern NO_ALCOHOL = Pattern.compile(
            "\\bno[- ]?alcohol\\b|\\balcohol[- ]free\\b|\\bnon[- ]?alco\\w*\\b|\\bzero[- ]?alcohol\\b"
                    + "|\\b0(?:\\.0)?\\s*%|无酒精|不含酒精|零酒精|无醇|脱醇",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOW_ALCOHOL = Pattern.compile(
            "\\blow[- ]?alcohol\\b|\\blight(?:er)? alcohol\\b|\\bmid[- ]?strength\\b|低酒精|低度数|度数低|酒精度低",
            Pattern.CASE_INSENSITIVE);
    /** "under 10%", "低于 5 度", "max 12 abv". The unit keeps it apart from "$10". */
    private static final Pattern ABV_LIMIT = Pattern.compile(
            "(?:低于|不超过|under|below|less than|max(?:imum)?)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:%|度|abv)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SPIRITS = Pattern.compile(
            "茅台|五粮液|二锅头|汾酒|泸州老窖|酱香|浓香|清香|烈酒"
                    + "|\\bbaijiu\\b|\\bwhisk(?:y|ey)\\b|\\bvodka\\b|\\brum\\b|\\bgin\\b"
                    + "|\\btequila\\b|\\bbrandy\\b|\\bcognac\\b|\\bscotch\\b|\\bbourbon\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WINE_CONTEXT = Pattern.compile(
            "葡萄|wine|干白|长相思|霞多丽|sauvignon|chardonnay|riesling|雷司令|品丽珠|梅洛",
            Pattern.CASE_INSENSITIVE);

    private static final List<Map.Entry<String, Pattern>> FOOD_PAIRINGS = List.of(
            food("steak", "\\b(?:steak|beef)\\b|牛排|牛肉|和牛"),
            food("seafood", "\\b(?:seafood|prawns?|shrimp|oysters?|crab|mussels?)\\b|海鲜|虾|生蚝|蟹|贝"),
            food("fish", "\\b(?:fish|salmon|barramundi|tuna)\\b|鱼"),
            food("lamb", "\\blamb\\b|羊肉|羊排"),
            food("bbq", "\\b(?:bbq|barbecue|barbeque)\\b|烧烤|烤肉"),
            food("chicken", "\\bchicken\\b|鸡肉|烤鸡"),
            food("pasta", "\\bpasta\\b|\\bspaghetti\\b|意面|意大利面"),
            food("pizza", "\\bpizza\\b|披萨|比萨"),
            food("cheese", "\\bcheese\\b|\\bplatter\\b|奶酪|芝士"),
            food("spicy", "\\b(?:spicy|chilli|chili|curry|tandoori)\\b|辣|咖喱|火锅"),
            food("asian", "\\basian\\b|中餐|亚洲菜|日料|泰餐|印度菜"),
            food("dessert", "\\b(?:dessert|chocolate|cake)\\b|甜品|甜点|巧克力|蛋糕"),
            food("veggie", "\\b(?:vegetarian|vegan|salad)\\b|素食|沙拉")
    );

    private static final List<Map.Entry<String, Pattern>> OCCASIONS = List.of(
            occasion("gift", "\\bgift\\b|\\bpresent\\b|送礼|礼物"),
            occasion("party", "\\bparty\\b|\\bpicnic\\b|聚会|派对"),
            occasion("special occasion", "\\bspecial\\b|\\bcelebration\\b|特别|纪念日|庆祝"),
            occasion("date night", "\\bdate night\\b|\\bdate\\b|约会"),
            occasion("relaxing", "\\brelaxing\\b|\\bcasual\\b|在家|放松")
    );

    public static RecommendRequest extract(String question) {
        String q = question == null ? "" : question;
        String lower = q.toLowerCase(Locale.ROOT);

        String wineType = wineType(q);
        Double dryness = null;
        if (LESS_SWEET.matcher(q).find()) {
            dryness = 0.8;
        } else if (SWEETER.matcher(q).find()) {
            dryness = 0.25;
        }
        Double oak = null;
        if (OAK_LIGHT.matcher(q).find()) {
            oak = 0.2;
        } else if (OAK_HEAVY.matcher(q).find()) {
            oak = 0.8;
        }
        Double body = null;
        if (BODY_FULL.matcher(q).find()) {
            body = 0.85;
        } else if (BODY_LIGHT.matcher(q).find()) {
            body = 0.3;
        }
        Double tannin = null;
        if (TANNIN_LOW.matcher(q).find()) {
            tannin = 0.2;
        } else if (TANNIN_HEAVY.matcher(q).find()) {
            tannin = 0.8;
        }
        Double fruitiness = FRUITY.matcher(q).find() ? 0.8 : null;

        Double abvMax = null;
        if (NO_ALCOHOL.matcher(q).find()) {
            abvMax = 0.5;
        } else if (LOW_ALCOHOL.matcher(q).find()) {
            abvMax = 9.0;
        } else {
            Matcher abv = ABV_LIMIT.matcher(q);
            if (abv.find()) {
                BigDecimal limit = decimal(abv.group(1));
                if (limit != null) abvMax = limit.doubleValue();
            }
        }

        WineProfile prior = WineLexicon.varietalProfile(q);
        if (prior != null) {
            if (wineType == null) wineType = prior.wineType();
            if (dryness == null) dryness = prior.dryness();
            if (body == null) body = prior.body();
            if (fruitiness == null) fruitiness = prior.fruitiness();
            if (oak == null) oak = prior.oak();
            if (tannin == null) tannin = prior.tannin();
        }

        List<String> food = new ArrayList<>();
        for (Map.Entry<String, Pattern> entry : FOOD_PAIRINGS) {
            if (entry.getValue().matcher(q).find()) food.add(entry.getKey());
        }

        String occasion = null;
        for (Map.Entry<String, Pattern> entry : OCCASIONS) {
            if (entry.getValue().matcher(q).find()) {
                occasion = entry.getKey();
                break;
            }
        }
        if (occasion == null && (lower.contains("steak") || q.contains("牛排"))) {
            occasion = "steak dinner";
        }

        BigDecimal budgetMin = null;
        BigDecimal budgetMax = null;
        Matcher range = RANGE_BUDGET.matcher(q);
        if (range.find()) {
            String first = range.group(1) != null ? range.group(1) : range.group(3);
            String second = range.group(2) != null ? range.group(2) : range.group(4);
            budgetMin = decimal(first);
            budgetMax = decimal(second);
            if (budgetMin != null && budgetMax != null && budgetMin.compareTo(budgetMax) > 0) {
                BigDecimal swap = budgetMin;
                budgetMin = budgetMax;
                budgetMax = swap;
            }
        } else {
            Matcher over = OVER_BUDGET.matcher(q);
            Matcher around = AROUND_BUDGET.matcher(q);
            Matcher under = UNDER_BUDGET.matcher(q);
            if (over.find()) {
                budgetMin = decimal(over.group(1) != null ? over.group(1) : over.group(2));
            } else if (under.find()) {
                budgetMax = decimal(under.group(1) != null ? under.group(1) : under.group(2));
            } else if (around.find()) {
                BigDecimal target = decimal(around.group(1) != null ? around.group(1) : around.group(2));
                if (target != null) {
                    budgetMin = target.multiply(new BigDecimal("0.80")).setScale(2, RoundingMode.HALF_UP);
                    budgetMax = target.multiply(new BigDecimal("1.10")).setScale(2, RoundingMode.HALF_UP);
                }
            }
        }

        return new RecommendRequest(
                wineType, budgetMin, budgetMax, dryness, body, fruitiness, oak, tannin, List.copyOf(food),
                occasion, abvMax);
    }

    /** Extraction result plus the one question the assistant must ask first, if any. */
    public record Interpretation(RecommendRequest request, WineClarification clarification) {
        public boolean needsClarification() {
            return clarification != null;
        }
    }

    public static Interpretation interpret(String question) {
        return new Interpretation(extract(question), clarify(question));
    }

    /**
     * Returns a clarifying question when the wording would otherwise force a
     * wrong silent choice. No session state is needed: the customer's reply
     * arrives as a normal, self-contained follow-up question.
     */
    static WineClarification clarify(String question) {
        String q = question == null ? "" : question;
        if (q.isBlank()) return null;
        boolean wineContext = WINE_CONTEXT.matcher(q).find();
        if (q.contains("白酒") && !wineContext) {
            return WineClarification.baijiuOrWhiteWine();
        }
        if (!wineContext && SPIRITS.matcher(q).find()) {
            return WineClarification.spiritsNotSupported();
        }
        return null;
    }

    private static String wineType(String question) {
        if (SPARKLING.matcher(question).find()) return "sparkling";
        if (ROSE.matcher(question).find()) return "rose";
        if (FORTIFIED.matcher(question).find()) return "fortified";
        if (RED.matcher(question).find()) return "red";
        if (WHITE.matcher(question).find()) return "white";
        return null;
    }

    private static BigDecimal decimal(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Map.Entry<String, Pattern> food(String tag, String terms) {
        return Map.entry(tag, Pattern.compile(terms, Pattern.CASE_INSENSITIVE));
    }

    private static Map.Entry<String, Pattern> occasion(String tag, String terms) {
        return Map.entry(tag, Pattern.compile(terms, Pattern.CASE_INSENSITIVE));
    }
}
