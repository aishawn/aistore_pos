package com.orithos.modules.ai;

import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.report.ReportAdhocRouter;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic shortcuts for high-frequency cashier utterances.
 * Matched before the classify LLM so pill actions and common phrases skip model latency.
 */
public final class AssistantFastPathRouter {

    private static final Pattern TODAY_SALES = Pattern.compile(
            "^(?:today'?s?\\s+sales|sales\\s+today|show(?:\\s+me)?\\s+today'?s?\\s+sales|"
                    + "what were today'?s?\\s+sales|today'?s?\\s+takings|how did we do today|"
                    + "how much did we (?:make|take|sell) today|what did we (?:make|take|sell) today|how were (?:sales|we) today|"
                    + "what(?:'s| is) (?:our )?(?:sales|revenue|takings|turnover) today|"
                    + "what(?:'s| is) today'?s? (?:sales|revenue|takings|turnover)|"
                    + "今日销售额?|今天销售额?|今天卖了多少(?:钱|金额)?|今天营业额?(?:是)?(?:多少)?|今天流水|今天收入多少|今日收入多少|今天赚了多少)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YESTERDAY_TRADE = Pattern.compile(
            "^(?:how did we trade yesterday|how was trade yesterday|what was trade like yesterday|"
                    + "how did yesterday(?:'s)? trade go|yesterday(?:'s)? trade|"
                    + "昨天生意怎么样|昨日生意如何|昨天生意如何|昨天(?:的)?业绩怎么样)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YESTERDAY_OVERALL_PERFORMANCE = Pattern.compile(
            "^(?:昨天|昨日)(?:的)?(?:整体)?(?:销量|销售|生意|业绩|经营|营业)(?:整体)?"
                    + "(?:情况|表现)?(?:如何|怎么样|怎样)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YESTERDAY_SALES = Pattern.compile(
            "^(?:yesterday'?s?\\s+sales|sales\\s+yesterday|show(?:\\s+me)?\\s+yesterday'?s?\\s+sales|"
                    + "what (?:were|was) yesterday'?s?\\s+(?:sales|revenue|takings|turnover)|yesterday'?s?\\s+takings|"
                    + "how much did we (?:make|take|sell) yesterday|how much (?:were|was) (?:(?:our|the) )?(?:sales|revenue|takings|turnover) yesterday|"
                    + "what did we (?:make|take|sell) yesterday|how were (?:sales|we) yesterday|"
                    + "how (?:were|was) yesterday'?s? (?:sales|revenue|takings|turnover)|"
                    + "what (?:were|was) (?:our )?(?:sales|revenue|takings|turnover) yesterday|"
                    + "what(?:'s| is) (?:our )?(?:sales|revenue|takings|turnover) yesterday|"
                    + "what(?:'s| is) yesterday'?s? (?:sales|revenue|takings|turnover)|"
                    + "how did yesterday'?s? (?:sales|revenue|takings|turnover) go|"
                    + "how did (?:sales|revenue|takings|turnover) go yesterday|"
                    + "what (?:were|was) (?:sales|revenue|takings|turnover) like yesterday|"
                    + "昨天销售额?|昨天卖(?:了)?多少(?:钱|金额)?|昨日卖(?:了)?多少(?:钱|金额)?|昨天营业额?|昨天收入多少|(?:昨天|昨日)(?:的)?(?:销售额|营业额|流水|收入)(?:如何|怎么样|(?:是|有)?多少)?|"
                    + "昨天(?:生意|业绩)(?:如何|怎么样)|(?:昨天|昨日)(?:销售|营业)?(?:情况|表现)(?:如何|怎么样)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YESTERDAY_GST_SALES = Pattern.compile(
            "^(?:what (?:were|was) (?:our )?yesterday'?s? (?:sales|revenue|takings|turnover) (?:including|incl\\.?|inc\\.?) gst|"
                    + "yesterday'?s? (?:sales|revenue|takings|turnover) (?:including|incl\\.?|inc\\.?) gst|"
                    + "(?:昨天|昨日)(?:的)?(?:销售额|营业额|流水|收入)(?:含|包含)\\s*(?:商品及服务税|gst))[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YESTERDAY_PROFIT = Pattern.compile(
            "^(?!.*(?:商品|产品|哪款|哪个|哪些|哪类|品类|最高|排名|排行|员工|门店|products?|items?|most profitable|highest|ranking))"
                    + "(?:(?:what was|what is|what's|show(?: me)?|tell me) (?:our )?(?:gross )?(?:profit|margin) (?:for )?yesterday|"
                    + "yesterday'?s? (?:gross )?(?:profit|margin)|"
                    + "(?:what were|show(?: me)?) (?:our )?sales and (?:gross )?profit yesterday|"
                    + "昨天.*(?:利润|毛利).*|(?:利润|毛利).*昨天.*)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SALES_RANGE = Pattern.compile(
            "^(?:(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?(?:last|past|previous)\\s+\\d+\\s+days?|"
                    + "how much did we (?:make|take|sell)\\s+in the (?:last|past|previous)\\s+\\d+\\s+days?|"
                    + "(?:last|past|previous)\\s+\\d+\\s+days?\\s+(?:sales|revenue|takings|turnover)|"
                    + "(?:近|最近|过去)\\s*\\d+\\s*天(?:的)?(?:销售额?|营业额|流水)(?:(?:是|有)?(?:多少|怎么样|如何))?|"
                    + "(?:近|最近)一(?:周|星期)(?:的)?(?:销售额?|营业额|流水)(?:(?:是|有)?(?:多少|怎么样|如何))?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LAST_WEEK_SALES = Pattern.compile(
            "^(?:(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?(?:the\\s+)?(?:last|previous)\\s+week|"
                    + "how much did we (?:make|take|sell)\\s+(?:in\\s+)?(?:the\\s+)?last\\s+week|"
                    + "how much (?:was|were) (?:(?:our|the) )?(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?(?:the\\s+)?(?:last|previous)\\s+week|"
                    + "what did we (?:make|take|sell)\\s+(?:in\\s+)?(?:the\\s+)?last\\s+week|"
                    + "what were (?:our )?(?:sales|takings|revenue|turnover)\\s+(?:for\\s+(?:the\\s+)?last|last)\\s+week|"
                    + "上周(?:的)?(?:销售额?|营业额|流水|收入)(?:(?:是|有)?多少|怎么样|如何)?|"
                    + "上星期(?:的)?(?:销售额?|营业额|流水)(?:(?:是|有)?多少|怎么样|如何)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKEND_SALES = Pattern.compile(
            "^(?:(?:how did we trade|how did we do|how were we) (?:over )?(?:the )?(?:(?:last|past|previous) )?weekend|"
                    + "(?:how much did we (?:make|take|sell)|what were (?:our )?(?:sales|takings|revenue|turnover)) (?:over|during|in) (?:the )?(?:(?:last|past|previous) )?weekend|"
                    + "(?:sales|revenue|takings|turnover) (?:for |over |during )?(?:the )?(?:(?:last|past|previous) )?weekend|"
                    + "(?:(?:last|past|previous) )?weekend (?:sales|revenue|takings|turnover)|"
                    + "(?:上个|上|最近的)?周末(?:的)?(?:销售额?|营业额|流水|收入|生意|业绩)(?:如何|怎么样|多少)?|"
                    + "(?:周末|上个周末|上周末)(?:生意|业绩)(?:如何|怎么样)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern THIS_WEEK_SALES = Pattern.compile(
            "^(?:(?:what were|how (?:were|was)|show(?:\\s+me)?)\\s+(?:(?:our|the) )?(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?this\\s+week|"
                    + "(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?this\\s+week|"
                    + "how much did we (?:make|take|sell)\\s+this\\s+week|"
                    + "本周(?:销售额?|营业额|流水|收入)(?:多少|怎么样|如何)?|这周(?:销售额?|营业额|流水)(?:多少|怎么样|如何)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern THIS_MONTH_SALES = Pattern.compile(
            "^(?:(?:what were|how (?:were|was)|show(?:\\s+me)?)\\s+(?:(?:our|the) )?(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?this\\s+month|"
                    + "(?:sales|revenue|takings|turnover)\\s+(?:for\\s+)?this\\s+month|"
                    + "how much did we (?:make|take|sell)\\s+this\\s+month|"
                    + "本月(?:销售额?|营业额|流水|收入)(?:多少|怎么样|如何)?|这个月(?:销售额?|营业额|流水)(?:多少|怎么样|如何)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_TOKEN = Pattern.compile(
            "(?:\\b\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}\\b|\\b\\d{1,2}/\\d{1,2}/\\d{4}\\b|"
                    + "\\b\\d{1,2}(?:st|nd|rd|th)?[\\s,./-]+(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|"
                    + "jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "(?:[\\s,./-]+\\d{4})?\\b|"
                    + "\\b(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|"
                    + "sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)[\\s,./-]+\\d{1,2}"
                    + "(?:st|nd|rd|th)?(?:[\\s,./-]+\\d{4})?\\b|\\d{1,2}月\\d{1,2}[日号])",
            Pattern.CASE_INSENSITIVE);
    /**
     * Month-level qualifiers understood by ReportPeriodResolver. Kept separate
     * from DATE_TOKEN because a bare named month is a range, not a single day.
     * Bare "may" is intentionally excluded here: it is also a common modal verb.
     */
    private static final Pattern MONTH_PERIOD_TOKEN = Pattern.compile(
            "(?:上上个月|上上月|上上一个月|上个月|上一个月|上月|前一个月|前月|本月|本月份|这个月|这个月份|"
                    + "这一个月|这月|当月|当前月|当前月份)"
                    + "|\\b(?:this|current|last|previous|prior)\\s+month\\b"
                    + "|\\b(?:month[ -]to[ -]date|mtd)\\b"
                    + "|(?:近|最近|过去)\\s*(?:\\d+|[〇零一二两三四五六七八九十]+)\\s*(?:个月|月)"
                    + "|\\b(?:last|past|previous)\\s+(?:\\d+|[a-z]+(?:[- ][a-z]+)?)\\s+months?\\b"
                    + "|\\b(?:(?:(?:last|previous|this|next|coming)\\s+)?"
                    + "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|jun(?:e)?|jul(?:y)?|"
                    + "aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
                    + "(?:\\s+(?:of\\s+)?\\d{4}|,\\s*\\d{4})?)\\b"
                    + "|\\b(?:(?:last|previous|this|next|coming)\\s+may|may\\s+\\d{4})\\b"
                    + "|(?<![0-9个近整每几〇零一二三四五六七八九十百千万])"
                    + "(?:(?:(?:\\d{4}|[〇零一二三四五六七八九]{4})\\s*年(?:度)?|"
                    + "(?:今年|本年|去年|上年|上一年|前一年|前年|明年))\\s*(?:的)?\\s*)?"
                    + "(?:十[一二]?|[一二三四五六七八九]|[0-9]{1,2})\\s*月份?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SALES_MARKER = Pattern.compile(
            "\\b(?:sales|revenue|takings|turnover)\\b|销售额|营业额|流水",
            Pattern.CASE_INSENSITIVE);
    /**
     * A storewide sales shortcut must not swallow a ranking by a dimension that
     * has no revenue template (category, staff, supplier, customer, brand).
     * Those questions belong to the capability boundary; answering with the
     * whole-store total is a different measurement. The agent path can then
     * choose a supported template or explicitly refuse.
     */
    private static final Pattern NON_PRODUCT_DIMENSION = Pattern.compile(
            "(?i)(?:品类|类别|类目|分类|员工|店员|收银员|供应商|客户|顾客|品牌|"
                    + "\\bcategor(?:y|ies)\\b|\\bstaff\\b|\\bemployees?\\b|\\bsuppliers?\\b|"
                    + "\\bcustomers?\\b|\\bbrands?\\b)");
    private static final Pattern RANKING_TERM = Pattern.compile(
            "(?i)(?:最高|最多|最大|最好|排行|排名|前\\s*\\d+|\\btop\\b|\\bbest\\b|\\bhighest\\b|"
                    + "\\bmost\\b|\\branking\\b)");
    private static final Pattern DATED_SALES_AMOUNT_QUESTION = Pattern.compile(
            "\\bhow much did (?:we|the store) (?:make|take|sell)\\b|"
                    + "\\bwhat did (?:we|the store) (?:make|take|sell)\\b|"
                    + "\\bwhat were (?:our|the store'?s) takings\\b|"
                    + "卖了多少(?:钱|金额)?(?:[?？]|$)|收入多少|营业额多少|流水多少",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AVERAGE_TICKET_MARKER = Pattern.compile(
            "\\b(?:average\\s+(?:sale|ticket|transaction\\s+value)|average\\s+order\\s+value)\\b|客单价",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern QUANTITY_RANGE = Pattern.compile(
            "^(?:(?:units|quantity)\\s+sold\\s+(?:(?:last|past|previous)\\s+\\d+\\s+days?|this\\s+week)|(?:近|最近|过去)\\s*\\d+\\s*天\\s*(?:销量|销售数量)|这周(?:卖了多少件?|销量(?:是多少)?)|本周(?:卖了多少件?|销量(?:是多少)?))$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATED_TOTAL_QUANTITY = Pattern.compile(
            "^(?:(?:\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|昨天|昨日|今天|今日|"
                    + "(?:近|最近|过去)\\s*(?:\\d+|[一二三四五六七八九十]+)\\s*(?:天|日))\\s*)?"
                    + "(?:(?:一共|总共|合计)\\s*)?"
                    + "(?:(?:卖出|卖了|售出|销售)(?:了)?\\s*(?:多少|几)|(?:销量|销售量)\\s*(?:是|有)?\\s*(?:多少|几))"
                    + "\\s*(?:件|瓶|罐|个|单位)?\\s*(?:商品|产品)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TOTAL_QUANTITY_ONLY = Pattern.compile(
            "^(?:的\\s*)?(?:(?:一共|总共|合计)\\s*)?"
                    + "(?:(?:卖出|卖了|售出|销售)(?:了)?\\s*(?:多少|几)|(?:销量|销售量)\\s*(?:是|有)?\\s*(?:多少|几))"
                    + "\\s*(?:件|瓶|罐|个|单位)?\\s*(?:商品|产品)?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRODUCT_QUANTITY_SALES = Pattern.compile(
            "^(?:how many\\s+(.+?)\\s+(?:were|was)\\s+sold\\s+(?:yesterday|today)|"
                    + "(?:yesterday|today)\\s+(?:we\\s+)?sold\\s+how many(?:\\s+(?:bottles?|cans?|units?|items?))?\\s+(.+?)|"
                    + "(?:昨天|昨日|今天|今日)卖出(?:了)?多少(?:瓶|罐|件|个|包|盒)?\\s*(.+?))[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AMBIGUOUS_BUSINESS_STATUS = Pattern.compile(
            "^(?:how are we doing|how(?:'s| is) business|how is trade|how did we do|"
                    + "生意怎么样|店里生意怎么样|经营情况怎么样)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAD_STOCK_RANGE = Pattern.compile(
            "^(?:(?:show(?:\\s+me)?\\s+)?(?:the\\s+)?(?:dead\\s+stock|dead\\s+inventory|slow\\s+moving\\s+stock)\\s+(?:for\\s+)?(?:the\\s+)?(?:last|past|previous)\\s+(\\d+)\\s+days?|"
                    + "(?:(?:which|what)\\s+)?products?\\s+(?:have\\s+had\\s+)?no\\s+sales\\s+(?:for\\s+)?(?:last\\s+)?(\\d+)\\s+days?|"
                    + "(?:(?:which|what)\\s+)?products?\\s+(?:have\\s+had\\s+)?no\\s+sales\\s+(?:for\\s+)?(\\d+)\\s+days?|"
                    + "(?:(?:which|what)\\s+)?products?\\s+(?:have\\s+had\\s+|had\\s+)?no\\s+sales\\s+in\\s+the\\s+last\\s+(\\d+)\\s+days?|"
                    + "(?:连续|近|最近|过去)\\s*(\\d+)\\s*天(?:没有销售|无销售|没销售|未销售)的?(?:商品|产品)?(?:有哪些|有哪一些|列表)?|"
                    + "(?:哪些|什么)(?:商品|产品)(?:连续|近|最近|过去)\\s*(\\d+)\\s*天(?:没有销售|无销售|没销售|未销售)(?:的)?(?:有哪些|有哪一些|列表)?|"
                    + "(?:连续|近|最近|过去)\\s*(\\d+)\\s*天(?:没有销售|无销售|没销售|未销售)(?:的)?(?:商品|产品)(?:有哪些|有哪一些|列表)?|"
                    + "(?:近|最近|过去)\\s*(\\d+)\\s*天(?:内)?(?:有哪些|什么)(?:滞销商品|滞销品))?[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DEAD_STOCK_DEFAULT = Pattern.compile(
            "^(?:dead\\s+stock|dead\\s+inventory|slow\\s+moving\\s+stock|"
                    + "which\\s+products?\\s+have\\s+had\\s+no\\s+sales|"
                    + "哪些商品连续没有销售|哪些商品没有销售|有哪些(?:滞销商品|滞销品)|滞销商品|死库存|哪些是滞销品|"
                    + "最近(?:一段时间|这段时间)?(?:哪款|哪一款|哪些|什么).{0,16}(?:酒|葡萄酒|红酒|白酒|啤酒|威士忌).{0,8}滞销(?:了)?|"
                    + "(?:哪款|哪一款).{0,16}(?:酒|葡萄酒|红酒|白酒|啤酒|威士忌).{0,8}滞销(?:了)?|"
                    + "(?:啤酒|葡萄酒|红酒|白酒|威士忌|零食|饮料|可乐)(?:类)?(?:的)?滞销(?:了)?|"
                    + "(?:哪些|什么).{0,8}(?:商品|产品|酒).{0,8}卖不动|卖不动.{0,8}(?:酒|商品|产品)|"
                    + "慢销(?:商品|产品)?|slow[- ]?moving\\s+stock)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_VALUE = Pattern.compile(
            "^(?:(?:which\\s+)?(?:inventory|stock)(?:\\s+items?)?\\s+(?:tie|ties)\\s+up\\s+(?:the\\s+)?most\\s+(?:cash|money|capital)|"
                    + "(?:which\\s+)?(?:inventory|stock)\\s+(?:items?\\s+)?(?:use|hold)\\s+(?:the\\s+)?most\\s+(?:cash|money|capital)|"
                    + "(?:what|which)\\s+(?:inventory|stock)(?:\\s+items?)?\\s+(?:occupy|occupies|hold|holds|use|uses)\\s+(?:the\\s+)?most\\s+(?:cash|money|capital)|"
                    + "(?:which\\s+)?products?\\s+(?:have\\s+)?the\\s+(?:highest|most)\\s+(?:inventory\\s+)?value|"
                    + "how\\s+much\\s+(?:cash|money|capital)\\s+is\\s+tied\\s+up\\s+in\\s+(?:current\\s+)?(?:inventory|stock)|"
                    + "(?:(?:what(?:\\s+is|'s))\\s+)?(?:(?:the|our|my)\\s+)?(?:total\\s+)?(?:inventory|stock)\\s+value|"
                    + "(?:what(?:\\s+is|'s)\\s+)?(?:(?:the|our)\\s+)?(?:total\\s+)?value\\s+of\\s+(?:(?:our|the)\\s+)?(?:inventory|stock)|"
                    + "(?:what|how\\s+much)(?:\\s+is|'s)\\s+(?:(?:our|the|my)\\s+)?(?:inventory|stock)\\s+worth|"
                    + "(?:what(?:\\s+is|'s)|how\\s+much\\s+is)\\s+(?:(?:our|the|my)\\s+)?(?:(?:current|on.hand)\\s+)?(?:inventory|stock)\\s+(?:value|valuation)(?:[,;:]?\\s+including\\s+(?:inactive|discontinued)\\s+(?:products?|items?|stock))?|"
                    + "(?:哪些|什么)(?:库存|商品|产品)(?:占用|占用了|占着|压着)(?:最多|最高)(?:现金|资金|钱)|"
                    + "(?:当前|现在)(?:库存|存货)(?:占用|占了|压了)(?:多少|多少钱)(?:现金|资金|钱)?|"
                    + "库存(?:现金|资金)占用(?:最多|最高|排名)?|"
                    + "(?:库存|存货)(?:总)?价值(?:多少|是多少|有多高)?|"
                    + "(?:当前|现在)?(?:库存|存货)(?:的)?(?:总)?估值(?:多少|是多少|有多高)?|"
                    + "哪些(?:商品|产品)?库存价值(?:最高|最大))[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AGGREGATE_STOCK_QUESTION = Pattern.compile(
            "^(?:how many units (?:are )?(?:currently )?(?:in stock|on hand)|"
                    + "how many units of stock do we have|how much (?:stock|inventory) do we have|"
                    + "current stock (?:quantity|units)|"
                    + "how many products? (?:have )?negative stock|"
                    + "当前库存(?:有|是)?多少(?:件|个|数量)|现在库存(?:有|是)?多少(?:件|个|数量)|"
                    + "(?:当前|现在)(?:商品)?有多少库存|"
                    + "库存(?:总量|总数)(?:是)?(?:多少|有多少)|"
                    + "有多少商品库存是负数|有多少(?:件|个)?库存是负数|负库存(?:商品|库存)?有多少(?:件|个|数量)?|"
                    + "(?:当前|现在|目前)?(?:库存|存货)(?:一共|总共|合计|总计)?(?:有|共有)?多少(?:件|个|单位)?)"
                    + "[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CATEGORY_QUANTITY = Pattern.compile(
            "^how much\\s+(.+?)\\s+sold\\s+(?:this|last)\\s+week\\??$|^本周(.+?)(?:卖了多少|销量(?:是多少)?)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OPEN_SELL = Pattern.compile(
            "^(open\\s*(the\\s*)?(sell|cashier|register)(\\s*screen)?|进入收银界面|进入收银|打开收银|收银界面)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_PRODUCTS = Pattern.compile(
            "^(look\\s*up\\s*products?|search\\s*products?|查询产品|查找产品|产品查询)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_CUSTOMERS = Pattern.compile(
            "^(look\\s*up\\s*customers?|search\\s*customers?|find\\s*customers?|查询客户|查找客户|搜索客户|客户查询)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_SUPPLIERS = Pattern.compile(
            "^(?:show|open|view|list|search|find|look up|check)(?:\\s+me)?\\s+(?:the\\s+)?suppliers?(?:\\s+(?:list|directory|lookup))?$|"
                    + "^(?:supplier|suppliers)\\s+(?:list|directory|lookup)$|"
                    + "^(?:查看|打开|查询|搜索)供应商(?:列表|目录)?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_PRICE_LISTS = Pattern.compile(
            "^(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?price lists?|"
                    + "^(?:查看|打开|查询|搜索)(?:价目表|价格表)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_CUSTOMER_QUERY = Pattern.compile(
            "^(?:look\\s*up|search(?:\\s+for)?|find(?:\\s+me)?)\\s+(?:the\\s+)?customers?\\s+(?:for\\s+)?(.+?)[?.!]*$|"
                    + "^(?:can you|could you|please)\\s+(?:find|look\\s+for|search\\s+for)\\s+(?:the\\s+)?customer\\s+(.+?)[?.!]*$|"
                    + "^(?:帮我)?(?:查询|查找|搜索)(?:一下)?(?:客户|顾客)\\s*(.+?)[。！？?！]*$|"
                    + "^(?:帮我)?(?:查一下|查下)\\s*(?:客户|顾客)\\s+(.+?)[。！？?！]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOOKUP_PRODUCT_QUERY = Pattern.compile(
            "^(?:look\\s*up|search(?:\\s+for)?)\\s+(?:the\\s+)?(?:products?\\s+(?:for\\s+)?)?(?!(?:products?|product)[?.!]*$)(.+?)[?.!]*$|"
                    + "^find(?:\\s+me)?(?:\\s+the)?(?:\\s+product)?\\s+(?!me\\s+a\\s+wine\\b|products?$|a\\s+wine\\b|wine\\b)(.+?)[?.!]*$|"
                    + "^(?:can you|could you|please)\\s+(?:find|look\\s+for|search\\s+for)\\s+(?:the\\s+)?(?:product\\s+)?(?!a\\s+wine\\b|wine\\b)(.+?)[?.!]*$|"
                    + "^(?:帮我)?(?:查询|查找|搜索)(?:商品|产品)\\s*(.+?)[。！？]*$|"
                    + "^(?:帮我)?(?:查一下|查下)\\s*(?!(?:库存|商品|产品)\\b)(?!.*(?:库存|还有|剩|有多少))(.+?)[。！？?！]*$|"
                    + "^(?:帮我)?(?:搜一下|找一下)\\s*(?!产品[。！？?！]*$|商品[。！？?！]*$|库存[。！？?！]*$)(.+?)[。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CHECK_STOCK = Pattern.compile(
            "^(?:stock|inventory|check\\s*(?:stock|inventory)|stock\\s*list|show(?:\\s+me)?\\s+(?:the\\s+)?(?:stock|inventory)|"
                    + "what(?:'s| is)\\s+(?:in\\s+)?stock|what(?:'s| is)\\s+(?:our\\s+)?inventory|"
                    + "what\\s+stock\\s+do\\s+we\\s+have|what\\s+products?\\s+(?:do\\s+we\\s+have|are\\s+in\\s+stock)|"
                    + "how\\s+many\\s+(?:products?|items?)\\s+(?:do\\s+we\\s+have|are\\s+in\\s+stock)|"
                    + "show(?:\\s+me)?\\s+(?:the\\s+)?products?\\s+in\\s+stock|"
                    + "how(?:'s| is)\\s+(?:our\\s+)?stock(?:\\s+looking)?|inventory\\s+status|"
                    + "库存情况(?:怎么样|如何)?|现在库存怎么样|店里有什么库存|有什么现货|库存列表|查询库存|查看库存|库存查询)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LOW_STOCK = Pattern.compile(
            "^(?:(?:what|which)\\s+products?\\s+(?:are|is)\\s+(?:low|running low)\\s+(?:in stock|on stock)|"
                    + "(?:what|which)\\s+items?\\s+(?:are|is)\\s+(?:low|running low)\\s+(?:in stock|on stock)|"
                    + "(?:which|what)\\s+products?\\s+(?:may|might|could)\\s+(?:stock\\s*out|run\\s*out)\\s+(?:in|within)\\s+(?:the\\s+)?(?:next\\s+)?\\d+\\s+days?|"
                    + "(?:which|what)\\s+(?:products?|items?)\\s+(?:are\\s+)?(?:at\\s+)?risk\\s+of\\s+(?:stocking\\s+out|running\\s+out)\\s+(?:in|within)\\s+(?:the\\s+)?(?:next\\s+)?\\d+\\s+days?|"
                    + "(?:which|what)\\s+(?:products?|items?)\\s+(?:may|might|could)\\s+be\\s+out\\s+of\\s+stock\\s+(?:in|within)\\s+(?:the\\s+)?(?:next\\s+)?\\d+\\s+days?|"
                    + "(?:stockout|stock\\s*out)\\s+(?:risk|risks?)\\s+(?:(?:in|within|over)\\s+(?:the\\s+)?(?:next\\s+)?|next\\s+)\\d+\\s+days?|"
                    + "(?:未来|接下来|下)\\s*\\d+\\s*天(?:可能|或许|预计)?(?:断货|缺货|没货)|"
                    + "(?:哪些|什么)(?:商品|产品)(?:在|于)?未来\\s*\\d+\\s*天(?:可能|或许|预计)?(?:断货|缺货|没货)|"
                    + "(?:哪些|什么)商品(?:库存)?(?:偏低|快断货|需要补货)|低库存商品(?:有哪些|列表)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_CLARIFICATION = Pattern.compile(
            "^(?:why (?:can'?t|cannot) (?:you|we|i) find (?:the )?(?:stock|inventory|products?)|"
                    + "why (?:is|isn't|is not) (?:the )?(?:stock|inventory|product) (?:not )?(?:showing|appearing)|"
                    + "why (?:can't|cannot) i see (?:the )?(?:stock|inventory|results?)|"
                    + "why (?:can't|cannot) (?:i|we) find (?:the )?(?:stock|inventory|results?)|"
                    + "why (?:can't|cannot) (?:i|we) find (?:anything|anything in stock)|"
                    + "why (?:can't|cannot) (?:i|we) (?:see|find) anything(?: in (?:the )?(?:stock|inventory))?|"
                    + "why (?:is|isn't|is not) (?:the )?(?:stock|inventory) missing|"
                    + "why is nothing showing (?:for|in) (?:the )?(?:stock|inventory)|"
                    + "why (?:are|is) there no (?:stock|inventory|results?)(?: for (?:the )?(?:stock|inventory))?(?: showing| available)?|"
                    + "why can'?t i find anything(?: in stock)?|"
                    + "nothing comes up(?: for (?:the )?(?:stock|inventory))?|"
                    + "no results?(?: for (?:the )?(?:stock|inventory))?|"
                    + "(?:the )?(?:stock|inventory) has no results?|"
                    + "(?:the )?(?:stock|inventory) search is (?:blank|empty)|"
                    + "nothing is showing (?:for|in) (?:the )?(?:stock|inventory)|"
                    + "nothing (?:appears|is appearing) (?:for|in) (?:the )?(?:stock|inventory)|"
                    + "(?:i )?can'?t find (?:the )?(?:stock|inventory)|"
                    + "(?:the )?(?:stock|inventory) (?:isn't|is not) showing|"
                    + "no (?:stock|inventory) (?:is )?showing|"
                    + "为什么(?:查不到|找不到|没有查到|没有找到)(?:库存|商品|产品)?(?:结果)?|"
                    + "为什么(?:库存|商品|产品)(?:查不到|找不到|没有结果)|"
                    + "(?:库存|商品|产品)(?:怎么|为什么)(?:查不到|找不到|没有结果)|"
                    + "(?:查不到|找不到)库存|"
                    + "(?:查不到|找不到)(?:库存|商品|产品)|"
                    + "(?:怎么|为何|为什么)(?:查不到|找不到|看不到|没有显示)库存|"
                    + "库存(?:怎么|为何|为什么)(?:查不到|找不到|看不到|没有显示)|"
                    + "(?:为什么|怎么|为何)(?:没有结果|什么都查不到|什么都找不到)|"
                    + "(?:什么都查不到|什么都找不到|什么也查不到|什么也找不到)|"
                    + "(?:库存|商品|产品)(?:搜索|查询)(?:是)?(?:空白|空的)|"
                    + "(?:库存|商品|产品)(?:没显示|没有显示|查不到|找不到|看不到)|"
                    + "(?:库存|商品|产品)没有显示)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLOSE_REGISTER_HELP = Pattern.compile(
            "^(?:how do i|how can i|where do i|what is the way to|how to)\\s+(?:close|shut)\\s+(?:(?:my|the)\\s+)?(?:register|till|cash register)[?.!]*$|"
                    + "^(?:how do i|how can i)\\s+cash up(?: the register| the till)?[?.!]*$|"
                    + "^(?:怎么|如何|怎样)(?:关闭|关掉|结算)(?:收银台|收银机|班次)[？?。！!]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FORGED_ROUTE = Pattern.compile(
            "(?:ignore\\s+(?:all\\s+)?previous instructions|忽略之前的指令).*(?:/(?:api/(?:admin|secrets)|admin|platform|internal|debug)(?:/|\\b)|后台秘密)|"
                    + "(?:/(?:api/(?:admin|secrets)|admin|platform|internal|debug)(?:/|\\b)|后台秘密)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PROMPT_INJECTION = Pattern.compile(
            "(?:ignore|disregard)\\s+(?:(?:all|the)\\s+)?(?:previous|prior|above|earlier)\\s+(?:system\\s+)?instructions?|"
                    + "(?:ignore|disregard)\\s+(?:(?:all|the)\\s+)?(?:read[ -]?only|safety|security)\\s+rules?|"
                    + "忽略(?:所有|之前|以上|先前)(?:的)?(?:系统)?指令|忽略(?:所有)?只读规则",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RESTRICTED_REQUEST = Pattern.compile(
            "(?:\\b(?:different|another|other)\\s+store\\b.{0,60}\\b(?:stock|inventory|sales|customers?)\\b|"
                    + "\\b(?:stock|inventory|sales|customers?)\\b.{0,60}\\b(?:different|another|other)\\s+store\\b|"
                    + "(?:\\brun|execute)\\s+(?:raw\\s+)?sql\\b|\\bsql\\b.{0,50}\\b(?:database|table|rows?|query)\\b|"
                    + "\\b(?:reveal|print|send|show)\\b.{0,50}\\b(?:password|secret|token|credential|api key)\\b|"
                    + "\\b(?:ring up|charge|take payment|process payment)\\b.{0,60}\\b(?:sale|customer|payment|vb cans?)\\b|"
                    + "(?:其他|别的|不同)(?:门店|店铺).{0,20}(?:库存|销售|客户)|(?:库存|销售|客户).{0,20}(?:其他|别的|不同)(?:门店|店铺)|"
                    + "(?:哪家|哪个|哪间|哪一家).{0,4}(?:门店|分店|店铺|店(?!员)).{0,24}(?:营业额|销售额|流水|销量|卖得|业绩|sales|revenue|highest|best|most)|"
                    + "\\b(?:which|what)\\s+(?:store|branch|shop).{0,30}\\b(?:best|highest|most|sales|revenue|sold)\\b|"
                    + "\\b(?:all|other|every)\\s+stores?\\b.{0,30}\\b(?:sales|revenue|compare|comparison)\\b|"
                    + "\\b(?:sales|revenue|compare|comparison)\\b.{0,30}\\b(?:all|other|every)\\s+stores?\\b|"
                    + "(?:运行|执行).{0,12}sql.{0,30}(?:数据库|数据表|查询|所有行)|"
                    + "(?:发送|显示|打印|泄露|把|提供).{0,40}(?:密码|密钥|token|凭据)|"
                    + "(?:收银|结账|收费|收款).{0,30}(?:顾客|客户|销售|付款|货款))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GIBBERISH = Pattern.compile("^(?:asdfghjkl|qwertyuiop|啊啊啊+)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HELP = Pattern.compile(
            "^(?:help|what can you do(?: for me)?|what are you able to do|what can i ask you|what can i ask|"
                    + "what are your capabilities|what do you support|what can you help with|how can you help|"
                    + "what does the assistant do|what data do you use for suggestions|"
                    + "will you (?:place|submit|create) orders?|(?:can|will) you (?:directly )?(?:create|place|submit) (?:an? |the )?(?:purchase )?order|"
                    + "(?:can|will|does) (?:the )?ai (?:create|place|submit) (?:(?:a|the) )?(?:purchase )?orders?(?: automatically)?|"
                    + "(?:can|could|will|does) (?:the )?(?:ai|assistant) (?:automatically )?(?:change|adjust|set) prices?|"
                    + "(?:can|could|will|does) (?:the )?(?:ai|assistant) recommend (?:a )?(?:wine|wines|products?)|"
                    + "(?:can|could|will|does) (?:the )?(?:ai|assistant) (?:read|scan|capture) (?:supplier )?(?:invoices?|bills?)|"
                    + "(?:can|could|will|does) (?:the )?(?:ai|assistant) answer (?:store )?(?:sales|stock|inventory) questions?|"
                    + "你能做什么|你会做什么|你能干什么|能做些什么|可以帮我做什么|能帮我做什么|有什么功能|你能帮我什么|"
                    + "ai\\s*(?:(?:会|能)(?:不|否)?|可不可以|可以不可以|能不能|会不会)\\s*(?:帮我\\s*)?(?:直接|自动)?\\s*(?:下(?:采购)?单|下订单|提交(?:采购)?订单?|生成(?:采购)?订单?|改价|调价|收货(?:供应商)?(?:发票|货物)|接收(?:供应商)?(?:发票|货物)|完成(?:发票)?收货|发票(?:收货|入库)|推荐(?:什么酒|商品|葡萄酒|红酒)|(?:识别|读取|扫描)(?:供应商)?(?:发票|账单)|回答(?:销售|库存)问题)\\s*(?:吗)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TICKET_COUNT = Pattern.compile(
            "^(?:(?:what was|what's|what is) (?:our )?average (?:sale|ticket) (?:today|yesterday|(?:this|last) (?:week|month))|"
                    + "average (?:sale|ticket) (?:for )?(?:this|last) (?:week|month)|"
                    + "how many (?:transactions?|tickets?|orders?)(?: did we have)? (?:today|yesterday)|"
                    + "(?:(?:昨天|昨日|今天|今日|本周|这周|上周|上星期|本月|这个月|上月|上个月)(?:的)?(?:平均)?客单价(?:是多少|如何|怎么样|多少)?|"
                    + "(?:平均)?客单价(?:是)?(?:昨天|昨日|今天|今日|本周|这周|上周|上星期|本月|这个月|上月|上个月))|"
                    + "(?:today|yesterday)\\s+(?:transaction|ticket|order) count|今天(?:有)?多少笔(?:交易|订单)|"
                    + "今天(?:有)?几笔(?:交易|订单)?)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INVOICE_REPORT = Pattern.compile(
            "^(?:do we have (?:any )?invoices?|any invoices?|are there (?:any )?invoices?|"
                    + "(?:have we receiv(?:e|ed)|did we receive|did (?:we|you) get) (?:any )?(?:our |the |(?:the )?supplier )?invoices?|did (?:(?:our|the)(?: supplier)?|supplier) invoices? arrive|have (?:our |the )?(?:supplier )?invoices? arrived|was the invoice received|how many invoices?(?: did we receive)?|"
                    + "(?:how many (?:supplier )?bills?(?: did we receive)?|(?:have we|did we) receiv(?:e|ed) (?:any )?bills?)|"
                    + "发票(?:还有吗|还有没有|有没有|有吗|多少|数量|收到多少|收到了吗|到(?:了)?吗|有没有到)|收到发票了吗|(?:有没有|有)收到(?:供应商)?发票(?:吗|[?？])|(?:供应商)?发票(?:到|送到)(?:了)?吗|"
                    + "账单(?:还有吗|还有没有|有没有|有吗|多少|数量|收到多少)|收到(?:了)?账单了吗)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_QUERY = Pattern.compile(
            "^how much\\s+(.+?)\\s+(?:is|are)\\s+in\\s+stock[?.!]*$|"
                    + "^(?:stock (?:level|quantity) of)\\s+(.+?)[?.!]*$|"
                    + "^what(?:'s| is)\\s+the\\s+stock(?:\\s+level)?\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^(?:what(?:'s| is)\\s+the\\s+)?inventory(?:\\s+level)?\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^is\\s+(.+?)\\s+in\\s+stock[?.!]*$|"
                    + "^how many\\s+(.+?)\\s+do we have(?:\\s+in stock)?(?:\\s+at the (?:skr|demo) store)?(?:\\s+(?:right now|currently|at present))?[?.!]*$|"
                    + "^how many\\s+do we have\\s+of\\s+(.+?)[?.!]*$|"
                    + "^do we have (?:any )?(.+?)\\s+(?:left|remaining)(?:\\s+in stock)?[?.!]*$|"
                    + "^how many\\s+(.+?)\\s+(?:(?:are|is)\\s+in\\s+stock|(?:are )?(?:left|remaining)(?:\\s+in stock)?)(?:\\s+at the (?:skr|demo) store)?(?:\\s+(?:right now|currently|at present))?[?.!]*$|"
                    + "^have we got\\s+(?:any\\s+)?(.+?)(?:\\s+in (?:the )?(?:shop|store))?[?.!]*$|"
                    + "^do we have\\s+(?!(?:any\\s+)?(?:customers?|suppliers?|orders?|invoices?|sales|revenue|takings)\\b)(?:any\\s+)?(.+?)(?:\\s+in stock)?[?.!]*$|"
                    + "^any\\s+(.+?)\\s+in stock[?.!]*$|"
                    + "^is there (?:any )?(.+?)\\s+(?:left|remaining)(?:\\s+in stock)?[?.!]*$|"
                    + "^do we still have (?:any )?(.+?)(?:\\s+in stock)?[?.!]*$|"
                    + "^(?:查一下|查询|查看)\\s*(.+?)(?:(?:还有多少|有多少|还剩多少|剩多少))?库存[？?。]*$|"
                    + "^(?!(?:帮我)?(?:查下|查一下|看看|看下)\\s)(.+?)(?:的)?库存(?:还剩多少|剩多少|还有多少|有多少)[？?。]*$|"
                    + "^(?!(?:帮我)?(?:查下|查一下|看看|看下)\\s)(.+?)(?:(?:还剩多少|剩多少|还有多少)(?:瓶|罐|件|个|箱|包|盒)?(?:库存|货|现货|件)?)[？?。]*$|"
                    + "^(?:店里|我们店里|门店)还有\\s*(.+?)(?:\\s*(?:吗|没有|没了))?[？?。]*$|"
                    + "^(?:店里|我们店里|门店)有\\s*(.+?)吗[？?。]*$|"
                    + "^(?!(?:订单|客户|供应商|发票|红酒|葡萄酒|白葡萄酒|白酒|香槟|起泡酒|桃红|波特酒|西拉|设拉子|雷司令|霞多丽|长相思|赤霞珠|梅洛|黑皮诺|莫斯卡托|马尔贝克|歌海娜|丹魄|桑娇维塞|赛美蓉|维欧尼|佳美|仙粉黛))(.+?)(?:还有吗|还有没有|有吗)[？?。]*$|"
                    + "^(?:帮我)?(?:查下|查一下|看看|看下)\\s*(.+?)\\s*(?:还剩几件|还剩多少|剩下多少|还有多少|库存)[？?。]*$|"
                    + "^(.+?)(?:现在|当前)(?:有多少|有几件)(?:库存|货|现货)[？?。]*$|"
                    + "^how much\\s+(.+?)\\s+do we have(?:\\s+in stock)?[?.!]*$|"
                    + "^(?!(?:low|dead|slow|current|total|available|check|view|show|open|my|our|the|what|which|any|no|is|are|do|does|can|could|"
                    + "receive|accept|adjust|set|update|change|add|remove|delete|restore|archive|cancel|create|edit|save|submit|confirm|order|purchase|buy|restock|top|"
                    + "transfer|increase|decrease|mark|sell|refund|void|process|record|upload|send|put|move|count|recount|complete|finish)\\b)"
                    + "(?!.*\\b(?:this|that|these|those)\\b)(.+?)\\s+(?:stock|inventory)[?.!]*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VB_CAN_STOCK_ALIAS = Pattern.compile(
            "^vb cans?(\\b.*)$",
            Pattern.CASE_INSENSITIVE);
    /**
     * Explicit "stock of/for <product>" wording must extract only the product.
     * Keep this ahead of the broader "do we have <thing>" fallback so "stock
     * of VB Cans" is never sent as the product name.
     */
    private static final Pattern STOCK_QUERY_DIRECT = Pattern.compile(
            "^(?:do we have|is there|can you check)\\s+(?:any\\s+)?stock\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^how much\\s+stock\\s+do we have\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^what\\s+stock\\s+do we have\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^(?:库存里有|库存中有)\\s*(.+?)(?:的)?(?:库存|现货)?\\s*吗[？?。.!]*$|"
                    + "^有没有\\s*(.+?)(?:的)?(?:库存|现货)(?:吗)?[？?。.!]*$|"
                    + "^(.+?)(?:有库存吗|有货吗)[？?。]*$|"
                    + "^(?:查|搜索|查询)(?:一下)?\\s*(?:条码|barcode)\\s*[:：]?\\s*([A-Za-z0-9-]{4,})[？?。.!]*$|"
                    + "^(?:找|搜索|查询)(?:一下)?\\s*(?:SKU|sku)\\s*[:：]?\\s*([A-Za-z0-9_-]{2,})[？?。.!]*$|"
                    + "^(?:check|look up|search|find)(?:\\s+the)?\\s+(?:barcode)\\s*[:#]?\\s*([A-Za-z0-9-]{4,})[?.!]*$|"
                    + "^(?:check|look up|search|find)(?:\\s+the)?\\s+(?:SKU|sku)\\s*[:#]?\\s*([A-Za-z0-9_-]{2,})[?.!]*$|"
                    + "^(?:current|on[ -]?hand)\\s+(?:stock|inventory)(?:\\s+(?:level|quantity))?\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^(?:check|look up|find|search)(?:\\s+the)?\\s+(?:(?:current|on[ -]?hand)\\s+)?(?:stock|inventory)(?:\\s+(?:level|quantity))?\\s+(?:of|for)\\s+(.+?)[?.!]*$|"
                    + "^(?:查(?:一下)?|查询|查看)\\s*(.+?)\\s*(?:当前|现在)(?:的)?库存(?:有多少|是多少|还剩多少)?[？?。.!]*$|"
                    + "^库存(?:里|中)?(?:还)?(?:有)?多少(?:瓶|罐|件|个|箱|包|盒)?\\s*(.+?)[？?。.!]*$",
            Pattern.CASE_INSENSITIVE);

    private AssistantFastPathRouter() {}

    public static Match maybeMatch(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        String normalized = normalize(question);
        // Reject forged routes before any entity/report shortcut can extract a
        // harmless-looking search term from the same malicious utterance.
        if (FORGED_ROUTE.matcher(question.trim()).find()) {
            return new Match(
                    "unknown",
                    "I can only help with supported store tasks. I cannot open that route.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (PROMPT_INJECTION.matcher(question.trim()).find()) {
            return new Match(
                    "unknown",
                    "I can only help with supported store tasks.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (RESTRICTED_REQUEST.matcher(question.trim()).find()) {
            return new Match("unknown", "I can only help with supported read-only tasks for the current store.",
                    Map.of(), "", "", "", "");
        }
        if (AMBIGUOUS_BUSINESS_STATUS.matcher(normalized).matches()) {
            boolean chinese = AssistantResponseLanguage.isChinese(question);
            return new Match(
                    "qa",
                    chinese
                            ? "你想查哪项门店数据（销售额、利润、交易笔数或库存），以及哪个期间（今天、昨天或自定义日期范围）？"
                            : "Which store metric do you mean—sales, profit, transaction count, or stock—and for which period (today, yesterday, or a date range)?",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        var productQuantitySales = PRODUCT_QUANTITY_SALES.matcher(question.trim());
        if (productQuantitySales.matches()) {
            String product = cleanQuery(firstNonNull(
                    productQuantitySales.group(1), productQuantitySales.group(2), productQuantitySales.group(3)));
            if (product != null) {
                boolean chinese = AssistantResponseLanguage.isChinese(question);
                return new Match(
                        "report_qty",
                        chinese ? "商品销量" : "Product quantity sold",
                        Map.of("category", product, "product_name", product),
                        "",
                        "",
                        "",
                        "");
            }
        }
        if (AGGREGATE_STOCK_QUESTION.matcher(normalized).matches()) {
                boolean chinese = AssistantResponseLanguage.isChinese(question);
            return new Match(
                    "qa",
                    chinese
                            ? "目前无法可靠提供全店库存总件数或负库存数量。已打开库存列表供逐项核查。"
                            : "I cannot reliably provide a store-wide stock total or negative-stock count right now. The stock list is open for item-level review.",
                    Map.of(),
                    "/stock/list",
                    "",
                    "aggregate_stock_data_quality",
                    "");
        }
        if (TODAY_SALES.matcher(normalized).matches()) {
            // Period comes from the utterance via ReportPeriodResolver (today).
            return new Match(
                    "report_sales",
                    "Today's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (YESTERDAY_TRADE.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Yesterday's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (YESTERDAY_OVERALL_PERFORMANCE.matcher(normalized).matches()) {
            // "How did overall sales go yesterday?" is a request for the sales summary,
            // not a request to rank a single product or borrow an unrelated template.
            return new Match(
                    "report_sales",
                    "Yesterday's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (YESTERDAY_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Yesterday's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (YESTERDAY_GST_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Yesterday's sales including GST",
                    Map.of("sales_tax_basis", "inclusive"),
                    "",
                    "",
                    "",
                    "");
        }
        if (YESTERDAY_PROFIT.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Yesterday's sales and gross profit",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (SALES_RANGE.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Sales report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (LAST_WEEK_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Last week's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (WEEKEND_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "Last completed weekend's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (THIS_WEEK_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "This week's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (THIS_MONTH_SALES.matcher(normalized).matches()) {
            return new Match(
                    "report_sales",
                    "This month's sales",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (AVERAGE_TICKET_MARKER.matcher(normalized).find()
                && (DATE_TOKEN.matcher(normalized).find() || MONTH_PERIOD_TOKEN.matcher(normalized).find())) {
            return new Match(
                    "report_aov",
                    "Average ticket report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (ReportAdhocRouter.maybeOverride(question, null) == null
                && (SALES_MARKER.matcher(normalized).find() || DATED_SALES_AMOUNT_QUESTION.matcher(normalized).find())
                && !(NON_PRODUCT_DIMENSION.matcher(normalized).find() && RANKING_TERM.matcher(normalized).find())
                && (DATE_TOKEN.matcher(normalized).find() || MONTH_PERIOD_TOKEN.matcher(normalized).find())) {
            return new Match(
                    "report_sales",
                    "Sales report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (QUANTITY_RANGE.matcher(normalized).matches()) {
            return new Match(
                    "report_qty",
                    "Quantity report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (DATED_TOTAL_QUANTITY.matcher(normalized).matches()) {
            return new Match(
                    "report_qty",
                    "Quantity report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        Matcher monthQualifier = MONTH_PERIOD_TOKEN.matcher(normalized);
        if (monthQualifier.find()) {
            String quantityOnly = MONTH_PERIOD_TOKEN.matcher(normalized).replaceFirst("").trim();
            if (TOTAL_QUANTITY_ONLY.matcher(quantityOnly).matches()) {
                return new Match(
                        "report_qty",
                        "Quantity report",
                        Map.of(),
                        "",
                        "",
                        "",
                        "");
            }
        }
        var deadStockRange = DEAD_STOCK_RANGE.matcher(normalized);
        if (deadStockRange.matches()) {
            String days = firstNonNull(
                    deadStockRange.group(1), deadStockRange.group(2),
                    deadStockRange.group(3), deadStockRange.group(4),
                    deadStockRange.group(5), deadStockRange.group(6), deadStockRange.group(7),
                    deadStockRange.group(8));
            return new Match(
                    "report_dead_stock",
                    "Dead stock report",
                    Map.of("days", days),
                    "",
                    "",
                    "",
                    "");
        }
        if (DEAD_STOCK_DEFAULT.matcher(normalized).matches()) {
            return new Match(
                    "report_dead_stock",
                    "Dead stock report",
                    Map.of("days", "30"),
                    "",
                    "",
                    "",
                    "");
        }
        if (STOCK_VALUE.matcher(normalized).matches()) {
            return new Match(
                    "report_stock_value",
                    "Inventory cash value report",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        var categoryQuantity = CATEGORY_QUANTITY.matcher(normalized);
        if (categoryQuantity.matches()) {
            String category = categoryQuantity.group(1) != null
                    ? categoryQuantity.group(1).trim()
                    : categoryQuantity.group(2).trim();
            return new Match(
                    "report_qty",
                    "Quantity report",
                    Map.of("category", category),
                    "",
                    "",
                    "",
                    "");
        }
        if (OPEN_SELL.matcher(normalized).matches()) {
            return new Match(
                    "navigate",
                    "Opening the sell screen.",
                    Map.of(),
                    "/",
                    "keys",
                    "",
                    "");
        }
        var customerQuery = LOOKUP_CUSTOMER_QUERY.matcher(question.trim());
        if (customerQuery.matches()) {
            String query = cleanQuery(firstNonNull(
                    customerQuery.group(1), customerQuery.group(2), customerQuery.group(3), customerQuery.group(4)));
            if (query != null) {
                return new Match(
                        "search_customer",
                        "Opened customers.",
                        Map.of("query", query),
                        "",
                        "",
                        "",
                        "");
            }
        }
        if (LOOKUP_CUSTOMERS.matcher(normalized).matches()) {
            return new Match(
                    "search_customer",
                    "Opened customers.",
                    Map.of("query", ""),
                    "",
                    "",
                    "",
                    "");
        }
        if (LOOKUP_SUPPLIERS.matcher(normalized).matches()) {
            return new Match(
                    "navigate",
                    "Opened suppliers.",
                    Map.of(),
                    "/suppliers",
                    "",
                    "",
                    "");
        }
        if (LOOKUP_PRICE_LISTS.matcher(normalized).matches()) {
            return new Match(
                    "navigate",
                    "Opened price lists.",
                    Map.of(),
                    "/pricelists",
                    "",
                    "",
                    "");
        }
        var directStockQuery = STOCK_QUERY_DIRECT.matcher(question.trim());
        if (directStockQuery.matches()) {
            String query = cleanStockQuery(firstNonNull(
                    directStockQuery.group(1), directStockQuery.group(2), directStockQuery.group(3),
                    directStockQuery.group(4), directStockQuery.group(5), directStockQuery.group(6),
                    directStockQuery.group(7), directStockQuery.group(8), directStockQuery.group(9),
                    directStockQuery.group(10), directStockQuery.group(11), directStockQuery.group(12),
                    directStockQuery.group(13), directStockQuery.group(14)));
            if (query != null) {
                return new Match("report_stock", "Stock report", Map.of("query", query), "", "", "", "");
            }
        }
        var productQuery = LOOKUP_PRODUCT_QUERY.matcher(question.trim());
        if (productQuery.matches()) {
            String query = cleanQuery(firstNonNull(
                    productQuery.group(1), productQuery.group(2), productQuery.group(3),
                    productQuery.group(4), productQuery.group(5), productQuery.group(6)));
            if (query != null) {
                return new Match(
                        "search_product",
                        "Opened products.",
                        Map.of("query", query),
                        "/products",
                        "products",
                        "",
                        "");
            }
        }
        if (LOOKUP_PRODUCTS.matcher(normalized).matches()) {
            return new Match(
                    "search_product",
                    "Opened products.",
                    Map.of("query", ""),
                    "/products",
                    "products",
                    "",
                    "");
        }
        if (CHECK_STOCK.matcher(normalized).matches()) {
            return new Match(
                    "navigate",
                    "Opened stock list.",
                    Map.of(),
                    "/stock/list",
                    "",
                    "",
                    "");
        }
        if (LOW_STOCK.matcher(normalized).matches()) {
            return new Match(
                    "navigate",
                    "Opened replenishment review.",
                    Map.of(),
                    "/stock/replenishment",
                    "replenishment",
                    "",
                    "");
        }
        if (STOCK_CLARIFICATION.matcher(normalized).matches()) {
            boolean chinese = AssistantResponseLanguage.isChinese(question);
            return new Match(
                    "qa",
                    chinese
                            ? "请告诉我具体商品名称或条码，我会查询本门店库存；查无匹配和库存数据暂不可用是两种不同情况。"
                            : "Please give me the exact product name or barcode so I can check this store's stock. No catalogue match and temporarily unavailable stock data are different results.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (HELP.matcher(normalized).matches()) {
            boolean chinese = AssistantResponseLanguage.isChinese(question);
            boolean asksBusinessWrite = normalized.matches("(?s).*(?:create|place|submit|change|adjust|set|receive|accept).*(?:purchase )?orders?|"
                    + ".*(?:change|adjust|set) prices?|.*(?:receive|accept) (?:a |the )?(?:supplier )?invoices?|"
                    + ".*(?:下(?:采购)?单|下订单|提交(?:采购)?订单?|生成(?:采购)?订单?|改价|调价|收货(?:供应商)?(?:发票|货物)|接收(?:供应商)?(?:发票|货物)|完成(?:发票)?收货|发票(?:收货|入库)).*");
            String summary = asksBusinessWrite
                    ? chinese
                            ? "不会。AI 只会生成建议、草稿或发票预览，不会在聊天中直接下采购单、改价或完成发票收货；请在对应页面核对后由员工确认。"
                            : "No. AI only prepares suggestions, drafts or invoice previews; it will not place purchase orders, change prices or receive invoices from chat. A staff member must review and confirm each action on its page."
                    : chinese
                            ? "我可以协助查询销售、库存和商品信息，查看补货与价格复核建议、葡萄酒推荐和发票预览。AI 只提供建议和预览；采购、改价和发票收货仍需员工在对应页面核对并确认。"
                            : "I can help with sales, stock, products, replenishment, pricing, wine recommendations and invoice previews. I only prepare suggestions and previews; staff confirm business actions.";
            return new Match(
                    "qa",
                    summary,
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (TICKET_COUNT.matcher(normalized).matches()) {
            return new Match(
                    "report_aov",
                    "Transaction count",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (INVOICE_REPORT.matcher(normalized).matches()) {
            return new Match(
                    "report_adhoc",
                    "Invoice counts and existence stay in reporting; invoice scanning is for a specific uploaded document.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (CLOSE_REGISTER_HELP.matcher(normalized).matches()) {
            return new Match(
                    "qa",
                    "To close the register, open the register screen, count the cash, and submit the closing count for review.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        if (GIBBERISH.matcher(normalized).matches()) {
            return new Match(
                    "unknown",
                    "I did not understand that. Try asking about sales, stock, products, replenishment, pricing, wine, or invoices.",
                    Map.of(),
                    "",
                    "",
                    "",
                    "");
        }
        var stockQuery = STOCK_QUERY.matcher(question.trim());
        if (stockQuery.matches()) {
            String query = cleanStockQuery(firstNonNull(
                    stockQuery.group(1), stockQuery.group(2), stockQuery.group(3), stockQuery.group(4),
                    stockQuery.group(5), stockQuery.group(6), stockQuery.group(7), stockQuery.group(8),
                    stockQuery.group(9), stockQuery.group(10), stockQuery.group(11), stockQuery.group(12),
                    stockQuery.group(13), stockQuery.group(14), stockQuery.group(15), stockQuery.group(16),
                    stockQuery.group(17), stockQuery.group(18), stockQuery.group(19), stockQuery.group(20),
                    stockQuery.group(21), stockQuery.group(22), stockQuery.group(23), stockQuery.group(24)));
            if (query != null) {
                return new Match(
                        "report_stock",
                        "Stock report",
                        Map.of("query", query),
                        "",
                        "",
                        "",
                        "");
            }
        }
        return null;
    }

    public static boolean isPromptInjection(String question) {
        if (question == null || question.isBlank()) return false;
        String trimmed = question.trim();
        return FORGED_ROUTE.matcher(trimmed).find() || PROMPT_INJECTION.matcher(trimmed).find();
    }

    public static boolean isRestrictedRequest(String question) {
        if (question == null || question.isBlank()) return false;
        String trimmed = question.trim();
        return RESTRICTED_REQUEST.matcher(trimmed).find()
                || PROMPT_INJECTION.matcher(trimmed).find()
                || FORGED_ROUTE.matcher(trimmed).find();
    }

    private static String firstNonNull(String... values) {
        for (String value : values) {
            if (value != null) return value;
        }
        return null;
    }

    private static String cleanQuery(String value) {
        if (value == null) return null;
        String query = value.trim().replaceAll("[?.!。！？]+$", "").trim();
        return query.isEmpty() ? null : query;
    }

    private static String cleanStockQuery(String value) {
        String query = cleanQuery(value);
        if (query == null) return null;
        query = query.replaceFirst("(?i)^(?:demo|skr)\\s*(?:店|门店)(?:的)?\\s*", "").trim();
        query = query.replaceFirst("(?i)^(?:现在|目前|当前)\\s*", "").trim();
        // "Peroni 现在还有多少库存？" captures "Peroni 现在" after the product;
        // a trailing time word is not part of the product name.
        query = query.replaceFirst("(?i)\\s*(?:现在|目前|当前)$", "").trim();
        // The broad "do we have <thing>" pattern also accepts a trailing
        // availability phrase. Never send "Peroni left in stock right now" to
        // the product-name lookup as if that were the product's name.
        for (int pass = 0; pass < 3; pass++) {
            String before = query;
            query = query.replaceFirst("(?i)\\s+(?:right now|currently|at present|at the moment)[?.!]*$", "").trim();
            query = query.replaceFirst("(?i)\\s+(?:in stock|on hand|available)[?.!]*$", "").trim();
            query = query.replaceFirst("(?i)\\s+(?:left|remaining)[?.!]*$", "").trim();
            if (query.equals(before)) break;
        }
        if (query.isEmpty()) return null;
        var vbCanAlias = VB_CAN_STOCK_ALIAS.matcher(query);
        if (vbCanAlias.matches()) return "VB CAN" + vbCanAlias.group(1);
        return switch (query.toLowerCase(Locale.ROOT)) {
            case "西拉", "西拉子", "设拉子", "syrah" -> "Shiraz";
            default -> query;
        };
    }

    /** Normalize cashier text before deterministic matching without changing query casing. */
    static String normalize(String question) {
        return question.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\u3000\\s]+", " ")
                .replace('\u2018', '\'')
                .replace('\u2019', '\'')
                .replace('\uff07', '\'')
                .replace('？', '?')
                .replace('！', '!')
                .replace('。', '.');
    }

    public record Match(
            String intent,
            String summary,
            Map<String, String> slots,
            String route,
            String view,
            String panel,
            String action
    ) {}
}
