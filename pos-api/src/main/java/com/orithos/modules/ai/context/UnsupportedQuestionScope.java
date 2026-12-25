package com.orithos.modules.ai.context;

import java.util.regex.Pattern;

/**
 * Deterministic guards for questions that look answerable but ask for a
 * measure the POS ledger/template cannot supply.  Returning a precise
 * limitation is more accurate than silently answering a related metric.
 */
public final class UnsupportedQuestionScope {
    public enum Kind { FORECAST, BRAND_RANKING, BOTTOM_RANKING, MAX_STOCK }

    private static final Pattern FORECAST_ZH = Pattern.compile(
            "(?:预测|预计|预估|估计|forecast|predict|project).{0,24}(?:销|卖|营业|商品|客单|收入|revenue|sales)"
                    + "|(?:明天|明日|后天|下周|下星期|下个月|明年|未来|接下来|tomorrow|next\\s+(?:week|month|year)|coming\\s+days?)"
                    + ".{0,24}(?:卖得|卖最|销量|销售|营业额|客单|收入|会卖|能卖|涨跌|增长)"
                    + "|(?:明天|明日|tomorrow).{0,12}(?:哪个商品|什么商品|商品).{0,8}(?:卖|销)"
                    + "|\\b(?:will|would|might)\\b.{0,16}\\b(?:sell|sales|revenue)\\b.{0,24}"
                    + "\\b(?:tomorrow|next\\s+(?:week|month|year)|coming\\s+days?)\\b");
    private static final Pattern BRAND_RANKING = Pattern.compile(
            "(?is).*(?:品牌|牌子).*(?:卖得|销量|销售|最高|最好|最多|畅销|受欢迎|排行|排名|前三|前\\s*\\d+|top|best|most|highest|sales|sold|selling|popular).*"
                    + "|.*\\bbrands?\\b.*\\b(?:best|top|most|highest|sales|sold|selling|popular|rank|ranking)\\b.*");
    private static final Pattern BOTTOM_RANKING = Pattern.compile(
            "(?is).*(?:卖得最差|卖得最少|卖得最不好|销量最低|销量最少|最不好卖|最不受欢迎|垫底|倒数第一|最少人买"
                    + "|\\bworst[- ]?sell(?:er|ing)?\\b|\\blowest[- ]?sell(?:er|ing)?\\b|\\bleast\\s+popular\\b|"
                    + "\\bbottom\\s+sellers?\\b|\\bsold\\s+(?:the\\s+)?least\\b|\\bsells?\\s+(?:the\\s+)?least\\b).*");
    private static final Pattern MAX_STOCK = Pattern.compile(
            "(?is).*(?:哪个|哪款|哪一种|什么).{0,8}(?:商品|产品|货|sku).{0,16}(?:库存|存货|现货).{0,8}(?:最多|最高|最大)"
                    + "|.*(?:库存|存货).{0,6}(?:最多|最高|最大).{0,6}(?:商品|产品).*"
                    + "|.*\\b(?:which|what)\\b.{0,20}\\b(?:products?|items?|skus?)\\b.{0,20}\\b(?:most|highest)\\b.{0,16}\\b(?:stock|inventory)\\b.*"
                    + "|.*\\b(?:most|highest)\\s+(?:stock|inventory)\\b.{0,16}\\b(?:products?|items?|skus?)\\b.*");
    /**
     * “库存资金占用/库存价值” is a supported report_stock_value question,
     * not an unsupported “which product has the most units” question.  The
     * MAX_STOCK pattern sees both 库存 and 最高; exclude questions that ask for
     * a monetary/value measure before treating them as unit-max questions.
     */
    private static final Pattern STOCK_VALUE_TERMS = Pattern.compile(
            "(?is).*(?:资金占用|占用资金|库存(?:总)?价值|存货(?:总)?价值|库存(?:总)?金额|库存成本|库存估值"
                    + "|\\binventory\\s+value\\b|\\bstock\\s+value\\b|\\b(?:tie|ties|tied)\\s+up\\b"
                    + "|\\b(?:cash|capital|money)\\b.{0,20}\\b(?:inventory|stock)\\b"
                    + "|\\b(?:inventory|stock)\\b.{0,20}\\b(?:cash|capital|money)\\b).*");

    private UnsupportedQuestionScope() {}

    public static Kind classify(String question) {
        if (question == null || question.isBlank()) return null;
        if (FORECAST_ZH.matcher(question).find()) return Kind.FORECAST;
        if (BRAND_RANKING.matcher(question).find()) return Kind.BRAND_RANKING;
        if (BOTTOM_RANKING.matcher(question).find()) return Kind.BOTTOM_RANKING;
        if (MAX_STOCK.matcher(question).find() && !STOCK_VALUE_TERMS.matcher(question).matches()) {
            return Kind.MAX_STOCK;
        }
        return null;
    }

    public static String message(Kind kind, boolean chinese) {
        return switch (kind) {
            case FORECAST -> chinese
                    ? "我只能查询已经发生的销售和库存记录，不能预测明天、下周或未来的单品销量/营业额。请查看需求预测或销售报表，不要把今天的数据当作未来预测。"
                    : "I can only query completed sales and current inventory; I cannot forecast a future day's, week's or product's sales. Use the demand forecast or sales report instead.";
            case BRAND_RANKING -> chinese
                    ? "当前商品目录没有可用于可靠汇总的品牌字段，因此不能按品牌排行。可以改问具体单品或品类（如啤酒、红酒）的销量或销售额；我不会把单品排行当作品牌排行。"
                    : "The product catalogue has no reliable brand field for aggregation, so I cannot rank brands. Ask for a specific product or a category such as beer or wine; I will not present a product ranking as a brand ranking.";
            case BOTTOM_RANKING -> chinese
                    ? "目前支持按销量从高到低排名，也支持查“某期间没有销售”的滞销商品；但不能可靠给出“销量最低/卖得最差”的排行。请改问销量前几名的商品，或使用滞销查询。"
                    : "I support top sellers by units and dead stock with no sales in a period, but not a lowest/worst-selling ranking. Ask for the top sellers or use the dead-stock report.";
            case MAX_STOCK -> chinese
                    ? "当前库存问答只支持全店库存汇总或指定商品的库存，不能自动找出库存最多的商品（刚才的汇总数字不是单个商品）。请在库存列表按库存排序查看。"
                    : "Stock questions currently support the store total or a named product, not the single product holding the most stock. The store total is not that item; sort Stock list by stock to inspect it.";
        };
    }
}
