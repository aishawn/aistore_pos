package com.orithos.modules.ai.context;

import java.util.regex.Pattern;

/**
 * Deterministic guards for questions that look answerable but ask for a
 * measure the POS ledger/template cannot supply.  Returning a precise
 * limitation is more accurate than silently answering a related metric.
 */
public final class UnsupportedQuestionScope {
    public enum Kind {
        FORECAST, BRAND_RANKING, BOTTOM_RANKING, MAX_STOCK,
        STOCK_THRESHOLD_FILTER, CATEGORY_PROFIT, NET_PROFIT, SUPPLIER_RANKING, HOURLY_BREAKDOWN
    }

    private static final Pattern FORECAST_ZH = Pattern.compile(
            "(?:预测|预计|预估|估计|forecast|predict|project).{0,24}(?:销|卖|营业|商品|客单|收入|利润|毛利|盈利|成本|revenue|sales|profit|margin|earnings)"
                    + "|(?:明天|明日|后天|下周|下星期|下个月|明年|未来|接下来|tomorrow|next\\s+(?:week|month|year)|coming\\s+days?)"
                    + ".{0,24}(?:卖得|卖最|销量|销售|营业额|客单|收入|会卖|能卖|涨跌|增长|利润|毛利|盈利)"
                    + "|(?:明天|明日|tomorrow).{0,12}(?:哪个商品|什么商品|商品).{0,8}(?:卖|销)"
                    + "|\\b(?:will|would|might)\\b.{0,16}\\b(?:sell|sales|revenue)\\b.{0,24}"
                    + "\\b(?:tomorrow|next\\s+(?:week|month|year)|coming\\s+days?)\\b",
            Pattern.CASE_INSENSITIVE);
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
    private static final Pattern CATEGORY_PROFIT = Pattern.compile(
            "(?is).*(?:哪个|哪类|哪一类|哪一?种|哪些|什么).{0,6}(?:品类|类别|类目|分类).{0,8}"
                    + "(?:最赚钱|最盈利|利润|毛利|毛利率|利润率).*"
                    + "|.*(?:哪个|哪类|哪一类).{0,6}(?:品类|类别|类目|分类).{0,12}"
                    + "(?:利润|毛利|毛利率|利润率).{0,10}(?:最高|最大|最好).*"
                    + "|.*\\b(?:which|what)\\s+(?:product\\s+)?categor(?:y|ies)\\b.{0,40}"
                    + "\\b(?:profit|profitable|margin|most\\s+profit|highest\\s+profit)\\b.*"
                    + "|.*\\b(?:highest|most|best)\\s+(?:profit|profitable|margin)\\b.{0,20}\\bcategor(?:y|ies)\\b.*");
    private static final Pattern NET_PROFIT = Pattern.compile(
            "(?is).*(?:净利润|净利率|净利|net\\s+(?:profit|income|margin)).*");
    private static final Pattern SUPPLIER_RANKING = Pattern.compile(
            "(?is).*(?:供应商|供货商|suppliers?|vendors?).{0,30}"
                    + "(?:销售额|销量|营业收入|营业额|卖得|售出|销售排行|sales|revenue|units?\\s+sold|sold\\s+most|sales\\s+rank).*"
                    + "|.*(?:销售额|销量|营业收入|营业额|卖得|售出|销售排行|sales|revenue).{0,30}"
                    + "(?:供应商|供货商|suppliers?|vendors?).*");
    private static final Pattern HOURLY_BREAKDOWN = Pattern.compile(
            "(?is).*(?:每(?:一)?小时|按小时|逐小时|分小时|分时).{0,20}"
                    + "(?:销售|营收|营业|流水|销量|卖|收入|数据|报表).*"
                    + "|.*(?:小时|时段)(?:拆分|明细|趋势).*"
                    + "|.*\\b(?:hourly|by\\s+hour|per\\s+hour|each\\s+hour|hour[- ]by[- ]hour)\\b.{0,24}"
                    + "\\b(?:sales|revenue|turnover|takings|units?|sold|breakdown).*"
                    + "|.*\\b(?:sales|revenue|turnover|takings)\\b.{0,24}\\b(?:hourly|by\\s+hour|per\\s+hour|hour[- ]by[- ]hour).*");
    /**
     * Numeric stock thresholds ("库存低于10", "stock under 10") ask for a
     * filtered product list that no native report owns. Only store totals and
     * a named product's stock are supported; replenishment advice is a
     * different question and must not be returned for a threshold filter.
     */
    private static final Pattern STOCK_THRESHOLD_FILTER = Pattern.compile(
            "(?is).*(?:库存|存货|stock|inventory)(?:数量|件数|余额|水平)?[^\\d。！？?!]{0,8}"
                    + "(?:低于|少于|小于|不超过|不到|不足|超过|高于|多于|大于"
                    + "|\\bbelow\\b|\\bunder\\b|\\bover\\b|\\babove\\b|\\bless\\s+than\\b|\\bfewer\\s+than\\b"
                    + "|\\bmore\\s+than\\b|\\bgreater\\s+than\\b)"
                    + "[^\\d。！？?!]{0,6}(?:\\d+|十|百|千).*"
                    + "|.*(?:低于|少于|小于|不超过|不到|不足|超过|高于|多于|大于"
                    + "|\\bbelow\\b|\\bunder\\b|\\bover\\b|\\babove\\b|\\bless\\s+than\\b|\\bfewer\\s+than\\b"
                    + "|\\bmore\\s+than\\b|\\bgreater\\s+than\\b)[^\\d。！？?!]{0,6}(?:\\d+|十|百|千)"
                    + "[^。！？?!]{0,16}(?:库存|存货|stock|inventory).*");
    /**
     * A request that explicitly rejects replenishment advice while asking for the
     * shortage/low-stock list. It is the same unsupported filtered stock list:
     * routing it to replenishment because 「补货」 appears inside the rejection would
     * present exactly the thing the user said not to show.
     */
    private static final Pattern NEGATED_REPLENISHMENT_STOCK_LIST = Pattern.compile(
            "(?is)(?:不要|不用|不需要|别|无需|不想看|不看|排除|除去|不是要|别再)"
                    + "[^。！？?!]{0,24}(?:补货|进货|订货|备货|采购)(?:建议|清单|方案|提醒)?"
                    + "[^。！？?!]{0,24}(?:库存不足|库存偏低|缺货|库存低|低库存|库存短缺)"
                    + "|(?:\\bno\\b|\\bnot\\b|\\bwithout\\b|\\bskip\\b|\\bexclude\\b|don'?t|do\\s+not)"
                    + "[^.!?]{0,32}(?:replenish(?:ment)?|restock(?:ing)?|reorder|purchase\\s+(?:advice|suggestions?))"
                    + "[^.!?]{0,32}(?:low[- ]stock|out[- ]of[- ]stock|insufficient\\s+stock|stock\\s+(?:is\\s+)?low)");

    private UnsupportedQuestionScope() {}

    public static Kind classify(String question) {
        if (question == null || question.isBlank()) return null;
        if (FORECAST_ZH.matcher(question).find()) return Kind.FORECAST;
        if (CATEGORY_PROFIT.matcher(question).find()) return Kind.CATEGORY_PROFIT;
        if (NET_PROFIT.matcher(question).find()) return Kind.NET_PROFIT;
        if (SUPPLIER_RANKING.matcher(question).find()) return Kind.SUPPLIER_RANKING;
        if (HOURLY_BREAKDOWN.matcher(question).find()) return Kind.HOURLY_BREAKDOWN;
        if (STOCK_THRESHOLD_FILTER.matcher(question).find()
                || NEGATED_REPLENISHMENT_STOCK_LIST.matcher(question).find()) return Kind.STOCK_THRESHOLD_FILTER;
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
                    ? "我只能查询已经发生的销售和库存记录，不能预测未来的利润、成本、单品销量或其他未开放指标，也不会把今天的营业额或毛利当作未来值。门店级净销售额/净销量预测可问“明天销量预测”，并会标明模型和限制。"
                    : "I can only report completed sales and current inventory. I cannot forecast future profit, cost, product-level units or other unreleased measures, and will not present today's revenue or gross profit as a forecast. Store-level net sales/units outlook is available by asking for tomorrow's sales forecast, with its model and limits.";
            case BRAND_RANKING -> chinese
                    ? "当前商品目录没有可用于可靠汇总的品牌字段，因此不能按品牌排行。可以改问具体单品或品类（如啤酒、红酒）的销量或销售额；我不会把单品排行当作品牌排行。"
                    : "The product catalogue has no reliable brand field for aggregation, so I cannot rank brands. Ask for a specific product or a category such as beer or wine; I will not present a product ranking as a brand ranking.";
            case BOTTOM_RANKING -> chinese
                    ? "目前支持按销量从高到低排名，也支持查“某期间没有销售”的滞销商品；但不能可靠给出“销量最低/卖得最差”的排行。请改问销量前几名的商品，或使用滞销查询。"
                    : "I support top sellers by units and dead stock with no sales in a period, but not a lowest/worst-selling ranking. Ask for the top sellers or use the dead-stock report.";
            case MAX_STOCK -> chinese
                    ? "当前库存问答只支持全店库存汇总或指定商品的库存，不能自动找出库存最多的商品（刚才的汇总数字不是单个商品）。请在库存列表按库存排序查看。"
                    : "Stock questions currently support the store total or a named product, not the single product holding the most stock. The store total is not that item; sort Stock list by stock to inspect it.";
            case CATEGORY_PROFIT -> chinese
                    ? "目前没有按品类汇总利润或评选利润最高品类的报表。商品毛利额/毛利率排行只支持单品；可以指定一个品类，例如问“啤酒里毛利最高的商品”，或查看品类销售额/销量排行。"
                    : "There is no category-profit aggregate or highest-profit category ranking. Product gross-profit and gross-margin rankings are per item only; name one category (for example, the most profitable beer product) or use category revenue/unit rankings.";
            case NET_PROFIT -> chinese
                    ? "目前只有商品毛利额/毛利率排行（折后去 GST 净销售额减成交成本），不是净利润。净利润还需要工资、房租、支付手续费、损耗等未在商品行归集的费用，因此不能按净利润排行。可以改问毛利额或毛利率。"
                    : "Only product gross-profit and gross-margin rankings are available (discounted ex-GST net revenue minus recorded cost), not net profit. Net profit needs wages, rent, payment fees and shrinkage that are not attributed to sale lines. Ask for gross profit or gross margin instead.";
            case SUPPLIER_RANKING -> chinese
                    ? "销售账本没有稳定的供应商归属，不能按供应商汇总销售额、销量或排行，也不会改用商品排行代替。可以查看已收货采购订单成本汇总，或商品、品类销售排行。"
                    : "The sales ledger has no reliable supplier attribution, so I cannot aggregate sales or rank suppliers and will not substitute a product ranking. Use received purchase-order cost summaries or product/category sales rankings.";
            case HOURLY_BREAKDOWN -> chinese
                    ? "销售报表目前只支持按营业日或期间汇总，不能拆分到小时或时段。全店当天合计不等于每小时销售额，我不会把它冒充当小时数据。"
                    : "Sales reports support business-day or period totals only, not hourly or time-of-day breakdowns. A full-day total is not hourly sales, and I will not present it as one.";
            case STOCK_THRESHOLD_FILTER -> chinese
                    ? "目前库存问答只支持全店库存汇总或指定商品的库存，不支持按库存数量阈值筛选商品清单（例如“库存低于10件”）。请在库存列表页按库存筛选或排序查看；补货建议不是该清单，我不会把它当作答案。"
                    : "Stock questions currently support the store-wide summary or a named product's stock, not a filtered product list by stock threshold (for example, stock under 10). Use the Stock list page to filter or sort by stock; replenishment suggestions are not that list and will not be presented as one.";
        };
    }
}
