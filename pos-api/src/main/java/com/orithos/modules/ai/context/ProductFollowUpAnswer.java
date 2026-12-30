package com.orithos.modules.ai.context;

import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.TenantContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic object-level follow-ups about a concrete product: its price, its stock,
 * and price comparisons between two products.
 *
 * <p>Examples handled without the free-form model:
 * "1330是什么商品" is answered by the identity path; then "它比5084贵多少",
 * "5084还有库存吗", "它多少钱", "How much is 5084?", "Which is cheaper, 1330 or 5084?"
 * are answered here from the read-only product catalogue so the numbers never drift.</p>
 */
public final class ProductFollowUpAnswer {

    private static final String SOURCE = "Orithos 门店商品目录";
    private static final String SOURCE_EN = "Orithos store product catalogue";

    public record Outcome(String fastPathId, String answer, Map<String, String> slots) {
    }

    private record Product(String id, String name, BigDecimal price, BigDecimal qty) {
    }

    private record Resolved(Product product, String error) {
    }

    private static final Pattern PRONOUN = Pattern.compile(
            "(?is)(?<![A-Za-z])(?:it|its|this|that|these|those)(?![A-Za-z])|它|它的|这款|这个商品|这个东西|该商品|那个商品|这东西|它们");

    private static final Pattern PRICE_WORDS = Pattern.compile(
            "(?is)多少钱|价格|价钱|售价|零售价|卖多少钱|什么价|贵不贵|贵吗|便宜吗|贵多少|便宜多少|哪个贵|哪个便宜|谁贵|谁便宜"
                    + "|贵|便宜"
                    + "|\\bprice\\b|\\bprices\\b|\\bcost\\b|\\bhow\\s+much\\s+(?:is|are|does|do|was|were|for)\\b"
                    + "|\\bhow\\s+expensive\\b|\\bexpensive\\b|\\bcheaper\\b|\\bdearer\\b|\\bcosts?\\s+more\\b");

    private static final Pattern STOCK_WORDS = Pattern.compile(
            "(?is)库存|存货|有货|有库存|还有(?:多少|多少货|几|剩|吗)|还剩|剩多少|剩下|缺货|断货|没货|在库|可售"
                    + "|\\bin\\s+stock\\b|\\bstock\\b|\\binventory\\b|\\bon\\s+hand\\b|\\bleft\\b|remaining|\\bavailable\\b");

    private static final Pattern COMPARE_WORDS = Pattern.compile(
            "(?is)比(?!如)|区别|差别|不同|差异|对比|比较|相比|哪个更|哪个贵|哪个便宜|谁贵|谁便宜|哪个便宜"
                    + "|\\bvs\\.?\\b|\\bversus\\b|\\bcompare\\b|\\bcomparison\\b|\\bdifference\\b|\\bdiffer\\b"
                    + "|\\bmore\\s+expensive\\b|\\bcheaper\\b|\\bthan\\b");

    private static final Pattern SALES_WORDS = Pattern.compile(
            "(?is)卖了(?:多少|几|什么)|卖得|销售额|销量|销售收入|营业额|营收|\\brevenue\\b|\\bunits\\s+sold\\b|\\bsold\\b|\\bsales\\b");

    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.])(?:#|？)?(\\d{1,8})(?![\\d.])");

    private static final Pattern AFTER_UNIT = Pattern.compile(
            "(?is)^(?:年|月|日|号|號|点|點|分|秒|天|周|期|件|瓶|罐|个|個|箱|盒|包|袋|桶|支|条|款|种|張|张|把|台|份|只|双|套|组|克|公斤|千克|升|毫升|斤|%|"
                    + "items?|pieces?|bottles?|cans?|packs?|boxes?|units?|skus?|days?|weeks?|months?|years?|hours?|mins?|g\\b|kg\\b|ml\\b|l\\b|元|块)");

    private static final String THRESHOLD_OPERATOR =
            "不超过|不高于|不多于|不低于|不少于|至少|低于|少于|小于|不到|不足|超过|高于|多于|大于"
                    + "|\\bat\\s+most\\b|\\bat\\s+least\\b|\\bno\\s+more\\s+than\\b|\\bno\\s+less\\s+than\\b"
                    + "|\\bless\\s+than\\b|\\bfewer\\s+than\\b|\\bmore\\s+than\\b|\\bgreater\\s+than\\b"
                    + "|\\bbelow\\b|\\bunder\\b|\\bover\\b|\\babove\\b";

    /**
     * A numeric stock threshold ("库存低于20", "stock under 10"). A single
     * product's threshold comparison is answered from that product's stock;
     * list wording ("哪些商品", "which products") stays on the unsupported
     * scope-filter path so the store is never asked to rank a filtered list.
     */
    private static final Pattern STOCK_THRESHOLD = Pattern.compile(
            "(?is)(?:库存|存货|stock|inventory)(?:数量|件数|余额|水平)?[^\\d。！？?!]{0,10}?(" + THRESHOLD_OPERATOR + ")"
                    + "[^\\d。！？?!]{0,6}?(\\d+(?:\\.\\d+)?)"
                    + "|(" + THRESHOLD_OPERATOR + ")[^\\d。！？?!]{0,6}?(\\d+(?:\\.\\d+)?)"
                    + "[^。！？?!]{0,16}?(?:库存|存货|stock|inventory)");

    private static final Pattern THRESHOLD_LIST_WORDS = Pattern.compile(
            "(?is)哪些|哪几|哪款|哪个|清单|列表|列出|列一下|列出来|排行|排名|有多少|有几个|几款|几种|多少款|多少种|的商品|的产品|的货品"
                    + "|\\bwhich\\b|\\blist\\b|\\bhow\\s+many\\b|\\btop\\b|\\brank(?:ing)?\\b|\\bproducts\\b|\\bitems\\b|\\bskus?\\b");

    private enum ThresholdOperator {
        LT("低于", "below"), LE("不超过", "at most"), GT("超过", "above"), GE("不低于", "at least");

        private final String zh;
        private final String en;

        ThresholdOperator(String zh, String en) {
            this.zh = zh;
            this.en = en;
        }

        private boolean satisfied(BigDecimal qty, BigDecimal value) {
            int cmp = qty.compareTo(value);
            return switch (this) {
                case LT -> cmp < 0;
                case LE -> cmp <= 0;
                case GT -> cmp > 0;
                case GE -> cmp >= 0;
            };
        }

        private String zhVerdict(BigDecimal qty, BigDecimal value) {
            boolean ok = satisfied(qty, value);
            String verdict = switch (this) {
                case LT -> ok ? "低于" : "不低于";
                case LE -> ok ? "不超过" : "超过";
                case GT -> ok ? "超过" : "不超过";
                case GE -> ok ? "不低于" : "低于";
            };
            return verdict + " " + plain(value) + " 件";
        }

        private String enVerdict(BigDecimal qty, BigDecimal value) {
            boolean ok = satisfied(qty, value);
            String verdict = switch (this) {
                case LT -> ok ? "below" : "not below";
                case LE -> ok ? "at most" : "more than";
                case GT -> ok ? "above" : "not above";
                case GE -> ok ? "at least" : "less than";
            };
            return verdict + " " + plain(value) + " units";
        }

        private static String plain(BigDecimal value) {
            return value.stripTrailingZeros().toPlainString();
        }
    }

    private record StockThreshold(ThresholdOperator operator, BigDecimal value, int numberStart, int numberEnd) {
    }

    /**
     * Filter/ranking wording means the user is asking for a set of products (for example
     * "库存低于10的商品" or "top 3 by stock"), never for the single product whose id
     * happens to equal the number in the sentence.
     */
    private static final Pattern SET_OR_FILTER_WORDS = Pattern.compile(
            "(?is)低于|少于|超过|高于|以上|以下|不到|不足|至少|最多|最少|哪些|哪几|几种|几个|多少种|多少款|排名|榜单|排行|最贵|最便宜|畅销|滞销"
                    + "|\\btop\\b|\\bbest\\b|\\bworst\\b|\\bbelow\\b|\\bunder\\b|\\bover\\b|\\babove\\b|\\bless\\s+than\\b|\\bmore\\s+than\\b|\\bat\\s+least\\b"
                    + "|\\bwhich\\s+(?:products?|items?|skus?)\\b|\\blist\\s+(?:all|the)\\b|\\bhow\\s+many\\s+(?:products?|items?|skus?)\\b"
                    + "|\\bcheapest\\b|\\bmost\\s+expensive\\b|\\bslow\\s*moving\\b|\\bfast\\s*moving\\b");

    /**
     * Wording that points at a metric/period rather than at a product object. Combined
     * with a pronoun ("this month's profit", "这个月毛利") it signals a new question,
     * not "this product".
     */
    private static final Pattern METRIC_OR_PERIOD_WORDS = Pattern.compile(
            "(?is)今天|昨天|前天|本周|这周|上周|本月|这个月|上个月|今年|去年|最近|过去|销量|销售额|营业收入|营业额|营收|毛利|利润|成本|合计|总计|汇总|报表|报告|整体"
                    + "|\\btoday\\b|\\byesterday\\b|\\bthis\\s+(?:week|month|year)\\b|\\blast\\s+(?:week|month|year)\\b|\\bweek\\b|\\bmonth\\b|\\byear\\b"
                    + "|\\bprofit\\b|\\bmargin\\b|\\brevenue\\b|\\bsales\\b|\\bturnover\\b|\\bcost\\b|\\btotal\\b|\\breport\\b|\\bsummary\\b|\\boverall\\b");

    private final NativeAiReportQueryService reports;

    public ProductFollowUpAnswer(NativeAiReportQueryService reports) {
        this.reports = reports;
    }

    /**
     * Returns an outcome when the question is an object-level price/stock/comparison
     * follow-up that can be resolved deterministically, otherwise {@code null}.
     */
    public Outcome tryAnswer(String question, Map<String, String> lastSlots, TenantContext tenant, boolean chinese) {
        if (question == null || reports == null) return null;
        String q = question.trim();
        if (q.isEmpty()) return null;
        String lower = q.toLowerCase(Locale.ROOT);

        boolean pronoun = PRONOUN.matcher(lower).find();
        boolean price = PRICE_WORDS.matcher(lower).find();
        boolean stock = STOCK_WORDS.matcher(lower).find();
        boolean compare = COMPARE_WORDS.matcher(lower).find();
        boolean sales = SALES_WORDS.matcher(lower).find();
        StockThreshold threshold = stockThreshold(q);
        if (threshold != null) {
            if (THRESHOLD_LIST_WORDS.matcher(q).find()) return null;
            return thresholdFollowUp(threshold, pronoun, q, lastSlots, tenant, chinese);
        }
        List<String> ids = numericIds(q);
        if (SET_OR_FILTER_WORDS.matcher(q).find()) return null;
        if (pronoun && METRIC_OR_PERIOD_WORDS.matcher(q).find()) return null;

        // 1) Comparison between two explicit product ids, or between "it" and an id.
        if (ids.size() >= 2 && (compare || price || stock)) {
            return comparison(ids.get(0), null, ids.get(1), lastSlots, tenant, chinese);
        }
        if (pronoun && ids.size() == 1 && (compare || price) && !sales) {
            String[] focus = focus(lastSlots);
            if (focus == null) {
                return clarification(chinese, lastSlots);
            }
            return comparison(focus[0], focus[1], ids.get(0), lastSlots, tenant, chinese);
        }
        // 2) Single explicit product id: price or stock.
        if (!pronoun && ids.size() == 1) {
            if (price && !sales) {
                return single(ids.get(0), null, "product_price_follow_up", lastSlots, tenant, chinese);
            }
            if (stock && !sales) {
                return single(ids.get(0), null, "product_stock_follow_up", lastSlots, tenant, chinese);
            }
            return null;
        }
        // 3) Pronoun referring to the focused product: price or stock.
        if (pronoun && ids.isEmpty() && (price || stock) && !sales) {
            String[] focus = focus(lastSlots);
            if (focus == null) {
                return clarification(chinese, lastSlots);
            }
            String fastPathId = (stock && !price) ? "product_stock_follow_up" : "product_price_follow_up";
            return single(focus[0], focus[1], fastPathId, lastSlots, tenant, chinese);
        }
        return null;
    }

    // ------------------------------------------------------------------ single product stock threshold

    private Outcome thresholdFollowUp(StockThreshold threshold, boolean pronoun, String question,
                                      Map<String, String> lastSlots, TenantContext tenant, boolean chinese) {
        String masked = question.substring(0, threshold.numberStart()) + " " + question.substring(threshold.numberEnd());
        List<String> productIds = numericIds(masked);
        if (productIds.size() > 1) return null;
        if (!productIds.isEmpty()) {
            if (pronoun) return null;
            return stockThresholdAnswer(productIds.getFirst(), null, threshold, lastSlots, tenant, chinese);
        }
        String[] focus = focus(lastSlots);
        if (focus == null) {
            return pronoun ? clarification(chinese, lastSlots) : null;
        }
        return stockThresholdAnswer(focus[0], focus[1], threshold, lastSlots, tenant, chinese);
    }

    private Outcome stockThresholdAnswer(String id, String name, StockThreshold threshold,
                                         Map<String, String> lastSlots, TenantContext tenant, boolean chinese) {
        Resolved resolved = resolve(tenant, id == null ? "" : id, name == null ? "" : name, chinese);
        if (resolved.error() != null) {
            return outcome("product_lookup_failed", resolved.error(), lastSlots, null);
        }
        Product p = resolved.product();
        String answer;
        if (chinese) {
            StringBuilder sb = new StringBuilder();
            sb.append("#").append(p.id()).append("「").append(p.name()).append("」");
            if (p.qty() == null) {
                sb.append("的库存未记录，无法判断是否").append(threshold.operator().zh)
                        .append(" ").append(ThresholdOperator.plain(threshold.value())).append(" 件。\n");
            } else {
                sb.append("当前记录的库存是 ").append(qtyValue(p.qty(), true)).append("，")
                        .append(threshold.operator().zhVerdict(p.qty(), threshold.value())).append("。\n");
            }
            sb.append("数据来源：").append(SOURCE).append("；库存为查询时的记录值，可能不是实时。");
            answer = sb.toString();
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("Product #").append(p.id()).append(" \"").append(p.name()).append("\" ");
            if (p.qty() == null) {
                sb.append("has no recorded on-hand quantity, so I cannot tell whether it is ")
                        .append(threshold.operator().en).append(" ").append(ThresholdOperator.plain(threshold.value()))
                        .append(" units.\n");
            } else {
                sb.append("has ").append(qtyValue(p.qty(), false)).append(" on hand as recorded, which is ")
                        .append(threshold.operator().enVerdict(p.qty(), threshold.value())).append(".\n");
            }
            sb.append("Source: ").append(SOURCE_EN)
                    .append("; on-hand quantities are recorded values and may not be real-time.");
            answer = sb.toString();
        }
        return outcome("product_stock_threshold_follow_up", answer, lastSlots, p);
    }

    private static StockThreshold stockThreshold(String question) {
        Matcher matcher = STOCK_THRESHOLD.matcher(question);
        if (!matcher.find()) return null;
        String opText = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
        int numberGroup = matcher.group(2) != null ? 2 : 4;
        BigDecimal value;
        try {
            value = new BigDecimal(matcher.group(numberGroup));
        } catch (NumberFormatException invalid) {
            return null;
        }
        return new StockThreshold(parseOperator(opText), value, matcher.start(numberGroup), matcher.end(numberGroup));
    }

    private static ThresholdOperator parseOperator(String raw) {
        String op = raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return switch (op) {
            case "低于", "少于", "小于", "不到", "不足", "below", "under", "less than", "fewer than" ->
                    ThresholdOperator.LT;
            case "不超过", "不高于", "不多于", "at most", "no more than" -> ThresholdOperator.LE;
            case "不低于", "不少于", "至少", "at least", "no less than" -> ThresholdOperator.GE;
            default -> ThresholdOperator.GT;
        };
    }

    // ------------------------------------------------------------------ single product

    private Outcome single(String id, String name, String fastPathId, Map<String, String> lastSlots,
                           TenantContext tenant, boolean chinese) {
        Resolved resolved = resolve(tenant, id == null ? "" : id, name == null ? "" : name, chinese);
        if (resolved.error() != null) {
            return outcome("product_lookup_failed", resolved.error(), lastSlots, null);
        }
        Product p = resolved.product();
        boolean isStock = "product_stock_follow_up".equals(fastPathId);
        String answer;
        if (chinese) {
            StringBuilder sb = new StringBuilder();
            sb.append("#").append(p.id()).append("「").append(p.name()).append("」");
            if (isStock) {
                sb.append("当前记录的库存是 ").append(qtyValue(p.qty(), true)).append("。\n");
                sb.append("数据来源：").append(SOURCE).append("；库存为查询时的记录值，可能不是实时。");
            } else {
                sb.append("的售价是 ").append(priceValue(p.price(), true)).append("，当前库存 ").append(qtyValue(p.qty(), true)).append("。\n");
                sb.append("数据来源：").append(SOURCE).append("。");
            }
            answer = sb.toString();
        } else {
            if (isStock) {
                answer = "Product #" + p.id() + " \"" + p.name() + "\" has " + qtyValue(p.qty(), false)
                        + " on hand as recorded.\nSource: " + SOURCE_EN + "; on-hand quantities are recorded values and may not be real-time.";
            } else {
                answer = "Product #" + p.id() + " \"" + p.name() + "\" has a shelf price of " + priceValue(p.price(), false)
                        + ", with " + (p.qty() == null ? "on hand not recorded" : qtyValue(p.qty(), false) + " on hand") + ".\nSource: " + SOURCE_EN + ".";
            }
        }
        return outcome(fastPathId, answer, lastSlots, p);
    }

    // ------------------------------------------------------------------ comparison

    private Outcome comparison(String idA, String nameA, String idB, Map<String, String> lastSlots,
                               TenantContext tenant, boolean chinese) {
        Resolved ra = resolve(tenant, idA == null ? "" : idA, nameA == null ? "" : nameA, chinese);
        if (ra.error() != null) {
            return outcome("product_lookup_failed", ra.error(), lastSlots, null);
        }
        Resolved rb = resolve(tenant, idB == null ? "" : idB, "", chinese);
        if (rb.error() != null) {
            return outcome("product_lookup_failed", rb.error(), lastSlots, ra.product());
        }
        Product a = ra.product();
        Product b = rb.product();
        String answer = chinese ? compareChinese(a, b) : compareEnglish(a, b);
        return outcome("product_price_comparison", answer, lastSlots, a);
    }

    private String compareChinese(Product a, Product b) {
        StringBuilder sb = new StringBuilder();
        sb.append("商品 #").append(a.id()).append("「").append(a.name()).append("」与 #").append(b.id())
                .append("「").append(b.name()).append("」对比如下：\n");
        sb.append("- #").append(a.id()).append(" ").append(a.name()).append("：售价 ").append(priceValue(a.price(), true))
                .append("，当前库存 ").append(qtyValue(a.qty(), true)).append("\n");
        sb.append("- #").append(b.id()).append(" ").append(b.name()).append("：售价 ").append(priceValue(b.price(), true))
                .append("，当前库存 ").append(qtyValue(b.qty(), true)).append("\n");
        sb.append(priceDifference(a, b, true)).append("\n");
        sb.append("数据来源：").append(SOURCE).append("；当前库存为查询时的记录值，可能不是实时。");
        return sb.toString();
    }

    private String compareEnglish(Product a, Product b) {
        StringBuilder sb = new StringBuilder();
        sb.append("Comparison of #").append(a.id()).append(" \"").append(a.name()).append("\" and #").append(b.id())
                .append(" \"").append(b.name()).append("\":\n");
        sb.append("- #").append(a.id()).append(" ").append(a.name()).append(": shelf price ").append(priceValue(a.price(), false))
                .append(", ").append(qtyValue(a.qty(), false)).append(" on hand\n");
        sb.append("- #").append(b.id()).append(" ").append(b.name()).append(": shelf price ").append(priceValue(b.price(), false))
                .append(", ").append(qtyValue(b.qty(), false)).append(" on hand\n");
        sb.append(priceDifference(a, b, false)).append("\n");
        sb.append("Source: ").append(SOURCE_EN).append("; on-hand quantities are recorded values and may not be real-time.");
        return sb.toString();
    }

    private static String priceDifference(Product a, Product b, boolean chinese) {
        if (a.id().equals(b.id())) {
            return chinese ? "这是同一款商品，没有价差。" : "These refer to the same product; there is no price difference.";
        }
        if (a.price() == null || b.price() == null) {
            return chinese ? "有一方未记录售价，无法计算价差。"
                    : "One of the products has no recorded shelf price, so the price difference cannot be calculated.";
        }
        int cmp = a.price().compareTo(b.price());
        if (cmp == 0) {
            return chinese ? "两件商品售价相同（价差 A$0.00）。"
                    : "Both products have the same shelf price (difference A$0.00).";
        }
        BigDecimal diff = a.price().subtract(b.price()).abs().setScale(2, RoundingMode.HALF_UP);
        if (chinese) {
            return "#" + a.id() + " 比 #" + b.id() + (cmp > 0 ? " 贵 " : " 便宜 ") + "A$" + diff.toPlainString() + "。";
        }
        return "#" + a.id() + " is A$" + diff.toPlainString() + (cmp > 0 ? " more expensive than #" : " cheaper than #") + b.id() + ".";
    }

    // ------------------------------------------------------------------ resolution

    /**
     * Focus of the conversation: the product the previous answer pointed at. Prefers
     * the explicit focus slots, then the product slots a report carried, then the
     * stock query name of a stock answer (so "What's its price?" after a stock answer
     * still resolves the product).
     */
    private static String[] focus(Map<String, String> lastSlots) {
        if (lastSlots == null || lastSlots.isEmpty()) return null;
        String id = trim(lastSlots.get("focus_product_id"));
        String name = trim(lastSlots.get("focus_product_name"));
        if (id.isBlank() && name.isBlank()) {
            id = trim(lastSlots.get("product_id"));
            name = trim(lastSlots.get("product_name"));
        }
        if (id.isBlank() && name.isBlank()) {
            String query = trim(lastSlots.get("query"));
            if (!query.isBlank() && !query.matches(".*[\\d\\s].*")) {
                name = query;
            }
        }
        if (id.isBlank() && name.isBlank()) return null;
        return new String[]{id, name};
    }

    private Resolved resolve(TenantContext tenant, String id, String name, boolean chinese) {
        String term = !id.isBlank() ? id : name;
        if (term.isBlank()) {
            return new Resolved(null, chinese ? "你想问哪款商品？请补充商品名称或编号。" : "Which product do you mean? Please add its name or product code.");
        }
        NativeAiReportQueryService.ProductSearchResult result;
        try {
            result = reports.lookupProduct(tenant, term);
        } catch (RuntimeException failure) {
            result = null;
        }
        if (result == null || result.error() != null) {
            return new Resolved(null, chinese
                    ? "暂时无法读取商品目录，请稍后重试或打开商品目录。"
                    : "The product catalogue is unavailable right now. Please try again or open the product catalogue.");
        }
        List<Map<String, Object>> rows = result.rows() == null ? List.of() : result.rows();
        if (rows.isEmpty()) {
            return new Resolved(null, chinese
                    ? "商品目录中没有找到" + (id.isBlank() ? "“" + name + "”" : "商品 #" + id) + "，请核对商品编号或名称。"
                    : "No product in the catalogue matches " + (id.isBlank() ? "\"" + name + "\"" : "\"" + id + "\"") + ". Please check the product code or name.");
        }
        Map<String, Object> chosen = null;
        for (Map<String, Object> row : rows) {
            String rowId = trim(text(row.get("id")));
            String rowName = trim(text(row.get("name")));
            if (!id.isBlank() && rowId.equals(id)) {
                chosen = row;
                break;
            }
            if (id.isBlank() && rowName.equalsIgnoreCase(name)) {
                chosen = row;
                break;
            }
        }
        if (chosen == null && rows.size() == 1) chosen = rows.getFirst();
        if (chosen == null && id.isBlank()) {
            String names = rows.stream().limit(5)
                    .map(row -> "• #" + trim(text(row.get("id"))) + " " + trim(text(row.get("name"))))
                    .reduce((left, right) -> left + "\n" + right).orElse("");
            return new Resolved(null, (chinese
                    ? "“" + name + "”匹配到多个商品：\n" + names + "\n请提供商品编号或更完整的名称。"
                    : "\"" + name + "\" matches several products:\n" + names + "\nPlease give the product code or a fuller name."));
        }
        if (chosen == null) chosen = rows.getFirst();
        return new Resolved(toProduct(chosen), null);
    }

    private static Product toProduct(Map<String, Object> row) {
        return new Product(
                trim(text(row.get("id"))),
                trim(text(row.get("name"))),
                decimal(row.get("list_price")),
                decimal(row.get("quantity")));
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal bd) return bd;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        String text = value.toString().trim();
        if (text.isEmpty()) return null;
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String priceValue(BigDecimal price, boolean chinese) {
        if (price == null) return chinese ? "未记录" : "not recorded";
        return "A$" + price.setScale(2, RoundingMode.HALF_UP).toPlainString() + (chinese ? "（含 GST）" : " (GST inclusive)");
    }

    private static String qtyValue(BigDecimal qty, boolean chinese) {
        if (qty == null) return chinese ? "未记录" : "not recorded";
        String text = qty.stripTrailingZeros().toPlainString();
        return chinese ? text + " 件" : text;
    }

    private Outcome clarification(boolean chinese, Map<String, String> lastSlots) {
        return outcome("product_reference_clarification", chinese
                ? "你想问哪款商品？请提供商品名称或编号（例如 #5084）。"
                : "Which product do you mean? Please give its name or product code (for example #5084).", lastSlots, null);
    }

    private static Outcome outcome(String fastPathId, String answer, Map<String, String> lastSlots, Product focus) {
        Map<String, String> slots = new LinkedHashMap<>();
        if (lastSlots != null) slots.putAll(lastSlots);
        if (focus != null) {
            slots.put("focus_product_id", focus.id());
            slots.put("focus_product_name", focus.name());
        }
        return new Outcome(fastPathId, answer, slots);
    }

    /** Numeric product ids from the question, skipping dates, quantities and ranked limits. */
    static List<String> numericIds(String question) {
        List<String> ids = new ArrayList<>();
        if (question == null) return ids;
        Matcher matcher = NUMBER.matcher(question);
        while (matcher.find()) {
            String id = matcher.group(1);
            int start = matcher.start(1);
            int end = matcher.end(1);
            String after = question.substring(end, Math.min(question.length(), end + 3));
            if (AFTER_UNIT.matcher(after).find()) continue;
            String before = question.substring(Math.max(0, start - 4), start).toLowerCase(Locale.ROOT);
            if (before.matches(".*(?:top|前|第|共|约|超过|大约|近|rank|no\\.|number)\\s*$")) continue;
            if (id.length() == 4 && (id.startsWith("19") || id.startsWith("20")) && after.matches("^[年-].*")) continue;
            if (!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
