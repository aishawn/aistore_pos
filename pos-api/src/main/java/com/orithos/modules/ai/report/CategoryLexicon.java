package com.orithos.modules.ai.report;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps cashier Chinese category words onto English catalogue names
 * (seed data uses "Beer Local", not "啤酒").
 */
public final class CategoryLexicon {

    private static final Pattern LIKE_PRED = Pattern.compile(
            "(?i)((?:[a-z_][\\w$]*\\.)?(?:category_name|name))\\s+LIKE\\s+'%([^%']+)%'");

    private static final Map<String, Set<String>> INDEX = index();

    private CategoryLexicon() {}

    public static List<String> searchTerms(String raw) {
        String token = normalize(raw);
        if (token == null) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        out.add(token);
        Set<String> group = INDEX.get(token.toLowerCase(Locale.ROOT));
        if (group != null) {
            out.addAll(group);
        }
        return List.copyOf(out);
    }

    /** True for a generic aisle/category word such as 啤酒 or red wine. */
    public static boolean isCategoryConcept(String raw) {
        String token = normalize(raw);
        return token != null && INDEX.containsKey(token.toLowerCase(Locale.ROOT));
    }

    /**
     * Rewrites {@code col LIKE '%啤酒%'} into {@code (col LIKE '%啤酒%' OR col LIKE '%beer%' ...)}
     * so NL2SQL that only emitted the Chinese token still hits English categories.
     */
    public static String expandLikePredicates(String sql) {
        if (sql == null || sql.isBlank()) {
            return sql;
        }
        Matcher m = LIKE_PRED.matcher(sql);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String col = m.group(1);
            List<String> terms = searchTerms(m.group(2));
            if (terms.size() <= 1) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
                continue;
            }
            List<String> parts = new ArrayList<>();
            for (String term : terms) {
                parts.add(col + " LIKE '%" + term.replace("'", "''") + "%'");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement("(" + String.join(" OR ", parts) + ")"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        if (v.endsWith("类") && v.length() > 1) {
            v = v.substring(0, v.length() - 1).trim();
        }
        return v.isBlank() ? null : v;
    }

    private static Map<String, Set<String>> index() {
        Map<String, Set<String>> map = new java.util.HashMap<>();
        add(map, Set.of("啤酒", "beer", "beers", "ale", "ales", "lager", "lagers"),
                "啤酒", "beer", "beers", "ale", "ales", "lager", "lagers");
        add(map, Set.of("红酒", "红葡萄酒", "red wine", "red wines"),
                "红酒", "红葡萄酒", "red wine", "red wines");
        add(map, Set.of("白葡萄酒", "white wine", "white wines"),
                "白葡萄酒", "white wine", "white wines");
        // A generic wine question includes sparkling, red and white; a specific
        // "red wine" stays narrow because its trigger keys were registered first.
        add(map, Set.of("葡萄酒", "wine", "wines", "red wine", "red wines", "white wine", "white wines",
                        "sparkling", "sparkling wine", "sparkling wines", "champagne", "prosecco"),
                "葡萄酒", "wine", "wines");
        add(map, Set.of("威士忌", "whisky", "whiskies", "whiskey", "whiskeys"),
                "威士忌", "whisky", "whiskies", "whiskey", "whiskeys");
        add(map, Set.of("苹果酒", "cider", "ciders"),
                "苹果酒", "cider", "ciders");
        add(map, Set.of("零食", "snack", "snacks", "chips", "crisps", "nuts", "peanuts", "cashews",
                        "chocolate", "lollies", "candy"),
                "零食", "snack", "snacks");
        add(map, Set.of("薯片", "chips", "crisps"), "薯片", "chips", "crisps");
        add(map, Set.of("饮料", "软饮", "软饮料", "soft drink", "soft drinks", "softdrink", "softdrinks",
                        "soda", "sodas", "sprite", "sprites", "lemonade", "mineral water"),
                "饮料", "软饮", "软饮料", "soft drink", "soft drinks", "softdrink", "softdrinks",
                "soda", "sodas", "sprite", "sprites", "lemonade", "mineral water");
        add(map, Set.of("可乐", "cola", "colas", "coke", "cokes", "coca", "coca cola", "coca-cola"),
                "可乐", "cola", "colas", "coke", "cokes", "coca", "coca cola", "coca-cola");
        add(map, Set.of("烈酒", "洋酒", "spirit", "spirits", "liquor", "liquors"),
                "烈酒", "洋酒", "spirit", "spirits", "liquor", "liquors");
        return Map.copyOf(map);
    }

    private static void add(Map<String, Set<String>> map, Set<String> terms, String... triggerKeys) {
        Set<String> canonical = Set.copyOf(terms);
        for (String key : triggerKeys) {
            map.put(key.toLowerCase(Locale.ROOT), canonical);
        }
    }
}
