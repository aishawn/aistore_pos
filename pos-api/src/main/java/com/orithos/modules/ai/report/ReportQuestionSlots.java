package com.orithos.modules.ai.report;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic slot extraction from cashier phrasing (no LLM). */
public final class ReportQuestionSlots {

    private static final int MAX_TOP_PRODUCTS = 50;
    private static final Pattern TOP_LIMIT = Pattern.compile(
            "(?i)top\\s*(\\d+)|前\\s*(\\d+)\\s*(?:名|个)?|(?:前|top)\\s*(\\d+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BEST_SINGLE = Pattern.compile(
            "(?i)卖得最好|卖最好|销量最高|卖得最多|卖最多|best[- ]?sell(?:er|ing)?|sold (?:the )?most|sold most",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAD_WINE = Pattern.compile(
            "(?i)(?:哪款|哪一款|哪些|什么).{0,12}(?:葡萄酒|红酒|白酒|啤酒|威士忌|酒)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAD_CATEGORY_SUFFIX = Pattern.compile(
            "(?:啤酒|葡萄酒|红酒|白酒|威士忌|零食|饮料|可乐)(?:类)?(?:的)?(?:滞销|死库存)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SALES_CATEGORY = Pattern.compile(
            "(?i)(?:啤酒|葡萄酒|红酒|白酒|威士忌|可乐|零食|饮料)(?:类)?(?=.{0,16}(?:卖得最好|卖得最多|卖得好|销量|top\\s*\\d+|前\\s*\\d+))"
    );

    private ReportQuestionSlots() {}

    public static int topProductLimit(String question) {
        if (question == null || question.isBlank()) {
            return 10;
        }
        Matcher limit = TOP_LIMIT.matcher(question);
        if (limit.find()) {
            String digits = firstNonBlank(limit.group(1), limit.group(2), limit.group(3));
            if (digits != null) {
                return clamp(Integer.parseInt(digits));
            }
        }
        if (BEST_SINGLE.matcher(question).find()
                && !question.matches("(?is).*(?:top\\s*\\d+|前\\s*\\d+).*")) {
            return 1;
        }
        return 10;
    }

    public static String salesCategoryHint(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        Matcher sales = SALES_CATEGORY.matcher(question);
        if (!sales.find()) {
            return null;
        }
        String token = sales.group(0).replaceAll("类$", "").trim();
        return token.isBlank() ? null : token;
    }

    public static String deadStockCategory(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        if (question.matches("(?is).*(?:卖得最好|卖得最多|卖得好|sold most|best.?sell).*")) {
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