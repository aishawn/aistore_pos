package com.orithos.modules.ai.agent;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

/**
 * Recognises read-only product-identity questions - "1330是什么商品",
 * "5084和1330的区别", "what is product 5084" - that the main assistant answers with
 * the product lookup tool from verified catalogue data.
 *
 * <p>These are entity lookups, not report capabilities. Without this guard the
 * query-agent planner's contract ("no exact report capability -> unsupported")
 * turns every such lookup into a refusal or a stock clarification, even though
 * the catalogue already holds the answer (id, name, category, status, price,
 * barcode, on-hand quantity).
 */
public final class ProductEntityQuestion {

    private static final Pattern WRITE = Pattern.compile(
            "(?is).*(?:修改|更改|改成|改为|删除|移除|添加|新增|设置|调整|下单|创建|更新|保存|确认|提交|写入|导入|导出|采购|进货|退货|盘点).*"
                    + "|.*\\b(?:create|add|update|delete|remove|set|change|edit|import|export|receive|order|purchase|buy|sell|save|confirm|submit|write|reprice)\\b.*");

    private static final Pattern ANALYTIC = Pattern.compile(
            "(?is).*(?:销量|销售|销售额|营业额|卖了多少|卖了多少件|卖了多少瓶|利润|毛利|排行|排名|最多|最少|最高|最低|趋势|预测|报表|汇总|总计|合计|库存|供应商|客户|顾客|会员|流水|客单|多少件|多少瓶|多少箱|好卖).*"
                    + "|.*\\b(?:sales?|revenue|profit|margin|ranking|rank|top|best|worst|trend|forecast|report|summary|stock|inventory|stocktake|supplier|customer|turnover|units?|bottles?|average\\s+ticket|selling|sold)\\b.*"
                    + "|.*\\b(?:sale|sales|selling|sold)\\w+.*");

    /** A term may contain spaces only in the Chinese patterns, where the surrounding anchors keep it bounded. */
    private static final String TERM = "([A-Za-z0-9][A-Za-z0-9/._\\- &]{0,31})";
    private static final String CODE = "([A-Za-z0-9][A-Za-z0-9/._-]{0,31})";
    private static final String CODE_PREFIX = "(?:(?:product|sku|item|code|barcode)\\s+)?";

    private static final Pattern IDENTITY_ZH = Pattern.compile(
            "(?is)^\\s*(?:请问|帮我查一下|帮我看看|查一下|告诉我|我想知道)?\\s*" + TERM
                    + "\\s*(?:是|叫|代表)\\s*(?:什么|啥|哪个|哪款|哪一款|哪一种|什么东西|什么商品|什么产品|啥商品|什么牌子|什么品牌|什么型号|什么类别|什么品类|哪类).*");

    private static final Pattern IDENTITY_ATTRIBUTE_ZH = Pattern.compile(
            "(?is)^\\s*(?:请问|帮我查一下|帮我看看|查一下|告诉我)?\\s*" + TERM
                    + "\\s*(?:的)?\\s*(?:名称是什么|叫什么|叫啥|名字是什么|条码|barcode|价格|售价|标价|多少钱|卖多少钱|卖多少|什么价|什么价格|几块钱|状态|品类|分类|类别|品牌|型号|是什么|是哪款|是哪一款|是哪一种|是哪一类).*");

    private static final Pattern COMPARE_ZH = Pattern.compile(
            "(?is)^\\s*(?:请问|对比一下|比较一下|对比|比较|帮我对比|帮我比较)?\\s*" + TERM
                    + "\\s*(?:和|与|跟|vs\\.?|VS)\\s*" + TERM
                    + "\\s*(?:的)?\\s*(?:有什么区别|有什么不同|有啥区别|有啥不同|有什么差别|有什么差异|有什么不一样|有啥不一样|区别|不同|差异|差别|对比|比较|区别是什么).*");

    private static final Pattern IDENTITY_EN = Pattern.compile(
            "(?is)^\\s*(?:please\\s+)?(?:"
                    + "what\\s+is\\s+(?:the\\s+)?" + CODE_PREFIX + CODE + "\\s*(?:\\?|$)"
                    + "|what's\\s+" + CODE_PREFIX + CODE + "\\s*(?:\\?|$)"
                    + "|whats\\s+" + CODE_PREFIX + CODE + "\\s*(?:\\?|$)"
                    + "|what\\s+does\\s+" + CODE_PREFIX + CODE + "\\s+mean\\b.*"
                    + "|which\\s+product\\s+is\\s+" + CODE_PREFIX + CODE + "\\s*(?:\\?|$)"
                    + "|what\\s+product\\s+is\\s+" + CODE_PREFIX + CODE + "\\s*(?:\\?|$)"
                    + ")");

    private static final Pattern PRICE_EN = Pattern.compile(
            "(?is)^\\s*(?:please\\s+)?(?:"
                    + "how\\s+much\\s+(?:is|are)\\s+(?:the\\s+|a\\s+)?" + TERM + "\\s*[?.!]?\\s*$"
                    + "|how\\s+much\\s+does\\s+(?:the\\s+|a\\s+)?" + TERM + "\\s+cost\\s*[?.!]?\\s*$"
                    + "|what\\s+does\\s+(?:the\\s+|a\\s+)?" + TERM + "\\s+cost\\s*[?.!]?\\s*$"
                    + "|what(?:'s| is)\\s+the\\s+price\\s+(?:of|for)\\s+(?:the\\s+|a\\s+)?" + TERM + "\\s*[?.!]?\\s*$"
                    + "|how\\s+much\\s+for\\s+(?:the\\s+|a\\s+)?" + TERM + "\\s*[?.!]?\\s*$"
                    + ")");

    private static final Pattern COMPARE_EN_VERB = Pattern.compile(
            "(?is)^\\s*(?:please\\s+)?(?:compare|contrast|what(?:'s|\\s+is)\\s+the\\s+difference\\s+between|difference\\s+between)\\s+"
                    + TERM + "\\s*(?:and|vs\\.?|versus|with|to)\\s*" + TERM + "\\s*[?？]?$");

    private static final Pattern COMPARE_EN_BARE = Pattern.compile(
            "(?is)^\\s*(?:please\\s+)?(?:product\\s+|sku\\s+|item\\s+|code\\s+|barcode\\s+)?" + CODE
                    + "\\s*(?:vs\\.?|versus|and)\\s*(?:product\\s+|sku\\s+|item\\s+|code\\s+|barcode\\s+)?" + CODE
                    + "\\s*[?？]?$");

    private ProductEntityQuestion() {
    }

    public static boolean matches(String question) {
        if (question == null || question.isBlank()) return false;
        String q = question.trim();
        if (WRITE.matcher(q).matches()) return false;
        if (ANALYTIC.matcher(q).matches()) return false;
        return IDENTITY_ZH.matcher(q).matches()
                || IDENTITY_ATTRIBUTE_ZH.matcher(q).matches()
                || COMPARE_ZH.matcher(q).matches()
                || IDENTITY_EN.matcher(q).matches()
                || PRICE_EN.matcher(q).matches()
                || COMPARE_EN_VERB.matcher(q).matches()
                || COMPARE_EN_BARE.matcher(q).matches();
    }

    /**
     * Extracts the single product term of a product-identity question such as
     * "1330是什么商品" or "what is product 5084?". Comparison questions and
     * anything that does not name exactly one product return null so they keep
     * the model-with-tools path.
     */
    public static String singleIdentityTerm(String question) {
        if (question == null || question.isBlank()) return null;
        String q = question.trim();
        if (WRITE.matcher(q).matches() || ANALYTIC.matcher(q).matches()) return null;
        Matcher m = IDENTITY_ZH.matcher(q);
        if (m.matches()) return cleanTerm(m.group(1));
        m = IDENTITY_ATTRIBUTE_ZH.matcher(q);
        if (m.matches()) return cleanTerm(m.group(1));
        m = IDENTITY_EN.matcher(q);
        if (m.matches()) {
            // Every English alternative carries its own CODE group; exactly one is non-null.
            for (int i = 1; i <= m.groupCount(); i++) {
                if (m.group(i) != null) return cleanTerm(m.group(i));
            }
        }
        m = PRICE_EN.matcher(q);
        if (m.matches()) {
            for (int i = 1; i <= m.groupCount(); i++) {
                if (m.group(i) != null) return cleanTerm(m.group(i));
            }
        }
        return null;
    }

    private static String cleanTerm(String raw) {
        if (raw == null) return null;
        String term = raw.trim().replaceAll("\\s+", " ");
        return term.isEmpty() ? null : term;
    }
}
