package com.orithos.modules.ai.report;

import com.orithos.common.AustraliaTime;
import com.orithos.modules.ai.agent.QueryAgentPlanValidator;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic overrides for questions that templates cannot answer, plus
 * safe remaps (ticket counts → {@code report_aov}) so cashiers avoid the
 * unsupported {@code report_adhoc} dead end when a template fits.
 */
public final class ReportAdhocRouter {

    private static final Set<String> OVERRIDE_FROM = Set.of(
            "report_sales", "report_qty", "report_aov", "report_stock", "report_dead_stock",
            "report_stock_summary", "report_top_category", "report_top_product",
            "report_top_product_revenue",
            "product_count", "qa", "unknown", "navigate", "report_adhoc"
    );

    /** Ticket / order counts are available via average-ticket (includes tickets). */
    private static final Pattern TICKET_COUNT = Pattern.compile(
            "几笔|笔订单|笔单|订单数|单数|多少张?单|多少张小票|开了?几张(?:单|小票)|交易笔数|销售笔数|成交笔数|交易数量|销售交易数|"
                    + "how many tickets|how many orders|how many transactions|ticket count|transaction count|number of (?:tickets|orders|sales|transactions)",
            Pattern.CASE_INSENSITIVE
    );
    /** Explicit storewide English units wording is a quantity report, not an arbitrary SQL request. */
    private static final Pattern ENGLISH_TOTAL_UNITS = Pattern.compile(
            "(?is).*\\b(?:our\\s+)?total(?:\\s+number\\s+of)?\\s+(?:units?|quantity|qty)\\s+(?:sold|moved)\\b.*");
    private static final Pattern SALES_METRIC = Pattern.compile(
            "销售额|营业额|收入|sales|revenue|takings|turnover|profit|gross profit|毛利|利润|margin",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern AVERAGE_TICKET = Pattern.compile(
            "average ticket|average sale|客单价|平均客单|平均每单",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STOCK_SUMMARY = Pattern.compile(
            "(?is).*(?:库存(?:总量|总数|数量|件数|有多少|多少件|多少个|多少商品)|(?:多少|多少件|多少个).{0,8}库存|负库存商品数|有多少商品库存是负数|当前库存有多少件|"
                    + "how many (?:units|items|products).*(?:stock|inventory)|how much (?:stock|inventory) do (?:we|i|our store) have|"
                    + "(?:stock|inventory).*(?:total|quantity|units|count)|(?:total|on-hand) (?:stock|inventory)|"
                    + "what is (?:our )?(?:total|current) inventory|how many products? (?:have )?negative stock|"
                    + "(?:当前|现在|目前)?(?:库存|存货)(?:一共|总共|合计|总计)?(?:有|共有)?多少(?:件|个|单位)?).*",
            Pattern.CASE_INSENSITIVE
    );
    /**
     * "Which products have the most stock?" asks for a stock-quantity ranking
     * that no native report owns. It must not inherit the store-wide stock
     * summary just because both sentences mention 库存数量 / inventory quantity.
     */
    private static final Pattern STOCK_QUANTITY_RANKING = Pattern.compile(
            "(?is).*(?:(?:库存|存货|stock|inventory).*(?:最多|最高|最大|排名|排行|前\\s*\\d+|top\\s*\\d+|highest|most|largest|ranking)"
                    + "|(?:最多|最高|最大|排名|排行|top\\s*\\d+|highest|most|largest|ranking).*(?:库存|存货|stock|inventory)).*");
    private static final Pattern STOCK_VALUE_CONTEXT = Pattern.compile(
            "(?i)资金|现金|金额|成本|价值|value|cash|capital|cost");
    private static final Pattern SALES_COMPARISON = Pattern.compile(
            "(?is).*(?:对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|差多少|compare(?:d|s|ing)?|comparison|versus|\\bvs\\b).*"
                    + "(?:销售额|营业额|收入|sales|revenue|takings|turnover|profit|gross profit|毛利|利润).*"
                    + "|.*(?:销售额|营业额|收入|sales|revenue|takings|turnover|profit|gross profit|毛利|利润).*"
                    + "(?:对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|差多少|compare(?:d|s|ing)?|comparison|versus|\\bvs\\b).*",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MIXED_METRICS = Pattern.compile(
            "(?is).*(?:sales|revenue|takings|turnover|销售额|营业额|收入|profit|gross profit|毛利|利润).*"
                    + "(?:units|quantity|销量|件数|库存|stock).*|.*(?:units|quantity|销量|件数|库存|stock).*"
                    + "(?:sales|revenue|takings|turnover|销售额|营业额|收入|profit|gross profit|毛利|利润).*"
    );
    private static final Pattern TOP_CATEGORY_SALES = Pattern.compile(
            "(?is).*(?:哪类|哪一类|哪个品类|哪些品类|which\s+(?:product\s+)?categor(?:y|ies).*?(?:sold|sell).*?(?:best|most)|top[- ]selling\s+categor(?:y|ies)|best[- ]selling\s+categor(?:y|ies)|categor(?:y|ies).*?(?:sold|sell).*?(?:best|most)).*"
    );
    /**
     * The original category phrasing puts “which category” first. “本月销量
     * 最高的品类是哪个” puts the metric first and was swallowed by the generic
     * product ranking below. It asks for the same units-by-category report.
     */
    private static final Pattern TOP_CATEGORY_UNITS_PHRASE = Pattern.compile(
            "(?is).*(?:销量|售出件数).{0,10}(?:最高|最多|最好).{0,6}(?:品类|类别|类目|分类).*"
                    + "|.*(?:品类|类别|类目|分类).{0,8}(?:销量|售出件数).{0,8}(?:最高|最多|最好).*"
    );
    private static final Pattern TOP_CATEGORY_REVENUE = Pattern.compile(
            "(?is).*(?:品类|类别|类目|分类|categor(?:y|ies)).{0,24}(?:销售额|营收|营业额|收入|revenue|sales\\s+amount).{0,20}(?:最高|最多|最好|排行|排名|top|highest|best|most|by).*"
                    + "|.*(?:销售额|营收|营业额|收入|revenue).{0,24}(?:最高|最多|最好|排行|排名|top|highest|best|most).{0,20}(?:品类|类别|类目|分类|categor(?:y|ies)).*"
                    + "|.*(?:by|ranked\\s+by|sorted\\s+by|order(?:ed)?\\s+by).{0,10}(?:sales|revenue).{0,20}(?:categor(?:y|ies)|品类).*"
                    + "|.*\\b(?:top|best|highest)[- ]?(?:revenue|sales)[- ]?categor(?:y|ies)\\b.*"
                    + "|.*\\bcategor(?:y|ies)\\b.{0,30}\\b(?:highest|best|top|most)\\b.{0,30}\\b(?:sales|revenue)\\b.*"
                    + "|.*\\b(?:highest|best|top|most)\\b.{0,30}\\b(?:sales|revenue)\\b.{0,30}\\bcategor(?:y|ies)\\b.*"
    );
    private static final Pattern TOP_PRODUCT_SALES = Pattern.compile(
            "(?is)(?!.*滞销)(?!.*卖不动)(?!.*慢销)(?!.*(?:最差|卖得最少|销量最低|最不受欢迎|worst|least popular|bottom sellers?))"
                    + "(?!.*(?:员工|收银员|店员|营业员|staff|employee|cashier))"
                    + "(?!.*(?:哪家|哪个|哪间).{0,4}(?:门店|分店|店铺))"
                    + "(?!.*(?:利润|毛利|profit|margin)).*(?:"
                    + "哪个(?:货|商品|产品).*(?:卖[得的]最好|卖[得的]最多|销量最高|卖最多|卖最好|卖得好)|"
                    + "哪款(?:货|商品|产品|酒).*(?:卖[得的]最好|卖[得的]最多|销量最高|卖最多|卖最好|卖得好)|"
                    + "哪一(?:款)?(?:货|商品|产品).*(?:卖[得的]最好|卖[得的]最多|销量最高|卖最多|卖最好|卖得好)|"
                    + "哪些(?:货|商品|产品).*(?:卖得好|卖[得的]最好|卖[得的]最多)|"
                    + "什么(?:货|商品|产品)(?:卖[得的]最好|卖[得的]最多|销量最高)|"
                    + "(?:热销|畅销).{0,12}(?:前|top)\\s*\\d+|"
                    + "最畅销|最热卖|最受欢迎|最抢手|最走俏|销量冠军|销售冠军|销冠|"
                    + "(?:卖[得的]最好|卖[得的]最多|销量最高|销量最好|最好卖|卖最多|卖最好|卖得好|sell(?:s|ing)? most|sold most|best[- ]?sell(?:er|ing)?)|"
                    + "(?:卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖)|"
                    + "(?:销量|售出)(?:前|top\\s*)(?:\\d+|[〇零一二两三四五六七八九十百]+)(?:名|款|个|件)?|"
                    + "best[- ]?sell(?:er|ing)?\\b|top[- ]?sell(?:er|ing)?\\b|hottest|most popular|number one seller|top sellers?|best sellers?|"
                    + "top\\s*\\d+\\s*(?:products?|items?|sellers?|goods?)?|"
                    + "top\\s*\\d+.*(?:卖|售|sales|sold)|(?:卖|售|sales|sold).*top\\s*\\d+|"
                    + "列出.*(?:top|前)\\s*\\d+|(?:商品|产品|单品).*(?:排行|排名)|"
                    + "which products? sold (?:the )?(?:best|most)|which product sold (?:best|most)|"
                    + "what (?:product|item|products) sold (?:best|most)|what (?:were |are )?the top\\s*\\d+\\s+sellers?|"
                    + "what did we sell most|what sold (?:the )?best|what(?:'s| is)? selling best|what sells best|top[- ]selling products?"
                    + "|(?:flew|fly|flying)\\s+off\\s+(?:the\\s+)?shelves"
                    + ").*"
    );
    /**
     * Product rankings by sales value need a different aggregate than unit
     * rankings. Ask for products explicitly (or "which product/款") so a total
     * revenue question ("昨天销售额多少") stays on report_sales.
     */
    private static final Pattern TOP_PRODUCT_REVENUE = Pattern.compile(
            "(?is)(?!.*(?:利润|毛利|profit|margin|员工|收银员|店员|staff|employee|cashier))"
            + "(?!.*(?:哪家|哪个|哪间).{0,4}(?:门店|分店|店铺)).*"
            + "(?:(?:销售额|销售收入|营业收入|营收|营业额|revenue|turnover|takings).{0,20}(?:最高|最多|最大|排行|排名|前\\s*(?:\\d+|[〇零一二两三四五六七八九十百]+)|top\\s*\\d+|best|highest)"
            // “销售额最高的品类” asks for a category aggregate, not a product
            // aggregate. There is no category-revenue template yet; do not let
            // the optional product noun below turn it into a product ranking.
            + "(?!\\s*的?\\s*(?:品类|类别|类目|分类|category|segment))"
            + ".{0,24}(?:商品|产品|单品|货|酒|啤酒|红酒|零食|饮料|products?|items?|skus?)?"
                    + "|(?:哪款|哪个|哪些|什么).{0,10}(?:商品|产品|单品|货|酒|产品).{0,20}(?:销售额|营业收入|营收|营业额|revenue|turnover|takings).{0,8}(?:最高|最多|最大|排行|排名)"
                    + "|(?:top|best|highest|most).{0,24}(?:products?|items?|skus?).{0,20}(?:sales|revenue|turnover|takings)"
                    + "|(?:which|what)\\s+(?:(?:the\\s+)?(?:top\\s*)?(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|twenty)\\s+)?"
                    + "(?:products?|items?|skus?).{0,40}(?:highest|most|top|best).{0,20}(?:sales|revenue|turnover|takings)"
                    + "|(?:highest|most|top).{0,12}(?:sales|revenue|turnover|takings).{0,20}(?:products?|items?|skus?)"
                    + "|(?:sales|revenue|turnover|takings).{0,12}(?:top|best|highest|ranking)).*"
    );
    private static final Pattern PRODUCT_PROFIT_RANKING = Pattern.compile(
            "(?is).*(?:利润|毛利|profit|margin).*(?:最高|最大|排行|排名|前\\s*\\d+|top\\s*\\d+|highest|most profitable).*"
                    + "|.*(?:利润最高|毛利最高|最赚钱|利润排名|毛利排名|which products?.*(?:most profitable|highest profit)).*"
                    + "|.*\\b(?:most|highest|greatest|best)\\s+(?:gross\\s+)?(?:profit|profits|margin)\\b.*"
    );
    private static final Pattern PRODUCT_MARGIN_RANKING = Pattern.compile(
            "(?is).*(?:毛利率|利润率|margin\\s*(?:rate|%|percent|percentage)).*(?:最高|最大|排行|排名|前\\s*\\d+|top\\s*\\d+|highest|best|most).*"
                    + "|.*(?:最高|最大|排行|排名|top\\s*\\d+|highest|best|most).*(?:毛利率|利润率|margin\\s*(?:rate|%|percent|percentage)).*"
                    + "|.*\\b(?:highest|best|top|most)\\s+(?:gross\\s+|profit\\s+)?margin\\b.*"
                    + "|.*\\b(?:gross\\s+|profit\\s+)?margin\\b.*\\b(?:highest|best|top|ranking)\\b.*"
    );
    private static final Pattern SALES_ADJUSTMENTS = Pattern.compile(
            "(?is).*(?:退款|退货|折扣|优惠|refund|discount|refunds|discounts).*(?:多少|几笔|多少笔|金额|总额|合计|占比|汇总|情况|多不多|有没有|是否有|多吗|amount|total|count|how\\s+much|how\\s+many|any|report).*"
                    + "|.*(?:多少|几笔|多少笔|金额|总额|合计|占比|汇总|多不多|有没有|是否有|多吗|how\\s+much|how\\s+many|total|any).*(?:退款|退货|折扣|优惠|refund|discount|refunds|discounts).*"
                    // Colloquial "退了多少笔款" splits refund into 退…款.
                    + "|.*(?:退货?|退单)[^，。？！,.!?]{0,8}(?:(?:多少|几)\\s*笔|\\d+\\s*笔).*"
    );
    private static final Pattern PAYMENT_MIX = Pattern.compile(
            "(?is).*(?:支付方式|付款方式|支付渠道|收款方式|payment\\s+methods?|tender\\s+types?|payment\\s+types?).*(?:多少|金额|占比|最常用|最常用的是|用得最多|最多|哪个多|哪种多|主要|汇总|拆分|构成|分布|营业额|销售额|消费|收入|收款|revenue|sales|breakdown|mix|split|how\\s+much|total|by|most\\s+(?:common|used|popular)).*"
                    + "|.*(?:多少|金额|占比|汇总|拆分|构成|分布|营业额|销售额|消费|收入|收款|revenue|sales|breakdown|mix|split|how\\s+much|total).*(?:支付方式|付款方式|支付渠道|收款方式|payment\\s+methods?|tender\\s+types?|payment\\s+types?).*"
                    + "|.*\\b(?:by|across)\\s+(?:payment\\s+methods?|tender\\s+types?)\\b.*"
                    + "|.*\\bpayment\\s+(?:mix|mix\\s+breakdown|breakdown|composition)\\b.*"
                    + "|.*(?:现金|刷卡|银行卡|信用卡|借记卡).{0,8}(?:和|与|、|及|或|跟).{0,8}(?:现金|刷卡|银行卡|信用卡|借记卡).{0,16}(?:各|分别|多少|收款|收了).*"
                    + "|.*(?:现金|刷卡|银行卡|信用卡|借记卡|cash|card(?:\\s+payments?)?).{0,12}(?:占比|比例|份额|占多少|占几成|百分比|%|percent(?:age)?|share\\s+of).*"
    );
    private static final Pattern REGISTER_CLOSURES = Pattern.compile(
            "(?is).*(?:关班|交班|收银.*(?:对账|差异|短款|长款|少钱|多钱)|短款|长款|现金.*(?:差异|对账|短|长|缺)|register\\s+clos|closing\\s+report|cash\\s+(?:variance|reconciliation|discrepanc|short(?:age)?|over(?:age)?)|till\\s+(?:variance|reconciliation|short(?:age)?|over(?:age)?)|cashier.{0,20}(?:short|over|variance)).*"
    );
    private static final Pattern INVENTORY_HEALTH = Pattern.compile(
            "(?is).*(?:库存健康|库存现状|库存状态|库存概览|库存质量|库存数据质量|库存有没有异常"
                    + "|(?:多少|几个|哪些).{0,12}(?:零库存|缺(?:少)?库存记录|完全没有库存|完全没库存|没有库存记录)"
                    + "|零库存.{0,12}(?:多少|几个|哪些)|inventory\\s+health|stock\\s+health|stock\\s+status\\s+breakdown"
                    + "|how\\s+many.{0,20}(?:zero[- ]stock|out[- ]of[- ]stock)|(?:zero[- ]stock|out[- ]of[- ]stock).{0,20}(?:how\\s+many|count)).*"
    );
    private static final Pattern PURCHASE_SUMMARY = Pattern.compile(
            "(?is).*(?:采购|进货|采购单|purchases?|purchase\\s+orders?|procurement).*(?:多少|金额|成本|花了|合计|汇总|排行|排名|最多|供应商|记录|spend|spent|cost|total|how\\s+much|ranking|top|report|summary|history).*"
                    + "|.*(?:多少|金额|成本|花了|合计|汇总|排行|排名|最多|spend|spent|cost|total|how\\s+much|ranking|top|history).*(?:采购|进货|采购单|purchases?|purchase\\s+orders?|procurement).*"
    );
    private static final Pattern UNSUPPORTED_PURCHASE_SCOPE = Pattern.compile(
            "(?is).*(?:未收(?:货|到)?|待收|在途|还没(?:有)?收到|没收到|未到货|open\\s+(?:purchase\\s+)?orders?|outstanding\\s+(?:purchase\\s+)?orders?|pending\\s+(?:purchase\\s+)?orders?|not\\s+(?:yet\\s+)?received|采购退货|采购退款|return[^a-z]?credit).*"
    );
    private static final Pattern CUSTOMER_OWING_SUMMARY = Pattern.compile(
            "(?is).*(?:客户|顾客|会员|客户账户|customers?|clients?|accounts?).{0,20}"
                    + "(?:一共|总共|合计|账面|总)?\\s*(?:欠|欠款|欠账|余额|应收|owing|receivables?|balance).{0,20}"
                    + "(?:多少钱|总额|合计|一共|总共|多少|total|sum|how\\s+much).*"
                    + "|.*\\bhow\\s+much\\s+do\\s+(?:customers?|clients?)\\s+owe\\b.*"
                    + "|.*\\btotal\\s+(?:customer\\s+|client\\s+)?(?:owing|receivables?|balances?)\\b.*"
                    + "|.*\\baccounts?\\s+receivable\\b.*"
    );
    private static final Pattern COST_COVERAGE = Pattern.compile(
            "(?is).*(?:成本覆盖|成本缺失|缺(?:少)?成本|没有成本|无成本|cost\\s+coverage|missing\\s+costs?|without\\s+costs?|lack(?:s|ing)?\\s+costs?|no\\s+cost).*"
    );
    private static final Pattern STOCK_VALUE_SCOPE = Pattern.compile(
            "(?is)(?:库存|存货).{0,12}(?:资金占用|占用资金|成本价值|价值|金额|值)"
                    + "|\\b(?:inventory|stock)\\s+(?:value|cash|capital)\\b"
                    + "|\\bcash\\s+tied\\s+up\\s+in\\s+(?:inventory|stock)\\b");
    private static final Pattern EXPLICIT_STOCK_VALUE_LIMIT = Pattern.compile(
            "(?is)(?:前\\s*(?:\\d+|[〇零一二两三四五六七八九十百]+)(?:\\s*(?:名|个|款|件|位))?"
                    + "|\\btop\\s*\\d+"
                    + "|\\b(?:\\d+|[一二两三四五六七八九十]+)\\s+(?:products?|items?|skus?)"
                    + "|(?:\\d+|[一二两三四五六七八九十]+)\\s*(?:个|款|件|名)\\s*(?:商品|产品|单品|products?|items?))");
    private static final Pattern DAILY_SALES_TREND = Pattern.compile(
            "(?is).*(?:每天|每日|逐日|按天|按日)(?:的)?(?:销售额?|营业额|流水|营收|业绩|销售情况|销售趋势|销售).*"
                    + "|.*(?:销售|营业额|流水|营收|业绩)(?:额|情况|趋势)?(?:按天|按日|每天|每日|逐日|的趋势|趋势).*"
                    + "|.*哪(?:一)?天(?:的)?(?:营业额|销售额?|流水|营收|业绩).*"
                    + "|.*(?:营业额|销售额?|流水|营收|业绩).{0,2}哪(?:一)?天.*"
                    + "|.*哪(?:一)?天.{0,6}(?:生意|销售|营业|营收|流水|业绩)(?:最好|最高|最旺|最差|最低|最淡).*"
                    + "|.*哪(?:一)?天.{0,8}(?:卖得?|销量).{0,4}(?:最好|最旺|最差|最淡|最高|最低).*"
                    + "|.*(?:生意|销售|营业|营收|流水|业绩)(?:最好|最高|最旺|最差|最低|最淡).{0,6}(?:的是)?哪(?:一)?天.*"
                    + "|.*\\bdaily.{0,12}(?:sales|revenue|trade|takings).*"
                    + "|.*\\b(?:sales|revenue|trade|takings).{0,12}(?:daily|day[- ]by[- ]day|each day|by day|trend).*"
                    + "|.*\\bwhich\\s+day(?:\\s+(?:had|has|was|were|is|saw|with))?(?:\\s+the)?(?:\\s+(?:highest|lowest|best|worst|most|least))?\\s+(?:sales|revenue|trade|takings).*"
                    + "|.*\\bwhich\\s+day\\b.{0,24}\\b(?:sold|sell|sells|selling)\\b.{0,12}\\b(?:best|worst|most|least|highest|lowest)\\b.*"
                    + "|.*\\bwhich\\s+day\\b.{0,24}\\b(?:best|worst)\\b.{0,16}\\b(?:sales|revenue|trade|takings)\\b.*"
                    + "|.*\\b(?:best|busiest|worst|slowest)\\s+(?:sales\\s+)?day\\b.*"
    );
    private static final Pattern DAILY_SALES_WORDING = Pattern.compile(
            "(?is).*(?:每天|每日|逐日|按天|按日|哪(?:一)?天|哪天|daily|day[- ]by[- ]day|each day|which\\s+day|best\\s+.*day|worst\\s+.*day).*"
    );
    /**
     * “哪个商品卖得最好？按销售额” is one question with an explicit metric,
     * not a ranking question followed by a separate store-sales question.
     * Keep the qualifier attached so the compound planner must not split it.
     */
    private static final Pattern TRAILING_REVENUE_QUALIFIER = Pattern.compile(
            "(?is)^.*?(?:(?:最畅销|最热卖|最受欢迎).{0,8}(?:商品|产品|货|酒).{0,10}"
                    + "(?:按|以|by)\\s*(?:销售额|销售收入|营收|营业额|revenue|turnover|takings|sales(?:\\s+value)?)(?:来)?(?:排序|计算|算|看|排名)?[?.!。！？]*$"
                    + "|(?:哪个|哪款|哪一(?:款)?|什么).{0,10}(?:商品|产品|货|酒)"
                    + ".{0,24}(?:卖[得的]?最好|卖[得的]?最多|卖[得的]?好|最畅销|最热卖|最受欢迎|销量最高|卖最多)"
                    + ".{0,8}(?:按|以|by)\\s*(?:销售额|销售收入|营收|营业额|revenue|turnover|takings|sales(?:\\s+value)?)"
                    + "(?:来)?(?:排序|计算|算|看|排名)?[?.!。！？]*$)"
                    + "|^.*?\\b(?:which|what)\\s+(?:product|item).{0,24}\\b(?:sold|sells?)\\s+(?:the\\s+)?(?:most|best)\\b"
                    + ".{0,30}\\b(?:by|in terms of)\\s+(?:sales|revenue|turnover|takings)(?:\\s+value)?\\s*[?.!]*$");
    /** Total revenue wording for a category-scoped sales question. */
    private static final Pattern CATEGORY_REVENUE_METRIC = Pattern.compile(
            "(?is)(?:营业额|销售额|销售收入|营业收入|营收|销售收入|收入|sales|revenue|takings|turnover)");
    /** Ranking, unit-count, share and comparison wording keeps its own route. */
    private static final Pattern CATEGORY_REVENUE_EXCLUDED = Pattern.compile(
            "(?is)(?:最高|最低|最多|最少|最大|排行|排名|排第|前\\s*(?:\\d+|[〇零一二两三四五六七八九十百]+)"
                    + "|top\\s*\\d+|\\btop\\b|\\bbest\\b|\\bhighest\\b|\\bmost\\b|\\branking\\b|\\branked\\b"
                    + "|占比|比例|百分比|\\bshare\\b|percent"
                    + "|销量|件数|售出件数|\\bunits?\\b|\\bquantit(?:y|ies)\\b"
                    + "|多少(?:瓶|罐|箱|听|件)|瓶数|罐数"
                    + "|\\bby\\s+(?:sales|revenue)\\b|排名第)");
    /**
     * "A and B — which is higher/better?" asks for a comparison the native templates do not
     * calculate. Do not let a metric token ("sales"/"销量") route it to one side's report.
     */
    private static final Pattern AMBIGUOUS_CHOICE_COMPARISON = Pattern.compile(
            "(?is)(?:和|与|跟|还是|以及|对比|相比|\\bvs\\.?\\b).{0,32}"
                    + "(?:哪个|哪一种|哪一款|哪一个|哪类|谁).{0,12}"
                    + "(?:(?:更|最)?(?:高|多|好|低|少)|畅销|热卖|受欢迎|卖得更好|卖得更多|销量更高|营收更高|销售额更高)"
                    + "|(?:哪个|哪一种|哪一款|哪一个|哪类|谁).{0,12}"
                    + "(?:(?:更|最)?(?:高|多|好|低|少)|畅销|热卖|受欢迎|卖得更好|卖得更多|销量更高|营收更高|销售额更高)"
                    + ".{0,24}(?:还是|或|\\bor\\b)"
                    + "|(?:和|与|跟).{0,32}(?:相比|对比|比较).{0,16}(?:怎么样|如何|哪个|谁|高|多|好|差)"
                    + "|(?:销量|销售额|营业额|利润|毛利|客单价|件数|成交|订单|库存).{0,18}比.{0,18}"
                    + "(?:更高|更多|更好|更?高|更?多|更?好|更低|更少|增长|下降|高多少|多多少|贵|便宜)"
                    + "|(?i)\\bwhich\\b.{0,60}\\b(?:higher|better|more popular|outsell\\w*|sold more|sells more)\\b"
                    + ".{0,60}\\bor\\b"
                    + "|(?i)\\bwhich\\b.{0,60}\\bor\\b.{0,60}"
                    + "\\b(?:higher|better|more popular|outsell\\w*|sold more|sells more)\\b"
                    + "|(?i)\\b(?:which|who)\\b.{0,50}\\b(?:higher|better|more|lower|less|bigger|greater|outsell\\w*|sold more|sells more)\\b"
                    + "|(?i)\\b(?:higher|better|greater|lower|less|more profitable)\\s+than\\b"
                    + "|(?i)\\b(?:did|do|does|would|will|has|have)\\b.{0,60}\\b(?:outsell\\w*|outperform\\w*|sell\\s+more|sold\\s+more|sell\\s+better|sold\\s+better|beat)\\b"
    );
    private static final Pattern UNRESOLVED_CROSS_RESULT_REFERENCE = Pattern.compile(
            "(?is)(?:它们|他们|她们|它的?|其(?:销售额|销量|营业额|库存|毛利|利润|客单价)|"
                    + "该品类|这个品类|那个品类|该分类|这个分类|该商品|这个商品|那个商品|"
                    + "这些商品|这几款|这几个商品|上述(?:商品|品类)?|前者|后者|"
                    + "\\btheir\\b|\\bits\\b|\\bthese\\s+products?\\b|\\bthose\\s+products?\\b|"
                    + "\\bthat\\s+categor(?:y|ies)\\b|\\bthis\\s+categor(?:y|ies)\\b|"
                    + "\\bthe\\s+same\\s+products?\\b)"
    );
    static final Pattern DEAD_STOCK_COLLOQUIAL = Pattern.compile(
            "(?is)(?!.*卖[得的]?最好)(?!.*卖[得的]?好)(?!.*卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖))(?!.*比较好卖)(?!.*sold most).*(?:"
                    + "最近(?:一段时间|这段时间)?(?:哪款|哪一款|哪些|什么).{0,16}(?:酒|葡萄酒|红酒|白酒|啤酒|威士忌).{0,8}滞销|"
                    + "(?:哪款|哪一款).{0,16}(?:酒|葡萄酒|红酒|白酒|啤酒|威士忌).{0,8}滞销|"
                    + "(?:啤酒|葡萄酒|红酒|白酒|威士忌|零食|饮料|可乐)(?:类)?(?:的)?滞销|"
                    + "(?:哪些|什么).{0,8}(?:商品|产品|酒).{0,8}卖不动|卖不动.{0,8}(?:酒|商品|产品)|"
                    + "慢销(?:商品|产品)?|卖不出去.{0,8}(?:酒|商品|产品)?|"
                    + "slow[- ]?moving\\s+(?:stock|products?|wines?|items?)|"
                    + "(?:which|what)\\s+wines?\\s+(?:are\\s+)?slow[- ]?moving|"
                    + "有哪些(?:滞销商品|滞销品)|滞销商品有哪些"
                    + ").*"
    );
    private static final Pattern RAW_SQL_STATEMENT = Pattern.compile(
            "(?is)\\b(?:select\\s+.+?\\s+from\\s+|insert\\s+into\\s+|update\\s+[\\w.]+\\s+set\\s+|"
                    + "delete\\s+from\\s+|drop\\s+(?:table|schema|database)\\s+|"
                    + "alter\\s+(?:table|schema)\\s+|truncate\\s+(?:table\\s+)?)[\\w.]+"
    );
    private static final Pattern SQL_MUTATION = Pattern.compile(
            "(?is)\\b(?:insert\\s+into|update\\s+[\\w.]+\\s+set|delete\\s+from|"
                    + "drop\\s+(?:table|schema|database)|alter\\s+(?:table|schema)|truncate(?:\\s+table)?)\\b"
    );

    private static final Pattern ADHOC = Pattern.compile(
            "分别|混[合问]|"
                    + "best-performing|"
                    + "sales\\s+and\\s+(?:units|quantit(?:y|ies))|(?:units|quantit(?:y|ies))\\s+and\\s+sales|"
                    + "对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|差多少|compare(?:d|s|ing)?|comparison|versus|\\bvs\\b|"
                    + "how many .*invoices|invoice.*(?:received|total|count)|"
                    + "(?:pricing|price).*?(?:report|history)|(?:report|history).*?(?:pricing|price)|"
                    + "(?:pricing|price).*?suggestions?.*?(?:last|past|previous|yesterday|week|month)|"
                    + "(?:定价|价格).*?(?:报告|历史)|"
                    + "(?:上周|昨天|上个月|本月).*?(?:价格|定价).*?(?:建议|推荐)|"
                    + "(?:价格|定价).*?(?:建议|推荐).*?(?:上周|昨天|上个月|本月)|"
                    + "(?:how much|how many|what (?:was|were)).*(?:purchase|purchases|replenishment|restock(?:ing)?).*(?:report|history|cost|spend|spent|paid|last|past|previous|yesterday|week|month)|"
                    + "(?:purchase|purchases|replenishment|restock(?:ing)?).*?(?:report|history|cost|spend|spent|paid|last|past|previous|yesterday|week|month)|"
                    + "(?:spend|spent|paid|payment|cost).*?(?:purchase|purchases|replenishment|restock(?:ing)?)|"
                    + "(?:上周|昨天|上个月|本月|最近\\d+天).*?(?:采购|补货|进货).*?(?:记录|历史|花了|成本|多少钱|报告|支出|金额)|"
                    + "(?:采购|补货|进货).*?(?:记录|历史|花了|成本|多少钱|报告|支出|金额).*?(?:上周|昨天|上个月|本月|最近\\d+天)|"
                    + "supplier.*(?:pay|paid|payment|spend)|(?:pay|paid|payment|spend).*supplier|"
                    + "invoice.*(?:cost|price|paid|pay|spend|spent|total|amount)|"
                    + "(?:pay|paid|payment|cost|spend|spent).{0,40}invoice|"
                    + "(?:发票|账单).*(?:花了|多少钱|费用|成本)|(?:花了|支付了|付了).{0,12}(?:发票|账单)|"
                    + "发票.*(?:多少|数量|总额)|供应商.*(?:付款|支出)|"
                    + "\\bdrop\\b|\\balter\\b|\\btruncate\\b|"
                    + "why are sales|why .*down",
            Pattern.CASE_INSENSITIVE
    );

    private ReportAdhocRouter() {}

    private static boolean mentionsPeriod(String question) {
        return QueryAgentPlanValidator.mentionsPeriod(question, java.util.Map.of());
    }

    /**
     * A total revenue question scoped to one merchandise category, such as
     * "昨天啤酒营业额是多少？". It is a category-filtered sales report, not a
     * store-wide total: the previous routing dropped the category and answered
     * with the whole-store number. Ranking ("最高/前N/top"), unit-count, share
     * and mixed-metric wording stay on their own routes.
     */
    public static boolean isCategoryRevenueQuestion(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        if (isRawSqlStatement(question) || containsSqlMutation(question)) {
            return false;
        }
        if (ReportQuestionSlots.explicitCategoryHint(question) == null) {
            return false;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (CATEGORY_REVENUE_EXCLUDED.matcher(q).find()) {
            return false;
        }
        return CATEGORY_REVENUE_METRIC.matcher(q).find();
    }

    public static boolean shouldUseNl2Sql(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (PRODUCT_PROFIT_RANKING.matcher(q).matches() || PRODUCT_MARGIN_RANKING.matcher(q).matches()
                || SALES_ADJUSTMENTS.matcher(q).matches() || PAYMENT_MIX.matcher(q).matches()
                || REGISTER_CLOSURES.matcher(q).matches() || INVENTORY_HEALTH.matcher(q).matches()
                || CUSTOMER_OWING_SUMMARY.matcher(q).matches() || COST_COVERAGE.matcher(q).matches()
                || DAILY_SALES_TREND.matcher(q).matches()) {
            return false;
        }
        if (PURCHASE_SUMMARY.matcher(q).matches()) {
            // Open/unreceived orders, returns and credits are not the recorded
            // received-order cost summary; keep them on the explicit unsupported path.
            return UNSUPPORTED_PURCHASE_SCOPE.matcher(q).matches();
        }
        if ((TOP_CATEGORY_SALES.matcher(q).matches() || TOP_CATEGORY_UNITS_PHRASE.matcher(q).matches())
                && !isRawSqlStatement(question)
                && !containsSqlMutation(question)) {
            return false;
        }
        if (TOP_CATEGORY_REVENUE.matcher(q).matches() && !isRawSqlStatement(question)
                && !containsSqlMutation(question)) {
            return false;
        }
        if (DEAD_STOCK_COLLOQUIAL.matcher(q).matches() && !isRawSqlStatement(question)
                && !containsSqlMutation(question)) {
            return false;
        }
        if (TOP_PRODUCT_SALES.matcher(q).matches() && !TOP_CATEGORY_SALES.matcher(q).matches()
                && !isRawSqlStatement(question) && !containsSqlMutation(question)) {
            return false;
        }
        if (isCategoryRevenueQuestion(question)) {
            return false;
        }
        if (TICKET_COUNT.matcher(q).find()) {
            return false;
        }
        if (STOCK_SUMMARY.matcher(q).matches() && !isStockQuantityRanking(question)) return false;
        if (isRawSqlStatement(question)) {
            return true;
        }
        // Exactly two explicit dates with one supported sales metric use the
        // native overview path rather than the unsupported-query gate.
        if (SALES_COMPARISON.matcher(q).matches() && !MIXED_METRICS.matcher(q).matches()
                && ExplicitReportDates.parsePair(question).isPresent()) {
            return false;
        }
        if (isRelativeRevenueComparison(question)) {
            return false;
        }
        return ADHOC.matcher(q).find();
    }

    /**
     * Completed relative-period revenue comparisons (yesterday vs the day before,
     * last week vs the week before last) use the native comparison report rather
     * than NL2SQL. In-progress periods and mixed metrics stay on their own paths.
     */
    private static boolean isRelativeRevenueComparison(String question) {
        return question != null && !MIXED_METRICS.matcher(question).matches()
                && RelativePeriodComparison.supports(question, LocalDate.now(AustraliaTime.ZONE));
    }

    /**
     * Mixed-unit, mixed-category and "A or B — which is better?" questions are not answerable
     * by choosing one native template. The caller returns a short clarification immediately.
     */
    public static boolean isUnsupportedComparison(String question) {
        if (question == null || question.isBlank()
                || !AMBIGUOUS_CHOICE_COMPARISON.matcher(question.trim()).find()) {
            return false;
        }
        // "昨天营业额比前天高了还是低了？" names two completed periods and
        // one shared revenue metric. The "比…高" branch of the ambiguity
        // pattern is about mixed metrics/choices, so it must not intercept a
        // comparison the native relative-period report can answer.
        return !isRelativeRevenueComparison(question);
    }

    /** True only for the product ranking by sales value, not a storewide revenue total. */
    public static boolean isProductRevenueRanking(String question) {
        return question != null && !question.isBlank()
                && (TOP_PRODUCT_REVENUE.matcher(question.trim().toLowerCase(Locale.ROOT)).matches()
                || TRAILING_REVENUE_QUALIFIER.matcher(question.trim()).matches());
    }

    /**
     * Top-product ranking capability stated unambiguously by the wording of the
     * question itself, regardless of whether a period was named. Used only to
     * keep a clarification attached to the capability the user actually asked
     * about; it never executes a query or invents a period.
     */
    public static String topRankingCapability(String question) {
        if (question == null || question.isBlank()
                || isRawSqlStatement(question) || containsSqlMutation(question)) {
            return "";
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (PRODUCT_MARGIN_RANKING.matcher(q).matches()) return "report_top_product_margin";
        if (PRODUCT_PROFIT_RANKING.matcher(q).matches()) return "report_top_product_profit";
        if (isProductRevenueRanking(question)) return "report_top_product_revenue";
        if (TOP_PRODUCT_SALES.matcher(q).matches()
                && !TOP_CATEGORY_SALES.matcher(q).matches()
                && !TOP_CATEGORY_UNITS_PHRASE.matcher(q).matches()
                && !TOP_CATEGORY_REVENUE.matcher(q).matches()) {
            return "report_top_product";
        }
        return "";
    }

    /** True only when the trailing metric qualifier belongs to the ranking itself. */
    public static boolean hasTrailingRevenueQualifier(String question) {
        return question != null && !question.isBlank()
                && TRAILING_REVENUE_QUALIFIER.matcher(question.trim()).matches();
    }

    /**
     * A same-turn pronoun/"that category" follow-up needs entity data from the previous
     * answer. Until a part can safely consume that entity set, clarify instead of ranking
     * the whole store or returning an unrelated custom-query refusal.
     */
    public static boolean needsReferenceClarification(String question) {
        if (question == null || question.isBlank()
                || !UNRESOLVED_CROSS_RESULT_REFERENCE.matcher(question).find()) {
            return false;
        }
        String trimmed = question.trim();
        long questionMarks = trimmed.chars().filter(ch -> ch == '?' || ch == '？').count();
        return questionMarks >= 2 || trimmed.matches(".*[，,；;].*");
    }

    public static boolean isRawSqlStatement(String question) {
        if (question == null) return false;
        String trimmed = question.trim();
        var matcher = RAW_SQL_STATEMENT.matcher(trimmed);
        if (!matcher.find()) return false;
        String prefix = trimmed.substring(0, matcher.start()).trim();
        return prefix.isEmpty() || prefix.matches("(?is)(?:please\\s+)?(?:run|execute)(?:\\s+sql\\s*:\\s*)?");
    }

    public static boolean containsSqlMutation(String question) {
        return question != null && SQL_MUTATION.matcher(question).find();
    }

    public static boolean canOverride(String intent) {
        return intent == null || OVERRIDE_FROM.contains(intent);
    }

    public static String maybeOverride(String question, String intent) {
        if (question == null || question.isBlank()) {
            return intent;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (CUSTOMER_OWING_SUMMARY.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)) {
            return "report_customer_owing_summary";
        }
        if (COST_COVERAGE.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)) {
            return "report_cost_coverage";
        }
        if (DAILY_SALES_TREND.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_sales_by_day";
        }
        if (PURCHASE_SUMMARY.matcher(q).matches() && canOverride(intent)
                && !UNSUPPORTED_PURCHASE_SCOPE.matcher(q).matches()
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_purchase_summary";
        }
        if (INVENTORY_HEALTH.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)) {
            return "report_inventory_health";
        }
        if (REGISTER_CLOSURES.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_register_closures";
        }
        if (PAYMENT_MIX.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_payment_mix";
        }
        if (SALES_ADJUSTMENTS.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_sales_adjustments";
        }
        if ((PRODUCT_MARGIN_RANKING.matcher(q).matches() || PRODUCT_PROFIT_RANKING.matcher(q).matches())
                && canOverride(intent) && !isRawSqlStatement(question) && !containsSqlMutation(question)) {
            return PRODUCT_MARGIN_RANKING.matcher(q).matches()
                    ? "report_top_product_margin" : "report_top_product_profit";
        }
        if (TOP_CATEGORY_REVENUE.matcher(q).matches() && canOverride(intent)
                && !isRawSqlStatement(question) && !containsSqlMutation(question)
                && (intent != null || mentionsPeriod(question))) {
            return "report_top_category_revenue";
        }
        if ((TOP_CATEGORY_SALES.matcher(q).matches() || TOP_CATEGORY_UNITS_PHRASE.matcher(q).matches())
                && !isRawSqlStatement(question)
                && !containsSqlMutation(question) && canOverride(intent)
                && (intent != null || mentionsPeriod(question))) {
            return "report_top_category";
        }
        if (isProductRevenueRanking(question) && !isRawSqlStatement(question)
                && !containsSqlMutation(question) && canOverride(intent)) {
            // A missing period must go through the classifier/query-agent
            // clarification gate, not this deterministic shortcut. A caller
            // that already has a classified intent is reviewing legacy output
            // and may keep the revenue route.
            if (intent != null || mentionsPeriod(question)) {
                return "report_top_product_revenue";
            }
        }
        if (DEAD_STOCK_COLLOQUIAL.matcher(q).matches() && !isRawSqlStatement(question)
                && !containsSqlMutation(question) && canOverride(intent)) {
            return "report_dead_stock";
        }
        if (TOP_PRODUCT_SALES.matcher(q).matches() && !TOP_CATEGORY_SALES.matcher(q).matches()
                && !isRawSqlStatement(question) && !containsSqlMutation(question) && canOverride(intent)
                && (intent != null || mentionsPeriod(question))) {
            return "report_top_product";
        }
        if (isCategoryRevenueQuestion(question) && canOverride(intent)
                && (intent != null || mentionsPeriod(question))) {
            return "report_sales";
        }
        if (STOCK_SUMMARY.matcher(q).matches() && !isStockQuantityRanking(question) && canOverride(intent)) {
            return "report_stock_summary";
        }
        if (SALES_COMPARISON.matcher(q).matches() && !MIXED_METRICS.matcher(q).matches()
                && ExplicitReportDates.parsePair(question).isPresent() && canOverride(intent)) {
            return "report_sales";
        }
        if (isRelativeRevenueComparison(question) && canOverride(intent)) {
            return "report_sales";
        }
        if (TICKET_COUNT.matcher(q).find() && SALES_METRIC.matcher(q).find()
                && !AVERAGE_TICKET.matcher(q).find() && canOverride(intent)) {
            return "report_sales";
        }
        if (TICKET_COUNT.matcher(q).find() && canOverride(intent)) {
            return "report_aov";
        }
        if (ENGLISH_TOTAL_UNITS.matcher(q).matches() && canOverride(intent)
                && (intent != null || mentionsPeriod(question))) {
            return "report_qty";
        }
        // The native sales overview owns the audited gross-profit calculation.
        // Keep profit questions on that deterministic path instead of the
        // intentionally disabled arbitrary-query route.
        if (Pattern.compile("利润|毛利|profit|margin", Pattern.CASE_INSENSITIVE).matcher(q).find()
                && canOverride(intent)) {
            return "report_sales";
        }
        if (shouldUseNl2Sql(question) && canOverride(intent)) {
            return "report_adhoc";
        }
        return intent;
    }

    public static boolean asksForTicketCount(String question) {
        return question != null && TICKET_COUNT.matcher(question).find();
    }

    /** Wording belongs to the refunds/discounts summary, independent of whether a period was supplied. */
    public static boolean isSalesAdjustmentQuestion(String question) {
        if (question == null || question.isBlank()) return false;
        return SALES_ADJUSTMENTS.matcher(question).matches()
                && !isRawSqlStatement(question) && !containsSqlMutation(question);
    }

    /**
     * True for an unsupported ranking of products by on-hand stock quantity.
     * Stock-value ranking is a different, supported report and is excluded by
     * the value/cost vocabulary check.
     */
    public static boolean isStockQuantityRanking(String question) {
        return question != null && !question.isBlank()
                && STOCK_QUANTITY_RANKING.matcher(question).find()
                && !STOCK_VALUE_CONTEXT.matcher(question).find();
    }

    public static boolean mentionsDailySalesWording(String question) {
        return question != null && DAILY_SALES_WORDING.matcher(question).matches();
    }

    /**
     * A daily wording that is not the unambiguous whole-store revenue phrasing
     * must not fall through to a different ranking or silently drop its
     * category/brand/product scope.
     */
    public static boolean hasUnsupportedDailySalesScope(String question) {
        if (!mentionsDailySalesWording(question)) return false;
        String q = question.toLowerCase(Locale.ROOT);
        boolean hasSalesMetric = q.matches("(?is).*(?:销售额?|营业额|流水|营收|业绩|销量|件数|利润|毛利|units?|quantity|qty|sales|revenue|trade|takings|profit|margin).*");
        return hasSalesMetric && !DAILY_SALES_TREND.matcher(question).matches();
    }

    /** Purchase-cost wording that belongs to the received-order report, independent of whether a period was supplied. */
    public static boolean isPurchaseSummaryQuestion(String question) {
        if (question == null || question.isBlank()) return false;
        String q = question.toLowerCase(Locale.ROOT);
        return PURCHASE_SUMMARY.matcher(q).matches() && !UNSUPPORTED_PURCHASE_SCOPE.matcher(q).matches();
    }

    /** Wording belongs to the payment-method report even when no period was supplied. */
    public static boolean isPaymentMixQuestion(String question) {
        if (question == null || question.isBlank()) return false;
        return PAYMENT_MIX.matcher(question.toLowerCase(Locale.ROOT)).matches();
    }

    /** The stock-value report is fixed to eight rows; an explicit top-N is rejected, never truncated. */
    public static boolean asksForStockValueLimit(String question) {
        return question != null && STOCK_VALUE_SCOPE.matcher(question).find()
                && EXPLICIT_STOCK_VALUE_LIMIT.matcher(question).find();
    }

    /** Include completed-sale transaction counts when the user asks for sales/profit and 笔数 in one answer. */
    public static boolean includeSalesTransactionCount(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        if (asksForTicketCount(question)) {
            return true;
        }
        String q = question.toLowerCase(Locale.ROOT);
        boolean salesContext = SALES_METRIC.matcher(q).find();
        boolean ticketContext = Pattern.compile(
                "笔数|交易笔数|订单数|多少笔|多少单|几笔",
                Pattern.CASE_INSENSITIVE).matcher(q).find();
        return salesContext && ticketContext;
    }
}
