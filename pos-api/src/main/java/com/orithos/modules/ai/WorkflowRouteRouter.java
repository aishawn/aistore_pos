package com.orithos.modules.ai;

import com.orithos.modules.ai.answer.DirectAnswerService;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic routing for explicit pilot workflow requests. The model still
 * supplies the answer and report slots, but an unambiguous page request must
 * not depend on probabilistic intent classification.
 */
public final class WorkflowRouteRouter {

    private static final Pattern REPLENISHMENT = Pattern.compile(
            "reorder|replenish|restock|restock list|stock up|what should (?:i|we) buy|what should (?:i|we) purchase|what do (?:i|we) need to buy|what do (?:i|we) need to purchase|what should (?:i|we) restock|what should (?:i|we) order|what do (?:i|we) need to order|what should be ordered|what to order|what needs ordering|show (?:me )?(?:the )?replenishment|help me restock|purchase suggestion|suggested purchase|running low|what(?:'s| is) running low|low stock|show (?:me )?(?:the )?low[- ]stock|out of stock|almost sold out|nearly sold out|selling out|stock alert|which products? (?:need|should) (?:reordering|restocking|buy|purchase|buying|purchasing)|which products? should (?:i|we) buy|which items? (?:need|should) (?:restocking|reordering|buy|purchase|buying|purchasing)|what needs restocking|which items? (?:are )?low|what is low on stock|items? to order|products? to buy|补货|补货清单|补货建议|帮我补货|缺货|缺(?:什么|啥|哪些|哪种|哪类|哪款)货|快(?:要)?断货|快没货|库存不足|库存预警|库存低|库存偏低|库存告急|库存紧张|哪些商品需要补货|哪些商品要进货|哪些商品要补|哪些商品快没货|哪些商品库存不足|哪些商品该买|(?:酒|商品|库存).{0,6}(?:快卖完|快卖光|快没了|即将售罄|快售罄)|(?:下周|周末|节假日).{0,8}(?:进货|补货|订货|下单)|我(?:们)?(?:应该|该)买什么|需要补什么|该补什么|该进货|建议进货|采购建议"
                    + "|(?:什么|啥|哪些|哪种|哪款)(?:商品|产品|货)?(?:缺货|缺了|没货|不够卖|卖完了|卖光了|售罄了?)"
                    + "|(?:补|进|备)(?:什么|哪些|啥)货|建议(?:补|进|备)(?:什么|哪些|啥)货?"
                    + "|(?:which|what)\\s+(?:products?|items?|goods?)\\s+(?:are\\s+)?(?:low\\s+in\\s+stock|running\\s+low(?:\\s+in\\s+stock)?|out\\s+of\\s+stock|short(?:\\s+on\\s+stock)?)"
                    + "|(?:what(?:'s| is| are)?\\s+(?:we\\s+|they\\s+)?(?:short|low)\\s+(?:on|of)|what(?:'s| is| are)?\\s+(?:we\\s+)?(?:running\\s+low\\s+on|out\\s+of|short\\s+of|low\\s+on))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REPLENISHMENT_NATURAL = Pattern.compile(
            "top up(?: (?:stock|inventory))?|what needs a reorder|帮我看(?:看)?哪些要补货",
            Pattern.CASE_INSENSITIVE);
    /**
     * Advice wording such as 「给我一些采购的建议」。 The generic replenishment
     * pattern only has the contiguous 「采购建议」, so keep advice requests with
     * possessive/qualifying words inside the same deterministic workflow.
     */
    private static final Pattern REPLENISHMENT_ADVICE = Pattern.compile(
            "(?:采购|进货|订货|备货|补货)(?:方面|方向|策略|上)?的?(?:该|应该|要)?(?:有|给)?"
                    + "(?:什么|哪些|一些|一点|几点|几条|一个|一份)?(?:建议|意见|推荐|方案)"
                    + "|(?:该|应该)?怎么(?:样)?(?:去)?(?:备货|进货|补货|订货)(?![单记录历史报表])"
                    + "|\\b(?:purchas(?:e|ing)|procurement|buying|ordering|replenishment|restock(?:ing)?)\\s+"
                    + "(?:advice|recommendations?|suggestions?|plans?)\\b"
                    + "|\\badvice\\s+(?:on|about|for)\\s+"
                    + "(?:purchas(?:e|ing)|procurement|buying|ordering|replenishment|restock(?:ing)?)\\b"
                    + "|\\bhow\\s+(?:should|do|can|would)\\s+(?:we|i)\\s+"
                    + "(?:restock|replenish|reorder|order|buy|purchase)\\b"
                    + "|\\bhow\\s+to\\s+(?:restock|replenish|reorder)\\b",
            Pattern.CASE_INSENSITIVE);
    /**
     * Natural "what should we buy?" wording that does not already contain the
     * words 「补货」/「缺货」. Examples: 「明天要进货进哪些」「明天进哪些货」
     * 「要补哪些货」「哪些要补货」「该进什么货」.
     *
     * <p>Every branch requires a question word after (or before) a buying verb.
     * That keeps quantity commands such as 「进货进三箱啤酒」 away from the
     * read-only advice workflow.
     */
    private static final Pattern REPLENISHMENT_QUESTION = Pattern.compile(
            "(?:要|该|需要|应该|得|可以|能)?\\s*(?:进|补|订|备)货?\\s*(?:要|该|需要|应该|得)?\\s*"
                    + "(?:进|补|订|备|买|拿|上|来)\\s*(?:哪些|什么|啥|哪几种|哪几款|哪几样|哪种|哪款|哪类)"
                    + "|(?:要|该|需要|应该|得|可以|能)?\\s*(?:进|补|订|备)货?\\s*"
                    + "(?:哪些|什么|啥|哪几种|哪几款|哪几样|哪种|哪款|哪类)"
                    + "|(?:哪些|什么|啥|哪几种|哪几款|哪几样|哪种|哪款|哪类)(?:货|商品|产品|东西|酒|啤酒|饮料)?\\s*"
                    + "(?:要|该|需要|应该|得|可以|能)?\\s*(?:进|补|订|备)货?"
                    + "|(?:进|补|订|备)货?(?:的话)?\\s*(?:要|该|需要|应该|得)?\\s*"
                    + "(?:进|补|订|备|买|拿|上|来)\\s*(?:哪些|什么|啥|哪几种|哪几款|哪几样|哪种|哪款|哪类)",
            Pattern.CASE_INSENSITIVE);
    /**
     * Count-focused restock wording that splits 「补货」 (e.g. 「需要补多少种类商品的货」).
     * The main {@link #REPLENISHMENT} pattern requires contiguous 补货/缺货 tokens.
     */
    private static final Pattern REPLENISHMENT_COUNT = Pattern.compile(
            "(?:最近|近期|这几天|这段时间).{0,12}(?:需要|要|得|该)(?:进|补|订|备)"
                    + "|(?:需要|要|得|该)(?:进|补|订|备)(?:多少|几)(?:种|类|款|样)(?:的)?(?:商品|产品|货|东西|sku)?"
                    + "|(?:进|补|订|备)(?:多少|几)(?:种|类|款|样)(?:的)?(?:商品|产品|货|东西)"
                    + "|\\bhow many (?:kinds?|types?|sorts?) of (?:products?|items?|goods?|skus?)"
                    + ".{0,28}(?:need|should|to|require).{0,20}(?:restock|reorder|replenish|order|buy)"
                    + "|\\bhow many (?:products?|items?|skus?|goods?)"
                    + ".{0,28}(?:need|should|to|require).{0,20}(?:restock|reorder|replenish|order|buy)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICING = Pattern.compile(
            "which prices|which prices need(?: checking| review)|price review|price check|pricing|reprice|which products? should (?:i|we) reprice|which products? need(?: a)? price check|which items? need(?:s)? (?:a )?price review|show (?:me )?(?:the )?price suggestions?|raise the price|lower the price|should (?:i|we) (?:raise|lower|change) .*price|prices? need attention|price suggestion|pricing suggestion|pricing recommendations|suggest(?: a)? price(?: for .*)?|what should (?:i|we) charge|how much should (?:i|we) charge|what should (?:i|we) price|what price should (?:i|we) set|review prices|调价|定价|价格建议|改价|价格调整|哪些价格需要复核|哪些商品需要复核价格|哪些商品需要改价|哪些商品价格不对|(?:价格|售价)(?:合不合理|合理吗|是否合理|是不是合理|贵不贵|偏贵|太贵|太高|太低)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICING_NATURAL = Pattern.compile(
            "prices? look(?:s)? off|what is a fair price for|which prices? need attention",
            Pattern.CASE_INSENSITIVE);
    /** Recommend / pair — not bare "red wine" (that often means a sales report). */
    private static final Pattern SOMMELIER = Pattern.compile(
            "recommend(?: a)? (?:red|white|rose|sparkling)? ?wine(?:\\s+for .*)?|suggest(?: a)? (?:red|white|rose|sparkling)? ?wine(?:\\s+for .*)?|recommend (?:something|a bottle)(?: in stock)? for .*|what should i serve with .*|pair(?:ing)? .*wine|"
                    + "what wine|wine recommendation|food pairing|"
                    + "(?:red|white|rose|sparkling)? ?wine for .*|suggest something(?: in stock)? for .*|something (?:light|fresh|crisp) under .*|"
                    + "suggest a wine|recommend a wine|find (?:me )?(?:a )?wine|"
                    + "葡萄酒推荐|推荐.*葡萄酒|推荐.*红酒|推荐.*白酒|红酒配牛排|白酒配海鲜|"
                    + "配餐|搭配.*酒|.*配.*酒|适合.*酒|清爽.*酒|晚餐喝什么酒|红酒推荐|白葡萄酒推荐|"
                    + "(?:推荐|帮我(?:推荐|挑选|选)|找).{0,24}(?:酒款|葡萄酒|红酒|白酒|起泡酒|酒)",
            Pattern.CASE_INSENSITIVE);
    /** In-stock grocery / beer / snacks — checked before wine when no wine keywords. */
    private static final Pattern GROCERY_RECOMMEND = Pattern.compile(
            "recommend(?: me)?(?: a| some)? (?:beer|lager|ale|ipa|spirits?|vodka|gin|rum|whisky|whiskey|snack|chips|nuts|soft drink|cola|cider)|"
                    + "suggest(?: me)?(?: a| some)? (?:beer|lager|ale|ipa|spirits?|snack|chips|soft drink)|"
                    + "something in stock for (?:a )?bbq|"
                    + "in stock for (?:a )?bbq|"
                    + "recommend(?: something)?(?: in stock)? for (?:a )?bbq|"
                    + "suggest(?: something)?(?: in stock)? for (?:a )?bbq|"
                    + "find (?:me )?(?:a |some )?(?:beer|snacks?|chips|soft drinks?|spirits?)|"
                    + "beer recommendation|snack recommendation|grocery recommendation|"
                    + "推荐.*(?:啤酒|零食|软饮|可乐|烈酒|杂货)|(?:啤酒|零食|软饮|烈酒|杂货)推荐|"
                    + "烧烤.*(?:推荐|配)|(?:推荐|找).*(?:啤酒|零食)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WINE_KEYWORD = Pattern.compile(
            "\\bwine\\b|pairing|shiraz|chardonnay|葡萄酒|红酒|白酒|香槟|配餐|配牛排|配海鲜|配.*酒|什么酒",
            Pattern.CASE_INSENSITIVE);
    /**
     * Any product word that unambiguously belongs to the wine aisle. A customer
     * does not have to phrase a recommendation as "recommend a ... wine": "I need
     * a white wine under $20", "gift wine", "any Pinot Noir?" and "有没有桃红" are
     * all the same request, and a probabilistic classifier must not decide
     * whether they reach the sommelier.
     */
    private static final Pattern WINE_SIGNAL = Pattern.compile(
            "\\bwines?\\b|\\bros[eé]s?(?![a-z0-9])|\\bsparkling\\b|\\bchampagne\\b|\\bprosecco\\b|\\bcava\\b|\\bbrut\\b"
                    + "|\\bfortified\\b|\\bport\\b|\\bsherry\\b|\\bbubbly\\b|\\bplonk\\b"
                    + "|\\bbottle of (?:red|white|ros[eé]|wine|bubbly)\\b"
                    + "|\\b(?:shiraz|syrah|cabernet|merlot|pinot|chardonnay|sauvignon|riesling|malbec|grenache"
                    + "|tempranillo|moscato|sangiovese|semillon|gruner|albarino|nebbiolo|viognier|gamay|primitivo"
                    + "|zinfandel|barbera|mourvedre|mataro|vermentino|verdejo|fiano|arneis|colombard"
                    + "|gewurztraminer|chenin)\\b"
                    + "|葡萄酒|红酒|白葡萄酒|白酒|干红|干白|起泡酒|气泡酒|香槟|桃红|波特酒|雪莉|西拉|设拉子|赤霞珠|梅洛"
                    + "|黑皮诺|霞多丽|长相思|雷司令|莫斯卡托|马尔贝克|歌海娜|丹魄|桑娇维塞|赛美蓉|维欧尼|佳美|仙粉黛"
                    + "|\\b(?:red|white)\\s+(?:under|below|over|between|from|for|with|blend|wine)\\b"
                    + "|\\b(?:dry|sweet|light|full[- ]?bodied|fruity|oaky|smooth|soft|big|low[- ]?tannin"
                    + "|not too sweet|easy[- ]drinking|crisp|fresh)\\s+(?:red|white|rose|ros[eé])\\b"
                    + "|\\bsomething (?:light|fresh|crisp)\\b|\\b(?:nice|good|decent) drop\\b"
                    + "|\\b(?:something|anything|what|which)\\b.{0,30}\\b(?:go(?:es)? with|for|with"
                    + "|pair(?:s|ing)? with|serve with)\\b.{0,20}\\b(?:steak|lamb|seafood|fish|chicken"
                    + "|pasta|pizza|cheese|spicy|asian|bbq|dessert)\\b"
                    + "|\\b(?:something|bottle|drop|gift|present)\\b.{0,40}\\b(?:missus|wife|husband|partner|mum|mom|boss|colleague|friend)\\b"
                    + "|(?:低度数|无酒精|低酒精|脱醇).{0,8}酒|(?:想喝|喝什么|喝点|来一瓶|来瓶|买一瓶|选一瓶).{0,6}酒",
            Pattern.CASE_INSENSITIVE);
    /** "How much is the Shiraz?" is a price lookup, not a recommendation. */
    private static final Pattern WINE_PRICE_ONLY = Pattern.compile(
            "^(?:how much (?:is|are|for|does)|what(?:'s| is) the price|what does .* cost).*"
                    + "|.*(?:多少钱|什么价|价格(?:是)?多少).*",
            Pattern.CASE_INSENSITIVE);
    /**
     * Named spirits are outside the sommelier's scope, but routing them there
     * produces an explicit "use product search" answer instead of a classifier
     * failure. Quantity questions still fall through to the stock lookup.
     */
    private static final Pattern SPIRIT_SIGNAL = Pattern.compile(
            "\\b(?:whisk(?:y|ey)|vodka|rum|gin|tequila|brandy|cognac|scotch|bourbon|baijiu)\\b"
                    + "|茅台|五粮液|二锅头|汾酒|泸州老窖|威士忌|伏特加|朗姆酒|金酒|龙舌兰|白兰地",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_QUANTITY_WORDS = Pattern.compile(
            "\\b(?:how many|how much|stock|inventory|left)\\b|多少|几瓶|几件|库存|还有",
            Pattern.CASE_INSENSITIVE);
    /**
     * Explicit product search or stock lookup keeps its existing behaviour. A
     * varietal word alone must not turn "Find Shiraz" into a recommendation; the
     * recommendation branch still wins for "find me a wine for steak".
     */
    private static final Pattern WINE_LOOKUP = Pattern.compile(
            "^(?:please\\s+)?(?:search|find|look\\s+for|look\\s+up|show\\s+me|where(?:'s| is| are)"
                    + "|how many|how much|do we have|does .* have|is there|what(?:'s| is) the stock"
                    + "|stock (?:of|level))\\b"
                    + "|^(?:帮我)?(?:查一下|查下|查|搜一下|搜下|搜|查找|搜索|找一下|找找|找)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOD_PAIRING_OCCASION = Pattern.compile(
            "\\b(?:steak|lamb|fish|seafood|chicken|pasta|cheese)\\b|牛排|海鲜|羊肉",
            Pattern.CASE_INSENSITIVE);
    /** Vague product recommend — open the Wine/Grocery hub. */
    private static final Pattern RECOMMEND_HUB = Pattern.compile(
            "^(?:please\\s+)?(?:recommend|suggest)(?:\\s+me)?(?:\\s+something)?(?:\\s+in\\s+stock)?$|"
                    + "open (?:the )?recommend(?:ations?)?|product recommend(?:ation)?s?|find (?:me )?something in stock|"
                    + "^(?:请)?推荐(?:点|些)?(?:东西|商品)?$|打开推荐|商品推荐|找(?:点|些)?在库(?:商品)?",
            Pattern.CASE_INSENSITIVE);
    /** Explicit invoice OCR / preview — not bare “invoice” wording (reports use that too). */
    private static final Pattern INVOICE = Pattern.compile(
            "scan(?: (?:this|an?|the))? (?:supplier )?(?:invoice|bill)|read(?: (?:this|an?|the))? (?:supplier )?(?:invoice|bill)|can you (?:read|check) (?:this|an?|the) (?:supplier )?(?:invoice|bill)|upload(?: (?:this|an?|the))? (?:supplier )?(?:invoice|bill)|capture(?: (?:this|an?|the))? (?:supplier )?invoice|take a photo of (?:this|an?|the) (?:supplier )?(?:invoice|bill)|invoice capture|invoice scan|invoice photo|"
                    + "读取.*(?:供应商)?(?:单据|发票|账单)|识别.*(?:供应商)?(?:发票|账单)|上传.*(?:供应商)?(?:发票|账单)|拍照.*(?:供应商)?(?:发票|账单)|请识别.*(?:发票|账单)|(?:帮我)?(?:看一下|看下|看看|查看)(?:一下)?(?:这张|该张)(?:供应商)?(?:发票|账单)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INVOICE_NATURAL = Pattern.compile(
            "snap (?:this|an?|the) (?:supplier )?(?:invoice|bill)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INVOICE_MUTATION = Pattern.compile(
            "\\b(?:create|add|edit|update|delete|remove|archive|restore|cancel|void|close|import|upload|receive|return|transfer|adjust|confirm|approve|save|start|begin|submit|send|publish|post|book|merge)\\b.*\\b(?:invoice|bill)\\b|"
                    + "\\b(?:invoice|bill)\\b.*\\b(?:create|add|edit|update|delete|remove|archive|restore|cancel|void|close|import|upload|receive|return|transfer|adjust|confirm|approve|save|start|begin|submit|send|publish|post|book|merge)\\b|"
                    + "(?:创建|添加|编辑|修改|删除|移除|归档|恢复|取消|作废|关闭|导入|上传|传上去|传一下|收货|退货|调拨|调整|确认|批准|保存|开始|启动|提交|发送|发布|入账|登记|合并).*?(?:发票|账单)|"
                    + "(?:发票|账单).*?(?:创建|添加|编辑|修改|删除|移除|归档|恢复|取消|作废|关闭|导入|上传|传上去|传一下|收货|退货|调拨|调整|确认|批准|保存|开始|启动|提交|发送|发布|入账|登记|合并)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REPORT_CONTEXT = Pattern.compile(
            "sales|sold|revenue|takings|units|quantity|best[- ]?sell(?:er|ing)?|top[- ]?sell(?:er|ing)?|hottest|most popular|sold most|sell(?:s|ing)? most|top sellers?|best sellers?|slow[- ]?moving|dead stock|how much .*sold|how many .*invoice|how many .*supplier bills?|(?:do we have|any) .*invoices?|(?:have we|did we) receive .*bills?|invoice.*(?:received|total|count|paid|cost|price|exist|available|left|还有|有没有|有吗)|bill.*(?:received|total|count|paid|cost|exist|available)|(?:paid|pay|cost).*invoice|supplier.*(?:paid|payment|spend)|滞销|卖不动|慢销|卖[得的]?最好|卖[得的]?最多|卖[得的]?好|卖[得的](?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖|最好卖|最畅销|最热卖|最受欢迎|最抢手|最走俏|销量冠军|销售冠军|销冠|销量|销售|卖了|营业额|发票.*(?:多少|数量|总额|花了|成本|价格|收到|存在|还有|有没有|有吗)|账单.*(?:多少|数量|总额|收到|存在|还有|有没有|有吗)|(?:付款|支付).*发票|供应商.*(?:付款|支出)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WORKFLOW_REPORT_CONTEXT = Pattern.compile(
            "(?:how much|how many|what (?:was|were)) .*"
                    + "(?:purchas(?:e|es|ing)?|reorder(?:ing)?|replenishment|restock(?:ing)?|pricing|price)"
                    + "|(?:purchas(?:e|es|ing)?|reorder(?:ing)?|replenishment|restock(?:ing)?|pricing|price) .*"
                    + "(?:report|history|cost|spend|spent|paid|last|past|previous|yesterday|week|month)"
                    + "|(?:上个月|本月|上周|昨天).*?(?:采购|补货|定价|价格).*?(?:多少|花了|成本|报告|历史|建议|推荐)"
                    + "|(?:定价|价格).*?(?:建议|推荐).*?(?:上个月|本月|上周|昨天)",
            Pattern.CASE_INSENSITIVE);
    /**
     * A request for purchasing advice explicitly grounded in revenue is still
     * advice, not a request for a purchase-cost or revenue-history report. Keep
     * the report guard for those historical questions; only this unambiguous
     * advice framing bypasses the generic "period + purchase + advice" block.
     */
    private static final Pattern REVENUE_GROUNDED_ADVICE = Pattern.compile(
            "(?:根据|基于|按照|结合|参考|参照|依据|按).{0,24}?"
                    + "(?:营业额|营收|销售收入|销售金额|流水|进账).{0,24}?"
                    + "(?:采购|进货|订货|备货|补货).{0,16}?(?:建议|意见|推荐|方案)"
                    + "|(?:采购|进货|订货|备货|补货).{0,12}?(?:建议|意见|推荐|方案).{0,12}?"
                    + "(?:根据|基于|按照|结合|参考|参照|依据|按).{0,24}?"
                    + "(?:营业额|营收|销售收入|销售金额|流水|进账)"
                    + "|\\b(?:based\\s+on|given|using|according\\s+to|from)\\b.{0,48}?"
                    + "\\b(?:revenue|turnover|takings|sales\\s+(?:revenue|income))\\b.{0,48}?"
                    + "\\b(?:purchas(?:e|ing)|procurement|buying|ordering|replenishment|restock(?:ing)?)\\b.{0,32}?"
                    + "\\b(?:advice|recommendations?|suggestions?|plan)\\b"
                    + "|\\b(?:purchas(?:e|ing)|procurement|buying|ordering|replenishment|restock(?:ing)?)\\s+"
                    + "(?:advice|recommendations?|suggestions?|plan)\\b.{0,32}?"
                    + "\\b(?:based\\s+on|given|using|according\\s+to|from)\\b.{0,48}?"
                    + "\\b(?:revenue|turnover|takings|sales\\s+(?:revenue|income))\\b",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    /**
     * The revenue-advice exemption only covers an advice request, not a second
     * request for the purchase or revenue history behind it. Inspect only the
     * tail after the advice phrase so words such as "营业额" in the grounding
     * clause never count as another report request.
     */
    private static final Pattern REPORT_REQUEST_AFTER_ADVICE = Pattern.compile(
            "\\b(?:history|records?|details?|breakdown|reports?|costs?|spending|profit|margins?|orders?|invoices?|"
                    + "how\\s+much|how\\s+many|what\\s+(?:was|were)|list|show|display|compare|trend)\\b"
                    + "|(?:历史|记录|明细|详情|报表|报告|成本|支出|花费|利润|毛利|订单|发票|"
                    + "多少|哪些|列出|显示|查看|对比|趋势|每天|每日|逐日)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern READ_ONLY_ACTION = Pattern.compile(
            "\\b(?:create|add|edit|update|delete|remove|merge|import|upload|receive|return|transfer|adjust|confirm|approve|save|start|begin|submit|send|publish)\\b|"
                    + "新增|添加|创建|编辑|修改|更新|删除|移除|合并|导入|上传|收货|退货|调拨|调整|确认|批准|保存|开始|启动|提交|发送|发布",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ENTITY_WRITE = Pattern.compile(
            "(?:create|add|edit|update|delete|remove|archive|restore|activate|deactivate|cancel|void|close|suspend|duplicate|merge|import|upload|receive|return|transfer|adjust|save|confirm|approve|submit|send|publish)\\b.*\\b(?:customer|client|product|item|catalogue|catalog|supplier|vendor|order|stock|inventory|classification|category|customer group|price list|gift card|stocktake|buying period|balance)\\b|"
                    + "\\b(?:customer|client|product|item|catalogue|catalog|supplier|vendor|order|stock|inventory|classification|category|customer group|price list|gift card|stocktake|buying period|balance)\\b.*\\b(?:create|add|edit|update|delete|remove|archive|restore|activate|deactivate|cancel|void|close|suspend|duplicate|merge|import|upload|receive|return|transfer|adjust|save|confirm|approve|submit|send|publish)\\b|"
                    + "(?:创建|添加|编辑|修改|更新|删除|移除|归档|恢复|启用|停用|取消|作废|关闭|暂停|复制|合并|导入|上传|收货|退货|调拨|调整|保存|确认|批准|提交|发送|发布).*?(?:客户|顾客|产品|商品|目录|供应商|采购单|采购订单|订单|库存|分类|客户分组|价目表|价格表|礼品卡|盘点|采购周期|客户余额)|"
                    + "(?:客户|顾客|产品|商品|目录|供应商|采购单|采购订单|订单|库存|分类|客户分组|价目表|价格表|礼品卡|盘点|采购周期|客户余额).*?(?:创建|添加|编辑|修改|更新|删除|移除|归档|恢复|启用|停用|取消|作废|关闭|暂停|复制|合并|导入|上传|收货|退货|调拨|调整|保存|确认|批准|提交|发送|发布)",
            Pattern.CASE_INSENSITIVE);
    /** Ambiguous imperative mutations still need a guided clarification, never LLM classification. */
    private static final Pattern GENERIC_WRITE_REQUEST = Pattern.compile(
            "^(?:(?:please\\s+)?(?:can|could|would|will)\\s+you\\s+(?:please\\s+)?|please\\s+)?"
                    + "(?:save|delete|remove|edit|update|change|modify|create|add|submit|confirm|approve|send|publish|merge|import|archive|restore|cancel|void|receive|adjust|transfer|return|activate|deactivate|duplicate|close)\\b.*$|"
                    + "^(?:请帮我|请帮忙|麻烦帮我|麻烦|帮我|帮忙|请)?(?:保存|删除|移除|编辑|修改|更新|创建|添加|提交|确认|批准|发送|发布|合并|导入|归档|恢复|取消|作废|收货|调整|调拨|退货|启用|停用|复制|关闭).*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GENERIC_WRITE_STATUS_QUESTION = Pattern.compile(
            "^(?=.*(?:保存|删除|移除|编辑|修改|更新|创建|添加|提交|确认|批准|发送|发布|合并|导入|归档|恢复|取消|作废|收货|调整|调拨|退货|启用|停用|复制|关闭)).*(?:了吗|了没有|没有|吗|么)[?!.]*$");
    /** Imperative purchase/price wording must fail closed before model routing. */
    private static final Pattern EXPLICIT_EXECUTION = Pattern.compile(
            "\\b(?:place|send|create|approve|apply|execute|finalize|commit)\\s+(?:the\\s+)?(?:purchase\\s+)?(?:order|replenishment|restock|suggestions?|prices?|pricing)\\b|"
                    + "\\b(?:submit|confirm|save|publish|approve|apply|send|create|set|change|update|raise|lower|reprice)\\s+(?:(?:this|the|these|a|an|new|suggested|recommended|proposed)\\s+)*(?:purchase\\s+)?(?:order|price changes?|prices?|price|pricing|replenishment|restock)\\b|"
                    + "\\b(?:buy|purchase|order)\\s+(?:these|those|the items?|the products?|it|them|now|today)\\b|"
                    + "(?:下单|采购这些|购买这些|执行补货|提交补货|提交采购订单|确认采购单|确认这些订单|确认这个订单|发送采购订单|保存价格变更|保存这些价格|应用这些价格|确认这些价格|发布价格|执行调价|直接调价|直接改价|设置这些价格|修改这些价格|马上提交订单|立即保存价格)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DIRECT_EXECUTION_ZH = Pattern.compile(
            "把这些建议下单|直接把价格改了|直接(?:调价|改价)|(?:帮我)?把.*?(?:价格|售价)(?:改了|改掉)|(?:直接\\s*)?把.+?(?:补到|补足|补至|加到)\\s*\\d+\\s*(?:件|个|瓶|箱)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DIRECT_EXECUTION_EN = Pattern.compile(
            "(?:top up|restock|replenish|bring)\\s+(?:these|the)\\s+(?:items|products|lines|stock)\\s+(?:to|up to)\\s*\\d+\\s*(?:units?|items?|cases?|bottles?)?|"
                    + "(?:top up|restock|replenish|bring)\\s+(?:all(?:\\s+the)?|the)?\\s*[a-z][a-z -]*\\s+(?:to|up to)\\s*\\d+\\s*(?:units?|items?|cases?|bottles?)?|"
                    + "(?:ring up\\b.*\\bsale\\b|charge\\b.*\\b(?:sale|customer)\\b|take payment for|process payment for)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMERIC_PURCHASE_EXECUTION = Pattern.compile(
            "\\b(?:order|buy|purchase)\\s+\\d+\\s+(?:units?|items?|cases?|bottles?)\\s+of\\s+[a-z][a-z0-9 -]*\\b|"
                    + "(?:订|下单|采购|买|购买).{0,24}\\d+\\s*(?:件|个|瓶|箱|包|盒)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMERIC_PRICE_EXECUTION = Pattern.compile(
            "\\b(?:set|change|raise|lower|update|apply)\\s+(?:the\\s+)?[a-z][a-z0-9 -]*?(?:\\s+price)?\\s*(?:to|at)\\s*\\$?\\d+(?:\\.\\d{1,2})?\\b|"
                    + "(?:直接\\s*)?把.+?(?:价格|售价)\\s*(?:改成|调整为|设为)\\s*\\$?\\d+(?:\\.\\d{1,2})?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUPPLIER_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|look up|check)(?:\\s+me)?\\s+(?:the\\s+)?suppliers?|"
                    + "(?:supplier|suppliers)\\s+(?:list|directory|lookup)|who are (?:our|the) suppliers?|"
                    + "供应商(?:列表|目录|查询)|(?:查看|打开|查询|搜索)供应商",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ORDER_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|look up|check)(?:\\s+me)?\\s+(?:the\\s+)?(?:purchase\\s+)?orders?|"
                    + "(?:purchase\\s+orders?|(?<![a-z0-9])p[.]?o[.]?s?(?![a-z0-9]))\\s*(?:list|lookup)?|"
                    + "(?:查看|打开|查询|搜索)(?:采购单|采购订单|订单)|采购(?:单|订单)(?:列表|历史)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCKTAKE_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|check)(?:\\s+me)?\\s+(?:the\\s+)?(?:stocktake|stock take|inventory count)|"
                    + "(?:go to|open)\\s+stocktake|"
                    + "(?:查看|打开|进入|去)\\s*(?:库存)?盘点|库存盘点|盘点列表",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLASSIFICATION_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?classifications?|"
                    + "(?:查看|打开|查询|搜索)分类(?:列表|目录)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CUSTOMER_GROUP_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?customer groups?|"
                    + "(?:查看|打开|查询|搜索)客户分组|客户组(?:列表|目录)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE_LIST_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?price lists?|"
                    + "(?:查看|打开|查询|搜索)(?:价目表|价格表)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GIFT_CARD_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?gift cards?|"
                    + "(?:查看|打开|查询|搜索)礼品卡(?:列表)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BUYING_PERIOD_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?buying periods?|"
                    + "(?:查看|打开|查询|搜索)采购周期",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BALANCE_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?customer balances?|"
                    + "(?:查看|打开|查询|搜索)客户余额|客户对账单(?:列表)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BULK_PRICE_LOOKUP = Pattern.compile(
            "(?:show|open|view|list|search|find|check)(?:\\s+me)?\\s+(?:the\\s+)?(?:bulk price edit(?:ing)?|bulk pricing|bulk price review)|"
                    + "(?:查看|打开|查询|搜索)?(?:批量改价|批量定价|批量价格编辑|批量改价页面)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_LIST_LOOKUP = Pattern.compile(
            "^(?:stock|inventory|what(?:'s| is)\\s+(?:in\\s+)?stock|what(?:'s| is)\\s+(?:our\\s+)?inventory|how(?:'s| is)\\s+(?:our\\s+)?stock(?:\\s+looking)?|inventory\\s+status|库存情况(?:怎么样|如何)?|现在库存怎么样|店里有什么库存|有什么现货)[?.!。！？]*$",
            Pattern.CASE_INSENSITIVE);

    private WorkflowRouteRouter() {}

    /**
     * Invoice OCR navigation only. Checked before {@link #hasWriteIntent} because
     * “upload … supplier bill” also matches supplier entity-write heuristics.
     */
    public static Override invoiceScanOverride(String question) {
        if (question == null || question.isBlank()) {
            return null;
        }
        AssistantFastPathRouter.Match capabilityQuestion = AssistantFastPathRouter.maybeMatch(question);
        if (capabilityQuestion != null
                && ("qa".equals(capabilityQuestion.intent())
                || "report_adhoc".equals(capabilityQuestion.intent()))) {
            return null;
        }
        String normalized = AssistantFastPathRouter.normalize(question);
        if ((INVOICE.matcher(normalized).find() || INVOICE_NATURAL.matcher(normalized).find())
                && !INVOICE_MUTATION.matcher(normalized).find()
                && !REPORT_CONTEXT.matcher(normalized).find()) {
            return new Override("navigate", "/invoices");
        }
        return null;
    }

    public static Override maybeOverride(String question) {
        if (question == null || question.isBlank()) return null;
        Override invoiceScan = invoiceScanOverride(question);
        if (invoiceScan != null) {
            return invoiceScan;
        }
        String normalized = AssistantFastPathRouter.normalize(question);
        if (STOCK_LIST_LOOKUP.matcher(normalized).matches()) {
            return new Override("navigate", "/stock/list");
        }
        AssistantFastPathRouter.Match capabilityQuestion = AssistantFastPathRouter.maybeMatch(question);
        if (capabilityQuestion != null
                && ("qa".equals(capabilityQuestion.intent())
                || "report_adhoc".equals(capabilityQuestion.intent()))) {
            return null;
        }
        if (hasWriteIntent(question)) return null;
        if (!READ_ONLY_ACTION.matcher(normalized).find() && SUPPLIER_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/suppliers");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find()
                && !WORKFLOW_REPORT_CONTEXT.matcher(normalized).find()
                && !DirectAnswerService.looksLikePurchaseOrderCount(question)
                && ORDER_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/orders");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && STOCKTAKE_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/stocktake");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && CLASSIFICATION_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/classifications");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && CUSTOMER_GROUP_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/customer-groups");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && PRICE_LIST_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/pricelists");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && GIFT_CARD_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/giftcards");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && BUYING_PERIOD_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/stock/buying-periods");
        }
        if (!READ_ONLY_ACTION.matcher(normalized).find() && BALANCE_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/customers/balances");
        }
        // Bulk-price phrases often include 编辑/edit; the lookup pattern is specific enough
        // that the generic write-action guard must not block page navigation.
        if (BULK_PRICE_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/stock/bulk-price-edit");
        }
        if (looksLikeReplenishment(normalized)
                && !READ_ONLY_ACTION.matcher(normalized).find()
                && (!WORKFLOW_REPORT_CONTEXT.matcher(normalized).find()
                || isRevenueGroundedAdviceOnly(normalized)
                || REPLENISHMENT_COUNT.matcher(normalized).find())) {
            return new Override("navigate", replenishmentRoute(normalized));
        }
        if ((PRICING.matcher(normalized).find() || PRICING_NATURAL.matcher(normalized).find())
                && !READ_ONLY_ACTION.matcher(normalized).find()
                && !WORKFLOW_REPORT_CONTEXT.matcher(normalized).find()) {
            return new Override("navigate", "/stock/price-suggestions");
        }
        if (GROCERY_RECOMMEND.matcher(normalized).find()
                && !WINE_KEYWORD.matcher(normalized).find()
                && !REPORT_CONTEXT.matcher(normalized).find()) {
            return new Override("navigate", "/recommend/grocery");
        }
        if (SOMMELIER.matcher(normalized).find() && !REPORT_CONTEXT.matcher(normalized).find()) {
            // BBQ / party snack phrasing without wine stays on grocery even if SOMMELIER's
            // broad "recommend something for …" also matched.
            if (GROCERY_RECOMMEND.matcher(normalized).find()
                    && !WINE_KEYWORD.matcher(normalized).find()
                    && !FOOD_PAIRING_OCCASION.matcher(normalized).find()) {
                return new Override("navigate", "/recommend/grocery");
            }
            return new Override("navigate", "/sommelier");
        }
        // Common customer wording rarely starts with "recommend a ... wine". Any
        // unambiguous wine product word is enough unless the sentence is a report,
        // a workflow history/cost question, an explicit write, or a price lookup.
        if (WINE_SIGNAL.matcher(normalized).find()
                && !REPORT_CONTEXT.matcher(normalized).find()
                && !WORKFLOW_REPORT_CONTEXT.matcher(normalized).find()
                && !WINE_PRICE_ONLY.matcher(normalized).find()
                && !WINE_LOOKUP.matcher(normalized).find()) {
            if (GROCERY_RECOMMEND.matcher(normalized).find()
                    && !WINE_KEYWORD.matcher(normalized).find()
                    && !FOOD_PAIRING_OCCASION.matcher(normalized).find()) {
                return new Override("navigate", "/recommend/grocery");
            }
            return new Override("navigate", "/sommelier");
        }
        if (RECOMMEND_HUB.matcher(normalized).find() && !REPORT_CONTEXT.matcher(normalized).find()) {
            return new Override("navigate", "/recommend");
        }
        if (SPIRIT_SIGNAL.matcher(normalized).find()
                && !STOCK_QUANTITY_WORDS.matcher(normalized).find()
                && !REPORT_CONTEXT.matcher(normalized).find()
                && !WORKFLOW_REPORT_CONTEXT.matcher(normalized).find()
                && !WINE_LOOKUP.matcher(normalized).find()) {
            return new Override("navigate", "/sommelier");
        }
        return null;
    }

    private static String replenishmentRoute(String question) {
        boolean nextWeek = question.matches("(?is).*(下周|未来一周|接下来一周|未来\\s*7\\s*天|next week|coming week|next 7 days|next seven days).*");
        boolean alcohol = question.matches("(?is).*(\\balcohol\\b|\\bwines?\\b|\\bbeers?\\b|\\bliquors?\\b|\\bspirits?\\b|\\bwhisk(?:y|e)y\\b|\\bciders?\\b|酒|葡萄酒|红酒|白酒|啤酒|洋酒|烈酒|果酒|米酒|清酒|伏特加|威士忌|鸡尾酒).*");
        if (!nextWeek && !alcohol) return "/stock/replenishment";
        StringBuilder route = new StringBuilder("/stock/replenishment?");
        if (nextWeek) route.append("coverageDays=7");
        if (alcohol) {
            if (nextWeek) route.append('&');
            route.append("scope=alcohol");
        }
        return route.toString();
    }

    /** Shared route builder for fast paths that already know the user means replenishment. */
    public static String replenishmentRouteFor(String question) {
        return replenishmentRoute(question == null ? "" : question);
    }

    private static boolean looksLikeReplenishment(String normalized) {
        return REPLENISHMENT.matcher(normalized).find()
                || REPLENISHMENT_NATURAL.matcher(normalized).find()
                || REPLENISHMENT_QUESTION.matcher(normalized).find()
                || REPLENISHMENT_ADVICE.matcher(normalized).find()
                || REPLENISHMENT_COUNT.matcher(normalized).find();
    }

    /** Exposed for query-agent guards and tests; uses the same rules as workflow routing. */
    public static boolean looksLikeReplenishmentQuestion(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        return looksLikeReplenishment(AssistantFastPathRouter.normalize(question));
    }

    private static boolean isRevenueGroundedAdviceOnly(String normalized) {
        Matcher advice = REVENUE_GROUNDED_ADVICE.matcher(normalized);
        return advice.find() && !REPORT_REQUEST_AFTER_ADVICE.matcher(normalized.substring(advice.end())).find();
    }

    /**
     * Public semantic check for the grounded-question planner. It is true only
     * for an advice-only request explicitly grounded in revenue; history/cost
     * questions and mixed report requests remain outside this exception.
     */
    public static boolean isRevenueGroundedReplenishmentAdvice(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String normalized = AssistantFastPathRouter.normalize(question);
        return looksLikeReplenishment(normalized) && isRevenueGroundedAdviceOnly(normalized);
    }

    /**
     * Returns true when an utterance explicitly asks the assistant to perform a
     * business mutation. Such questions must fail closed before model
     * classification so a model cannot turn them into a read-only page link.
     */
    public static boolean hasWriteIntent(String question) {
        if (question == null || question.isBlank()) return false;
        String normalized = AssistantFastPathRouter.normalize(question);
        AssistantFastPathRouter.Match capabilityQuestion = AssistantFastPathRouter.maybeMatch(question);
        if (capabilityQuestion != null
                && ("qa".equals(capabilityQuestion.intent())
                || capabilityQuestion.intent().startsWith("report_"))) return false;
        boolean historicalQuestion = normalized.matches(
                "^(?:what|how|did|were|was)\\b.*\\b(?:today|yesterday|last|past|previous|week|month)\\b.*$");
        if (historicalQuestion && !EXPLICIT_EXECUTION.matcher(normalized).find()) return false;
        if (GENERIC_WRITE_STATUS_QUESTION.matcher(normalized).matches()) return false;
        if (GENERIC_WRITE_REQUEST.matcher(normalized).matches()) return true;
        boolean reportQuestion = REPORT_CONTEXT.matcher(normalized).find();
        if ((!reportQuestion && INVOICE_MUTATION.matcher(normalized).find())
                || DIRECT_EXECUTION_ZH.matcher(normalized).find()
                || DIRECT_EXECUTION_EN.matcher(normalized).find()
                || NUMERIC_PRICE_EXECUTION.matcher(normalized).find()
                || NUMERIC_PURCHASE_EXECUTION.matcher(normalized).find()
                || normalized.matches("(?is).*(?:收银|结账|收费|收款).{0,20}(?:顾客|客户|销售|付款|货款).*")
                || (!reportQuestion && ENTITY_WRITE.matcher(normalized).find())) return true;
        if (EXPLICIT_EXECUTION.matcher(normalized).find()
                && (looksLikeReplenishment(normalized)
                || PRICING.matcher(normalized).find()
                || PRICING_NATURAL.matcher(normalized).find()
                || normalized.matches(".*\\b(?:order|purchase|buy|replenishment|restock|price|prices|pricing)\\b.*")
                || normalized.matches(".*(?:下单|订单|采购|购买|补货|价格|调价).*"))) {
            return true;
        }
        return READ_ONLY_ACTION.matcher(normalized).find()
                && (looksLikeReplenishment(normalized) || PRICING.matcher(normalized).find()
                || PRICING_NATURAL.matcher(normalized).find());
    }

    public record Override(String intent, String route) {}
}
