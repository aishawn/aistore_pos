package com.orithos.modules.ai.answer;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.agent.ProductEntityQuestion;
import com.orithos.modules.ai.context.UnsupportedQuestionScope;
import com.orithos.modules.ai.forecast.StoreSalesForecastDtos;
import com.orithos.modules.ai.forecast.StoreSalesForecastService;
import com.orithos.modules.ai.forecast.SkuDemandShadowService;
import com.orithos.modules.tax.TaxRate;
import com.orithos.modules.tax.TaxRateMapper;
import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.report.ReportQueryService;
import com.orithos.modules.product.CompetitorPriceObservation;
import com.orithos.modules.product.mapper.CompetitorPriceMapper;
import com.orithos.security.AdminAccess;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Read-only answers that do not execute a report-template SQL.
 *
 * <p>The forecast branch returns the already-existing store outlook with its
 * model, quality, backtest and limitations. The competitor branch returns only
 * observations that pass the existing verified-for-store gate. Neither branch
 * lets the LLM compute, browse for, or invent a number.</p>
 */
@Service
public class DirectAnswerService {
    private static final Logger log = LoggerFactory.getLogger(DirectAnswerService.class);
    private static final Pattern FORECAST_DAYS = Pattern.compile(
            "(?i)(?:未来|接下来|今后|next|coming|over\\s+the\\s+next)\\s*"
                    + "(\\d+|[一二两三四五六七八九十]+)\\s*(?:个)?\\s*(天|日|days?)");
    private static final Pattern FORECAST_WEEK_PHRASE = Pattern.compile(
            "(?i)(?:未来|接下来|今后|next|coming)\\s*(\\d+|[一二两三四五六七八九十]+)?\\s*(?:个)?\\s*(周|星期|礼拜|weeks?)");
    private static final Pattern SKU_FORECAST = Pattern.compile(
            "(?is).*(?:哪个|哪款|哪些|哪一个|某[个款]|单个|单个商品|单品|每个|按商品|分商品|\\bskus?\\b|sku[- ]?level|per[- ]?product|by[- ]?product|which\\s+(?:products?|items?|skus?)|what\\s+(?:products?|items?)|each\\s+(?:product|item)|a\\s+specific\\s+product).*");
    /** The store outlook covers net sales and net units only, never profit, cost or other future outcomes. */
    private static final Pattern NON_SALES_FORECAST = Pattern.compile(
            "(?is).*(?:利润|毛利|毛利率|净利|盈利|成本|费用|margin|profit|earnings|cost|expense).*");
    private static final Pattern COMPETITOR_QUESTION = Pattern.compile(
            "(?is).*(?:竞品|竞争对手|对手|同行|别家|隔壁(?:店|家)?|其他店|其它店).{0,24}(?:价|价格|定价|报价|多少钱|便宜|贵|卖多少).*"
                    + "|.*(?:竞品价|竞品价格|竞品定价|竞品报价|comparison price|competitor(?:'s)?\\s+price|competition\\s+price|rival\\s+price|price\\s+comparison).*"
                    + "|.*\\b(?:dan\\s*murphy(?:'s)?|bws|liquorland|first\\s*choice|vintage\\s*cellars|boozebud|different\\s*drop)\\b.{0,50}(?:price|prices|pricing|charge|how\\s*much|cost|quote).*"
                    + "|.*(?:price|prices|pricing|charge|how\\s*much|quote).{0,50}\\b(?:dan\\s*murphy(?:'s)?|bws|liquorland|first\\s*choice|vintage\\s*cellars|boozebud|different\\s*drop)\\b.*");
    private static final Pattern QUOTED_PRODUCT = Pattern.compile(
            "[\"'“”‘’「」『』]([^\"'“”‘’「」『』]{2,80})[\"'“”‘’「」『』]");
    private static final Pattern ENGLISH_PRODUCT_OF = Pattern.compile(
            "(?is)(?:competitor|competition|rival)\\s+(?:price|pricing|quote)s?\\s+(?:for|of)\\s+(.+?)(?:\\s+(?:at|from|vs|versus)\\b|\\?|$)"
                    + "|(?:price|pricing|charge)\\s+(?:for|of)\\s+(.+?)(?:\\s+(?:at|from)\\b|\\?|$)");
    private static final Pattern ENGLISH_AFTER_SOURCE = Pattern.compile(
            "(?is)(?:what|how\\s*much).{0,70}\\b(?:dan\\s*murphy(?:'s)?|bws|liquorland|first\\s*choice|vintage\\s*cellars|boozebud|different\\s*drop)\\b.{0,20}(?:charge|price|prices|cost)\\s+(?:for|of)\\s+(.+?)(?:\\?|$)");
    private static final Set<String> LEADING_FILLER = Set.of(
            "请问", "帮我", "帮忙", "查一下", "看看", "告诉我", "我想知道", "想知道", "查", "what is", "what's",
            "how much is", "tell me", "show me", "please");
    private static final Pattern FORECAST_READINESS = Pattern.compile(
            "(?is).*(?:sku|单品(?:级)?|商品级|每个商品|按商品|每个\\s*sku|single[- ]?product).{0,18}"
                    + "(?:预测|forecast).{0,24}(?:上线|启用|打开|开放|准备|状态|门禁|回测|通过|为什么|什么时候|能不能|能否|可以|可用|ready|status|gate|enabled|available|why|pass|launch|when).*"
                    + "|.*(?:预测|forecast).{0,16}(?:模型|sku|单品|商品级).{0,24}"
                    + "(?:上线|启用|开放|准备|状态|门禁|回测|ready|status|gate|enabled|launch).*"
                    + "|.*(?:什么时候|何时|why|为什么|when|是否|能否|能不能).{0,16}(?:开放|启用|上线|推出|支持|可用|ready).{0,12}(?:sku|单品(?:级)?|商品级).{0,8}(?:预测|forecast).*"
    );
    private static final Pattern TAX_RATE_QUESTION = Pattern.compile(
            "(?is).*(?:gst|消费税).{0,8}(?:税率|百分|rate|percentage).*"
                    + "|.*(?:税率|tax\\s+rate|tax\\s+percentage).{0,20}(?:多少|是什么|怎么算|what|how\\s+much|percent).*"
                    + "|.*(?:what(?:'s|\\s+is)|whats).{0,16}(?:the\\s+)?(?:gst|tax)\\s*(?:rate|percentage).*"
    );
    private static final Pattern PURCHASE_ORDER_COUNT = Pattern.compile(
            "(?is).*(?:有多少|几|多少条|几条|多少个|一共|总共|目前|现在|当前|count|how\\s+many).{0,24}"
                    + "(?:订购单|采购单|采购订单|purchase\\s+orders?|(?<![a-z0-9])p[.]?o[.]?s?(?![a-z0-9])).*"
                    + "|.*(?:订购单|采购单|采购订单|purchase\\s+orders?).{0,24}"
                    + "(?:有多少|几|多少条|几条|多少个|一共|总共|count|how\\s+many).*");
    private static final String PURCHASE_ORDER_WORDS =
            "采购单|采购订单|订购单|采购\\s*order|purchase\\s+orders?|(?<![a-z0-9])p[.]?o[.]?s?(?![a-z0-9])";
    private static final String RECENT_WORDS =
            "最近|近期|近来|上一次|上次|刚才|刚刚|今天|今日|昨天|昨日|本周|这周|本月|这个月"
                    + "|latest|recent|recently|lately|today|yesterday|this\\s+week|this\\s+month";
    private static final Pattern RECENT_PURCHASE_ORDERS = Pattern.compile(
            "(?is).*(?:" + RECENT_WORDS + ").{0,40}(?:" + PURCHASE_ORDER_WORDS + ").*"
                    + "|.*(?:" + PURCHASE_ORDER_WORDS + ").{0,40}(?:" + RECENT_WORDS + ").*"
                    + "|.*(?:下过|下了|有下|place|placed|create|created|raise|raised|made|make|open|opened)"
                    + ".{0,16}(?:" + PURCHASE_ORDER_WORDS + ").*");
    private static final Pattern RECENT_PURCHASED_PRODUCTS = Pattern.compile(
            "(?is).*(?:" + RECENT_WORDS + ").{0,24}"
                    + "(?:采购|进货|进了?|购入|买了?|订购|purchase|bought|buy|ordered|order).{0,40}"
                    + "(?:什么|哪些|啥|哪几|哪些货|哪些商品|什么商品|什么产品|哪些产品|商品|产品|货|记录|明细|清单|列表"
                    + "|items?|products?|skus?|what|which).*"
                    + "|.*(?:what|which|did|have).{0,40}(?:purchase|bought|buy|ordered|order)"
                    + ".{0,40}(?:recently|lately|recent|today|yesterday|this\\s+week|this\\s+month).*");

    private final StoreSalesForecastService forecasts;
    private final NativeAiReportQueryService reports;
    private final CompetitorPriceMapper competitorPrices;
    private final CapabilityDirectoryService capabilityDirectory;
    private final SkuDemandShadowService skuShadow;
    private final TaxRateMapper taxRates;

    public DirectAnswerService(StoreSalesForecastService forecasts, NativeAiReportQueryService reports,
                               CompetitorPriceMapper competitorPrices, CapabilityDirectoryService capabilityDirectory,
                               SkuDemandShadowService skuShadow, TaxRateMapper taxRates) {
        this.forecasts = forecasts;
        this.reports = reports;
        this.competitorPrices = competitorPrices;
        this.capabilityDirectory = capabilityDirectory;
        this.skuShadow = skuShadow;
        this.taxRates = taxRates;
    }

    public record Answer(
            String intent,
            String answer,
            String fastPathId,
            String dataAsOf,
            String dataSource,
            String periodFrom,
            String periodTo,
            String timeZone,
            String dataStatus,
            Map<String, String> slots
    ) {
        public Answer(String intent, String answer, String fastPathId, String dataAsOf, String dataSource,
                      String periodFrom, String periodTo, String timeZone, String dataStatus) {
            this(intent, answer, fastPathId, dataAsOf, dataSource, periodFrom, periodTo, timeZone, dataStatus,
                    Map.of());
        }
    }

    public Optional<Answer> tryAnswer(String question, TenantContext tenant) {
        if (question == null || question.isBlank() || tenant == null) return Optional.empty();
        boolean chinese = containsChinese(question);
        if (CapabilityDirectoryService.matches(question)) {
            return Optional.of(new Answer("qa", capabilityDirectory.answer(question, tenant),
                    "capability_directory", null, "capability_registry", null, null, null, "available"));
        }
        Optional<SystemKnowledge.Answer> knowledge = SystemKnowledge.answer(question);
        if (knowledge.isPresent()) {
            SystemKnowledge.Answer k = knowledge.get();
            return Optional.of(new Answer("qa", k.answer(), "system_knowledge_" + k.topicId(),
                    null, "system_knowledge", null, null, null, "available"));
        }
        if (FORECAST_READINESS.matcher(question).matches()) {
            return Optional.of(forecastReadiness(tenant, chinese));
        }
        if (TAX_RATE_QUESTION.matcher(question).matches()) {
            return Optional.of(taxRateAnswer(tenant, chinese));
        }
        if (!NON_SALES_FORECAST.matcher(question).find()
                && (UnsupportedQuestionScope.classify(question) == UnsupportedQuestionScope.Kind.FORECAST
                || looksLikeForecastRequest(question))) {
            return Optional.of(forecastAnswer(question, tenant, chinese));
        }
        if (COMPETITOR_QUESTION.matcher(question).matches() || looksLikeCompetitorRequest(question)) {
            return Optional.of(competitorAnswer(question, tenant, chinese));
        }
        if (looksLikePurchaseOrderCount(question)) {
            return Optional.of(purchaseOrderCountAnswer(tenant, chinese));
        }
        if (looksLikeRecentPurchaseOrders(question)) {
            return Optional.of(recentPurchaseOrdersAnswer(question, tenant, chinese));
        }
        if (looksLikeRecentPurchasedProducts(question)) {
            return Optional.of(recentPurchasedProductsAnswer(question, tenant, chinese));
        }
        String identityTerm = ProductEntityQuestion.singleIdentityTerm(question);
        if (identityTerm != null) {
            return Optional.of(productIdentityAnswer(identityTerm, tenant, chinese));
        }
        return Optional.empty();
    }

    /**
     * Answers "what is product X" from the store's verified catalogue row
     * (id, name, category, status, shelf price, on-hand, barcode) instead of
     * letting the free-form model describe a product it cannot see. Read-only.
     */
    private Answer productIdentityAnswer(String term, TenantContext tenant, boolean chinese) {
        NativeAiReportQueryService.ProductSearchResult result;
        try {
            result = reports.lookupProduct(tenant, term);
        } catch (RuntimeException failure) {
            result = null;
        }
        if (result == null || result.error() != null) {
            return new Answer("qa",
                    chinese ? "暂时无法读取商品目录，请稍后重试或打开商品目录。"
                            : "The product catalogue is unavailable right now. Please try again or open the product catalogue.",
                    "product_identity", null, "orithos_native_catalogue", null, null, null, "unavailable");
        }
        List<Map<String, Object>> rows = result.rows() == null ? List.of() : result.rows();
        if (rows.isEmpty()) {
            return new Answer("qa",
                    chinese ? "商品目录中没有找到与“" + term + "”匹配的商品，请核对商品编号或名称。"
                            : "No product in the catalogue matches \"" + term + "\". Please check the product code or name.",
                    "product_identity", null, "orithos_native_catalogue", null, null, null, "not_found");
        }
        Map<String, Object> row = pickIdentityRow(rows, term);
        if (row == null) {
            String names = rows.stream().limit(5)
                    .map(r -> "• #" + text(r.get("id")) + " " + text(r.get("name")))
                    .collect(Collectors.joining("\n"));
            return new Answer("qa",
                    chinese ? "“" + term + "”匹配到多个商品：\n" + names + "\n请提供更完整的商品名称或商品编号。"
                            : "\"" + term + "\" matches several products:\n" + names + "\nPlease give the full product name or code.",
                    "product_identity", null, "orithos_native_catalogue", null, null, null, "needs_clarification");
        }
        String id = text(row.get("id"));
        String name = text(row.get("name"));
        String category = text(row.get("category_name"));
        String status = productStatusLabel(text(row.get("status")), chinese);
        String price = priceText(row.get("list_price"));
        String stock = quantityText(row.get("quantity"));
        String barcode = text(row.get("barcode"));
        StringBuilder answer = new StringBuilder();
        if (chinese) {
            answer.append("商品 #").append(id).append(" 是「").append(name).append("」");
            if (!category.isBlank()) answer.append("，属于「").append(category).append("」类");
            answer.append("。\n- 状态：").append(status);
            if (price != null) answer.append("\n- 售价：A$").append(price);
            answer.append("\n- 当前库存：").append(stock).append(" 件");
            if (!barcode.isBlank()) answer.append("\n- 条码：").append(barcode);
        } else {
            answer.append("Product #").append(id).append(" is \"").append(name).append("\"");
            if (!category.isBlank()) answer.append(", category ").append(category);
            answer.append(".\n- Status: ").append(status);
            if (price != null) answer.append("\n- Shelf price: A$").append(price);
            answer.append("\n- On hand: ").append(stock);
            if (!barcode.isBlank()) answer.append("\n- Barcode: ").append(barcode);
        }
        return new Answer("qa", answer.toString(), "product_identity", null,
                "orithos_native_catalogue", null, null, null, "available",
                Map.of("focus_product_id", id, "focus_product_name", name));
    }

    /** Prefers an exact id / barcode / name match; returns null when the term is ambiguous. */
    private static Map<String, Object> pickIdentityRow(List<Map<String, Object>> rows, String term) {
        if (rows.size() == 1) return rows.getFirst();
        String normalized = term.trim().replaceAll("\\s+", " ");
        if (normalized.matches("\\d{1,18}")) {
            for (Map<String, Object> row : rows) {
                if (normalized.equals(text(row.get("id")))) return row;
            }
        }
        for (Map<String, Object> row : rows) {
            if (!text(row.get("barcode")).isBlank() && normalized.equals(text(row.get("barcode")))) return row;
        }
        for (Map<String, Object> row : rows) {
            if (normalized.equalsIgnoreCase(text(row.get("name")).replaceAll("\\s+", " "))) return row;
        }
        return null;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static String priceText(Object value) {
        if (value == null) return null;
        try {
            if (value instanceof BigDecimal decimal) return money(decimal);
            if (value instanceof Number number) return money(number.doubleValue());
            String raw = value.toString().trim();
            return raw.isEmpty() ? null : money(new BigDecimal(raw));
        } catch (RuntimeException failure) {
            return null;
        }
    }

    public static boolean looksLikePurchaseOrderCount(String question) {
        return question != null && !question.isBlank() && PURCHASE_ORDER_COUNT.matcher(question).matches();
    }

    public static boolean looksLikeRecentPurchaseOrders(String question) {
        return question != null && !question.isBlank() && RECENT_PURCHASE_ORDERS.matcher(question).matches();
    }

    public static boolean looksLikeRecentPurchasedProducts(String question) {
        return question != null && !question.isBlank() && RECENT_PURCHASED_PRODUCTS.matcher(question).matches();
    }

    private Answer purchaseOrderCountAnswer(TenantContext tenant, boolean chinese) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        if (outletId == null) {
            return new Answer("qa",
                    chinese ? "请先选择门店后再查询采购单数量。" : "Select a store before I can count purchase orders.",
                    "purchase_order_count", null, null, null, null, null, "needs_clarification");
        }
        ReportQueryService.PurchaseOrderCounts counts;
        try {
            counts = reports.purchaseOrderCounts(tenant.vendorId(), outletId);
        } catch (RuntimeException ex) {
            log.warn("AI purchase order count failed outlet={} type={} message={}",
                    outletId, ex.getClass().getSimpleName(), ex.getMessage());
            return new Answer("qa",
                    chinese ? "暂时无法读取采购单数量，请稍后重试。" : "Purchase order counts are unavailable right now. Please try again shortly.",
                    "purchase_order_count", null, null, null, null, null, "unavailable");
        }
        long total = counts.total();
        long outstanding = counts.outstanding();
        String text = chinese
                ? "当前门店共有 **" + total + "** 条采购订购单，其中 **" + outstanding + "** 条仍在进行中（尚未收货完成且未取消）。如需逐笔查看，可点击下方打开采购单列表。"
                : "This store has **" + total + "** purchase order(s); **" + outstanding + "** are still in progress (not fully received and not cancelled). Tap below to open the list in Orithos if you want details.";
        return new Answer("qa", text, "purchase_order_count",
                Instant.now().toString(), "orithos_native_ledger", null, null, null, "available");
    }

    /** The business-day window backing a "recent" purchase question: {from, to} inclusive. */
    private static LocalDate[] purchaseWindow(String question, LocalDate today) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("今天") || q.contains("今日") || q.contains("today")) return new LocalDate[]{today, today};
        if (q.contains("昨天") || q.contains("昨日") || q.contains("yesterday")) {
            LocalDate day = today.minusDays(1);
            return new LocalDate[]{day, day};
        }
        if (q.contains("本周") || q.contains("这周") || q.contains("this week")) {
            return new LocalDate[]{today.with(DayOfWeek.MONDAY), today};
        }
        if (q.contains("本月") || q.contains("这个月") || q.contains("this month")) {
            return new LocalDate[]{today.withDayOfMonth(1), today};
        }
        return new LocalDate[]{today.minusDays(29), today};
    }

    private static String windowLabel(LocalDate from, LocalDate to, boolean chinese) {
        if (from.equals(to)) return chinese ? from + " 当天" : from.toString();
        return chinese ? from + " 至 " + to : from + " to " + to;
    }

    private static String orderStatusLabel(String status, boolean chinese) {
        if (status == null) return chinese ? "状态未知" : "unknown";
        return switch (status) {
            case "RECEIVED" -> chinese ? "已收货" : "received";
            case "PARTIALLY_RECEIVED" -> chinese ? "部分收货" : "partially received";
            case "SENT" -> chinese ? "已发送" : "sent";
            case "OPEN" -> chinese ? "待处理/未发送" : "open";
            case "CANCELLED" -> chinese ? "已取消" : "cancelled";
            default -> status;
        };
    }

    private static String productStatusLabel(String status, boolean chinese) {
        if (status == null) return chinese ? "状态未知" : "unknown";
        return switch (status) {
            case "ACTIVE" -> chinese ? "在售" : "active";
            case "INACTIVE" -> chinese ? "停用" : "inactive";
            case "NOT_IN_CATALOGUE" -> chinese ? "不在商品目录" : "not in catalogue";
            default -> status;
        };
    }

    private static String quantityText(Object value) {
        if (value instanceof BigDecimal decimal) return decimal.stripTrailingZeros().toPlainString();
        if (value instanceof Number number) {
            return new BigDecimal(number.toString()).stripTrailingZeros().toPlainString();
        }
        return value == null ? "0" : value.toString();
    }

    private Answer recentPurchaseOrdersAnswer(String question, TenantContext tenant, boolean chinese) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        if (outletId == null) {
            return new Answer("qa",
                    chinese ? "请先选择门店后再查询采购单。" : "Select a store before I can check purchase orders.",
                    "recent_purchase_orders", null, null, null, null, null, "needs_clarification");
        }
        LocalDate today = LocalDate.now(reports.businessTimezone(tenant));
        LocalDate[] window = purchaseWindow(question, today);
        LocalDate from = window[0];
        LocalDate to = window[1];
        String zone = reports.businessTimezone(tenant).getId();
        NativeAiReportQueryService.RecentPurchaseOrders recent;
        ReportQueryService.PurchaseOrderCounts counts;
        try {
            recent = reports.recentPurchaseOrders(tenant, from, to);
            counts = recent.error() == null ? reports.purchaseOrderCounts(tenant.vendorId(), outletId) : null;
        } catch (RuntimeException ex) {
            recent = null;
            counts = null;
            log.warn("AI recent purchase orders failed outlet={} from={} to={} type={} message={}",
                    outletId, from, to, ex.getClass().getSimpleName(), ex.getMessage());
        }
        if (recent == null || recent.error() != null || counts == null) {
            return new Answer("qa",
                    chinese ? "暂时无法读取采购单记录，请稍后重试。" : "Purchase order records are unavailable right now. Please try again shortly.",
                    "recent_purchase_orders", null, null, from.toString(), to.toString(), zone, "unavailable");
        }
        String label = windowLabel(from, to, chinese);
        StringBuilder text = new StringBuilder();
        if (recent.orderCount() == 0) {
            text.append(chinese
                    ? "最近没有新的采购单：" + label + "内没有采购单。"
                    : "No new purchase orders: there are no purchase orders in " + label + ".");
        } else {
            Map<String, Object> latest = recent.rows().isEmpty() ? Map.of() : recent.rows().get(0);
            long cancelled = recent.cancelledOrderCount();
            text.append(chinese
                    ? "有采购单：" + label + "内共 **" + recent.orderCount() + "** 条采购单"
                    + (cancelled > 0 ? "（其中 **" + cancelled + "** 条已取消、**" + (recent.orderCount() - cancelled) + "** 条未取消）" : "")
                    + "，最近一条下单日期是 " + latest.get("order_date") + "。"
                    : "Yes — **" + recent.orderCount() + "** purchase orders in " + label
                    + (cancelled > 0 ? " (**" + cancelled + "** cancelled, **" + (recent.orderCount() - cancelled) + "** not cancelled)" : "")
                    + "; the latest order date is " + latest.get("order_date") + ".");
            text.append(chinese ? "\n\n最近几笔：" : "\n\nLatest:");
            for (Map<String, Object> row : recent.rows()) {
                String supplier = row.get("supplier_name") == null || row.get("supplier_name").toString().isBlank()
                        ? "" : " · " + row.get("supplier_name");
                text.append("\n- #").append(row.get("id")).append(" · ").append(row.get("order_date"))
                        .append(supplier).append(" · ")
                        .append(orderStatusLabel(row.get("status") == null ? null : row.get("status").toString(), chinese));
            }
        }
        text.append(chinese
                ? "\n\n门店累计 **" + counts.total() + "** 条采购单，其中 **" + counts.outstanding() + "** 条仍在进行中（尚未收货完成且未取消）。如需逐笔查看，可打开采购单列表。"
                : "\n\nStore total: **" + counts.total() + "** purchase orders, **" + counts.outstanding() + "** still in progress (not fully received and not cancelled). Open the purchase order list for line-by-line details.");
        return new Answer("qa", text.toString(), "recent_purchase_orders",
                Instant.now().toString(), "orithos_native_ledger", from.toString(), to.toString(), zone, "available");
    }

    private Answer recentPurchasedProductsAnswer(String question, TenantContext tenant, boolean chinese) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        if (outletId == null) {
            return new Answer("qa",
                    chinese ? "请先选择门店后再查询采购记录。" : "Select a store before I can check purchase history.",
                    "recent_purchased_products", null, null, null, null, null, "needs_clarification");
        }
        LocalDate today = LocalDate.now(reports.businessTimezone(tenant));
        LocalDate[] window = purchaseWindow(question, today);
        LocalDate from = window[0];
        LocalDate to = window[1];
        String zone = reports.businessTimezone(tenant).getId();
        NativeAiReportQueryService.RecentPurchasedProducts recent;
        try {
            recent = reports.recentPurchasedProducts(tenant, from, to);
        } catch (RuntimeException ex) {
            recent = null;
            log.warn("AI recent purchased products failed outlet={} from={} to={} type={} message={}",
                    outletId, from, to, ex.getClass().getSimpleName(), ex.getMessage());
        }
        if (recent == null || recent.error() != null) {
            return new Answer("qa",
                    chinese ? "暂时无法读取采购记录，请稍后重试。" : "Purchase history is unavailable right now. Please try again shortly.",
                    "recent_purchased_products", null, null, from.toString(), to.toString(), zone, "unavailable");
        }
        String label = windowLabel(from, to, chinese);
        StringBuilder text = new StringBuilder();
        if (recent.productCount() == 0) {
            text.append(chinese
                    ? label + "内没有采购记录（不含已取消的采购单）。"
                    : "No purchases in " + label + " (excluding cancelled purchase orders).");
        } else {
            text.append(chinese
                    ? label + "内共 **" + recent.orderCount() + "** 条采购单，涉及 **" + recent.productCount() + "** 种商品。最近采购的商品及当前状态："
                    : "**" + recent.orderCount() + "** purchase orders in " + label + " covered **" + recent.productCount() + "** product(s). Recently purchased products and their current status:");
            for (Map<String, Object> row : recent.rows()) {
                String status = row.get("order_statuses") == null ? "" : row.get("order_statuses").toString();
                String orderStatus = java.util.Arrays.stream(status.split(","))
                        .filter(s -> !s.isBlank())
                        .map(s -> orderStatusLabel(s.trim(), chinese))
                        .distinct()
                        .reduce((a, b) -> a + "/" + b).orElse(chinese ? "状态未知" : "unknown");
                text.append(chinese
                        ? "\n- " + row.get("name") + "（#" + row.get("product_id") + "）· 商品状态：" + productStatusLabel(row.get("status") == null ? null : row.get("status").toString(), true)
                        + " · 最近采购：" + row.get("last_order_date") + "（" + orderStatus + "）· 在手数量：" + quantityText(row.get("quantity_on_hand"))
                        : "\n- " + row.get("name") + " (#" + row.get("product_id") + ") · product status: " + productStatusLabel(row.get("status") == null ? null : row.get("status").toString(), false)
                        + " · last purchased: " + row.get("last_order_date") + " (" + orderStatus + ") · on hand: " + quantityText(row.get("quantity_on_hand")));
            }
            text.append(chinese
                    ? "\n\n以上按最近采购日期列出前 " + recent.rows().size() + " 种商品。"
                    : "\n\nTop " + recent.rows().size() + " product(s) by most recent purchase date.");
        }
        return new Answer("qa", text.toString(), "recent_purchased_products",
                Instant.now().toString(), "orithos_native_ledger", from.toString(), to.toString(), zone, "available");
    }

    private static boolean looksLikeForecastRequest(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        return (q.contains("预测") || q.contains("预计") || q.contains("预估") || q.contains("forecast"))
                && (q.contains("销量") || q.contains("销售") || q.contains("营业额") || q.contains("sales")
                || q.contains("revenue") || q.contains("units") || q.contains("卖多少"));
    }

    private static boolean looksLikeCompetitorRequest(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        return (q.contains("竞品") || q.contains("竞争对手") || q.contains("对手") || q.contains("同行")
                || q.contains("competitor") || q.contains("rival"))
                && (q.contains("价") || q.contains("price") || q.contains("pricing")
                || q.contains("charge") || q.contains("quote"));
    }

    private Answer forecastAnswer(String question, TenantContext tenant, boolean chinese) {
        if (SKU_FORECAST.matcher(question).matches()) return forecastUnavailable(tenant, chinese, true, null, null);
        ForecastRequest request = forecastRequest(question);
        if (request == null) {
            return new Answer("qa",
                    chinese
                            ? "可以预测门店级的未来净销售额和净销量；请说明时间范围，例如“明天销量预测”或“未来 7 天销售预测”。目前门店预测支持 1–28 天。"
                            : "I can forecast store-level net sales and net units. Tell me the horizon, for example \"tomorrow's sales forecast\" or \"next 7 days\". The store outlook supports 1–28 days.",
                    "forecast_clarification", null, null, null, null, null, "needs_clarification");
        }
        try {
            StoreSalesForecastDtos.Response response = forecasts.forecast(tenant, request.horizonDays());
            if (!"VALID".equalsIgnoreCase(response.status()) || response.forecast() == null || response.forecast().isEmpty()) {
                return forecastUnavailable(tenant, chinese, false, response, null);
            }
            StoreSalesForecastDtos.ForecastDay selectedDay = null;
            if (request.targetOffset() != null) {
                LocalDate today = response.today() == null ? null : response.today().date();
                if (today == null) return forecastUnavailable(tenant, chinese, false, response, null);
                LocalDate target = today.plusDays(request.targetOffset());
                selectedDay = response.forecast().stream().filter(day -> target.equals(day.date()))
                        .findFirst().orElse(null);
                if (selectedDay == null) return forecastUnavailable(tenant, chinese, false, response, null);
            }
            String scopeFrom = selectedDay == null ? response.forecastStartDate().toString() : selectedDay.date().toString();
            String scopeTo = selectedDay == null ? response.forecastEndDate().toString() : selectedDay.date().toString();
            return new Answer(DirectAnswerCapabilities.STORE_FORECAST,
                    formatStoreForecast(response, request.horizonDays(), selectedDay, chinese),
                    "forecast_store_sales", response.generatedAt() == null ? null : response.generatedAt().toString(),
                    "store_sales_forecast", scopeFrom, scopeTo,
                    response.timezone(), "available");
        } catch (RuntimeException failure) {
            return new Answer(DirectAnswerCapabilities.STORE_FORECAST,
                    chinese
                            ? "门店销售预测暂时不可用；我没有用历史销量或其他数字替代预测。"
                            : "The store sales forecast is temporarily unavailable; I have not substituted historical sales or another metric.",
                    "forecast_store_unavailable", null, "store_sales_forecast", null, null, null, "unavailable");
        }
    }

    private Answer forecastUnavailable(TenantContext tenant, boolean chinese, boolean skuRequested,
                                       StoreSalesForecastDtos.Response response, String ignored) {
        String message;
        if (skuRequested) {
            message = chinese
                    ? "目前聊天只支持门店级的净销售额/净销量预测；SKU 级预测还没有通过生产门禁，不能用门店预测按占比推算某个商品。可以问门店明天或未来几天的预测，或到 Reports → Sales forecast 查看门店展望。"
                    : "Chat currently supports only the store-level net sales and net units outlook. SKU-level forecasts have not passed the production gate, and I will not apportion the store forecast to a product. Ask for a store forecast or open Reports → Sales forecast.";
        } else if (response != null && "INSUFFICIENT_HISTORY".equalsIgnoreCase(response.status())) {
            message = chinese
                    ? "可用于门店预测的完整营业日历史只有 " + response.historyDaysUsed()
                        + " 天，不足以给出可靠的门店预测；我不会用今天的销售或简单外推冒充预测。"
                    : "There are only " + response.historyDaysUsed()
                        + " completed store days available, not enough for a reliable forecast; I will not present today's sales or a simple extrapolation as a forecast.";
        } else {
            message = chinese
                    ? "门店销售预测暂时不可用；我没有用历史销量或其他数字替代预测。"
                    : "The store sales forecast is temporarily unavailable; I have not substituted historical sales or another metric.";
        }
        return new Answer(DirectAnswerCapabilities.STORE_FORECAST, message,
                skuRequested ? "forecast_sku_unavailable" : "forecast_store_unavailable",
                null, "store_sales_forecast", null, null, null, "unavailable");
    }

    private Answer forecastReadiness(TenantContext tenant, boolean chinese) {
        if (!tenant.canQueryReport()) {
            return new Answer("qa", chinese ? "当前账号没有查询报表的权限。"
                            : "This account does not have report-query permission.",
                    "forecast_readiness", null, "sku_shadow_evaluation", null, null, null, "denied");
        }
        boolean admin = tenant.authorities() != null && tenant.authorities().contains("ROLE_ADMIN");
        if (!admin) {
            return new Answer("forecast_readiness", chinese
                    ? "SKU 级预测还没有通过生产门禁，所以当前不提供。只有管理员能查看影子回测状态。可以先问门店级预测或查看已有销量报表。"
                    : "SKU-level forecasting has not passed the production gate, so it is not offered. Only administrators can inspect the shadow evaluation. Use the store-level forecast or recorded sales reports for now.",
                    "forecast_readiness", null, "sku_shadow_evaluation", null, null, null, "available");
        }
        try {
            SkuDemandShadowService.Report report = skuShadow.report(tenant, 200);
            long outletId = tenant.requireOutletId();
            List<SkuDemandShadowService.RunScore> runs = report.runs().stream()
                    .filter(run -> run.outletId() == outletId).toList();
            long scored = runs.stream().filter(SkuDemandShadowService.RunScore::scored).count();
            long pending = runs.stream().filter(run -> "PENDING_ACTUAL".equals(run.status())).count();
            List<String> parts = new ArrayList<>();
            parts.add(chinese
                    ? "门店级预测可用；SKU 级预测尚未开放。管理员影子模型 " + report.model() + " / " + report.modelVersion()
                        + " 在本门店最近 " + runs.size() + " 次运行中，已评分 " + scored + " 个、待实际值 " + pending + " 个。"
                    : "The store-level forecast is available; SKU-level forecasting is not yet released. Administrator shadow model "
                        + report.model() + " / " + report.modelVersion() + " has " + runs.size() + " recent run(s) for this store: "
                        + scored + " scored and " + pending + " pending actuals.");
            if (scored == 0) {
                LocalDate earliestWindowEnd = runs.stream()
                        .filter(run -> "PENDING_ACTUAL".equals(run.status()))
                        .map(run -> run.originDate().plusDays(run.horizonDays()))
                        .min(LocalDate::compareTo).orElse(null);
                parts.add(chinese
                        ? "没有已评分运行，因此目前没有可报告的基线/候选 WAPE 或 Bias，不能证明候选优于基线；生产门禁未通过。"
                            + (earliestWindowEnd == null ? "" : "最早一批影子窗口到 " + earliestWindowEnd + " 结束，仍需等待实际销量回评。")
                            + "等待期间聊天不会提供 SKU 数字，也不会把影子预测写入补货。"
                        : "There are no scored runs yet, so there is no baseline/candidate WAPE or Bias evidence that the candidate beats the baseline; the production gate has not passed. "
                            + (earliestWindowEnd == null ? "" : "The earliest shadow window ends on " + earliestWindowEnd + ", after actual sales can be scored. ")
                            + "No SKU number is shown in chat while waiting, and shadow forecasts are not written into replenishment.");
            } else {
                parts.add(chinese
                        ? "已出现的影子分数只用于管理员评估，不代表聊天可以给出 SKU 预测；仍需按约定阈值、分层回测与漂移监控审核，聊天不使用影子数字。"
                        : "Observed shadow scores are for administrator evaluation only and do not enable SKU numbers in chat; agreed thresholds, stratified backtests and drift monitoring are still required.");
            }
            for (SkuDemandShadowService.Summary summary : report.summaries()) {
                if (summary.outletId() != outletId || summary.scoredRuns() == 0 || summary.baselineWape() == null
                        || summary.candidateWape() == null) continue;
                parts.add(chinese
                        ? summary.horizonDays() + " 天影子回测（" + summary.scoredRuns() + " 个已评分运行）：基线 WAPE "
                            + percent(summary.baselineWape()) + "，候选 " + percent(summary.candidateWape())
                            + "；基线 Bias " + percent(summary.baselineBias()) + "，候选 " + percent(summary.candidateBias()) + "。"
                        : summary.horizonDays() + "-day shadow backtest (" + summary.scoredRuns() + " scored runs): baseline WAPE "
                            + percent(summary.baselineWape()) + ", candidate " + percent(summary.candidateWape())
                            + "; baseline Bias " + percent(summary.baselineBias()) + ", candidate " + percent(summary.candidateBias()) + ".");
            }
            return new Answer("forecast_readiness", String.join(chinese ? "" : " ", parts),
                    "forecast_readiness", null, "sku_shadow_evaluation", null, null, null, "available");
        } catch (RuntimeException failure) {
            return new Answer("forecast_readiness", chinese
                            ? "SKU 预测仍未开放；管理员影子评估状态暂时读取失败，不能用其他指标代替门禁结果。"
                            : "SKU forecasting remains unavailable; the administrator shadow status could not be read, and no other metric substitutes for the gate.",
                    "forecast_readiness", null, "sku_shadow_evaluation", null, null, null, "available");
        }
    }

    private Answer taxRateAnswer(TenantContext tenant, boolean chinese) {
        if (!tenant.canQueryReport()) {
            return new Answer("qa", chinese ? "当前账号没有查询报表的权限。"
                            : "This account does not have report-query permission.",
                    "tax_rate_denied", null, "tax_rate_config", null, null, null, "denied");
        }
        List<TaxRate> rates = taxRates.findAllActiveAsc(tenant.requireOutletId());
        if (rates == null) rates = List.of();
        TaxRate defaultRate = rates.stream().filter(rate -> Boolean.TRUE.equals(rate.getIsDefault())).findFirst().orElse(null);
        TaxRate gstNamed = rates.stream().filter(rate -> "gst".equalsIgnoreCase(rate.getName() == null ? "" : rate.getName().trim()))
                .findFirst().orElse(null);
        TaxRate primary = defaultRate != null ? defaultRate : gstNamed != null ? gstNamed : rates.size() == 1 ? rates.get(0) : null;
        if (primary == null || primary.getAmount() == null) {
            return new Answer("qa", chinese
                            ? "当前门店没有可确认的默认 GST 税率配置。请在 Tax rates 中核对默认税率；我不会假设税率为 10%。"
                            : "No confirmable default GST tax rate is configured for this store. Check the default in Tax rates; I will not assume 10%.",
                    "unavailable_tax_rate_config", null, "tax_rate_config", null, null, null, "unavailable");
        }
        String rateText = primary.getAmount().stripTrailingZeros().toPlainString();
        StringBuilder answer = new StringBuilder(chinese
                ? "当前门店的默认税率是「" + primary.getName() + "」：" + rateText
                    + "%（税率配置值；Tax rates 的 is_default）。默认税率仅用于未单独指定其他税率的常规商品/换算；个别商品可能使用各自的 tax_rate_id。"
                : "The store's default tax rate is \"" + primary.getName() + "\": " + rateText
                    + "% (the Tax rates configuration value; is_default). It applies to ordinary products without a separate rate; individual products may carry their own tax_rate_id.");
        answer.append(chinese
                ? "\n按这个默认税率，含税价中的税额 = 含税价 × " + rateText + " ÷ (100 + " + rateText + ")，不含税销售额 = 含税价 − 税额。"
                : "\nAt this default rate, tax embedded in a tax-inclusive price = price × " + rateText + " ÷ (100 + " + rateText + "), and ex-tax sales = price − tax.");
        List<TaxRate> others = rates.stream().filter(rate -> rate != primary).toList();
        if (!others.isEmpty()) {
            answer.append(chinese ? "\n当前还启用了 " + others.size() + " 个非默认税率：" : "\nThere are also " + others.size() + " non-default active tax rate(s):");
            int shown = 0;
            for (TaxRate other : others) {
                if (shown++ >= 12) break;
                answer.append(chinese
                        ? "\n- " + other.getName() + "：" + (other.getAmount() == null ? "金额未提供" : other.getAmount().stripTrailingZeros().toPlainString() + "%")
                        : "\n- " + other.getName() + ": " + (other.getAmount() == null ? "amount unavailable" : other.getAmount().stripTrailingZeros().toPlainString() + "%"));
            }
            if (others.size() > 12) answer.append(chinese
                    ? "\n另有 " + (others.size() - 12) + " 个税率未列出。"
                    : "\n" + (others.size() - 12) + " more rate(s) are not listed.");
            answer.append(chinese
                    ? "\n这些非默认税率不等于当前销售都适用；逐项税额请以商品税率设置为准。这不是税务或会计建议。"
                    : "\nThose non-default rates are not assumed to apply to all sales; check product tax mapping for individual lines. This is not tax or accounting advice.");
        }
        answer.append(chinese
                ? "\n数据来源：Orithos Tax rates 当前启用配置。"
                : "\nSource: active Orithos Tax rates configuration.");
        return new Answer("qa", answer.toString(), "tax_rate_setting", null, "tax_rate_config",
                null, null, null, "available");
    }

    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value * 100d);
    }

    private record ForecastRequest(int horizonDays, Integer targetOffset) {}

    /**
     * The published outlook starts at its first forecast date, which can still
     * be today while the current trading day is in progress. "Tomorrow" must
     * therefore be selected by date from a two-day horizon, not taken from
     * forecast.getFirst().
     */
    private static ForecastRequest forecastRequest(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("后天") || q.contains("day after tomorrow")) return new ForecastRequest(3, 2);
        if (q.contains("明天") || q.contains("明日") || q.contains("tomorrow")) return new ForecastRequest(2, 1);
        if (q.contains("今天") && (q.contains("预测") || q.contains("预计") || q.contains("forecast")))
            return new ForecastRequest(1, 0);
        Matcher days = FORECAST_DAYS.matcher(q);
        if (days.find()) {
            Integer n = parseLooseNumber(days.group(1));
            return n != null && n >= 1 && n <= 28 ? new ForecastRequest(n, null) : null;
        }
        Matcher weeks = FORECAST_WEEK_PHRASE.matcher(q);
        if (weeks.find()) {
            Integer n = weeks.group(1) == null ? 1 : parseLooseNumber(weeks.group(1));
            if (n != null && n * 7 <= 28) return new ForecastRequest(n * 7, null);
        }
        if (q.contains("下个月") || q.contains("next month")) return null;
        if (q.contains("下一周") || q.contains("下周") || q.contains("next week")) return new ForecastRequest(7, null);
        return null;
    }

    private static Integer parseLooseNumber(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String token = raw.trim().toLowerCase(Locale.ROOT);
        if (token.matches("\\d+")) {
            try { return Integer.parseInt(token); } catch (NumberFormatException ignored) { return null; }
        }
        return switch (token) {
            case "一", "one" -> 1;
            case "二", "两", "two" -> 2;
            case "三", "three" -> 3;
            case "四", "four" -> 4;
            case "五", "five" -> 5;
            case "六", "six" -> 6;
            case "七", "seven" -> 7;
            case "八", "eight" -> 8;
            case "九", "nine" -> 9;
            case "十", "ten" -> 10;
            case "十四", "fourteen" -> 14;
            case "二十一", "twenty-one", "twenty one" -> 21;
            case "二十八", "twenty-eight", "twenty eight" -> 28;
            default -> null;
        };
    }

    private static String formatStoreForecast(StoreSalesForecastDtos.Response response, int horizon,
                                              StoreSalesForecastDtos.ForecastDay selectedDay, boolean chinese) {
        StoreSalesForecastDtos.ForecastDay first = selectedDay == null ? response.forecast().getFirst() : selectedDay;
        StoreSalesForecastDtos.ForecastTotals totals = response.totals();
        boolean singleDay = selectedDay != null || horizon == 1 || response.forecast().size() == 1;
        Double revP50 = singleDay ? first.netRevenueP50() : (totals == null || totals.netRevenue() == null ? null : totals.netRevenue().p50());
        Double revP80 = singleDay ? first.netRevenueP80() : (totals == null || totals.netRevenue() == null ? null : totals.netRevenue().p80());
        Double revP90 = singleDay ? first.netRevenueP90() : (totals == null || totals.netRevenue() == null ? null : totals.netRevenue().p90());
        Double unitsP50 = singleDay ? first.unitsP50() : (totals == null || totals.units() == null ? null : totals.units().p50());
        Double unitsP80 = singleDay ? first.unitsP80() : (totals == null || totals.units() == null ? null : totals.units().p80());
        Double unitsP90 = singleDay ? first.unitsP90() : (totals == null || totals.units() == null ? null : totals.units().p90());
        String range = singleDay ? first.date().toString()
                : response.forecastStartDate() + " 至 " + response.forecastEndDate();
        String hist = "截至 " + response.completeThrough() + "（已完成营业日）";
        String model = response.model() + "/" + response.modelVersion();
        String quality = response.dataQuality() + "，置信度 " + response.confidence();
        String backtest = backtestText(response.backtest(), chinese);
        if (chinese) {
            StringBuilder out = new StringBuilder();
            out.append(singleDay ? "门店级预测（" + range + "）："
                            : "门店级预测（未来 " + response.horizonDays() + " 天，" + range + "）：")
                    .append("预计净销量 P50 ").append(whole(unitsP50)).append(" 件")
                    .append("（P80 规划上界 ").append(whole(unitsP80))
                    .append("，P90 上界 ").append(whole(unitsP90)).append("）；")
                    .append("预计净销售额 P50 AUD ").append(money(revP50))
                    .append("（P80 上界 AUD ").append(money(revP80))
                    .append("，P90 上界 AUD ").append(money(revP90)).append("）。")
                    .append("\n依据：").append(hist).append("，历史 ").append(response.historyDaysUsed())
                    .append(" 天，模型 ").append(model).append("，数据质量 ").append(quality).append("。")
                    .append(backtest.isEmpty() ? "当前没有可用的完成回测折。" : backtest)
                    .append(" 净销售额口径为零售净额（去 GST）；P80/P90 是计划上界，不是保证或已校准置信区间。")
                    .append("预测不是已发生事实，也不包含未入模的临时活动、天气或突发缺货。");
            return out.toString();
        }
        return (singleDay ? "Store-level forecast for " + range + ": "
                        : "Store-level forecast for the next " + response.horizonDays() + " days (" + range + "): ")
                + "P50 net units " + whole(unitsP50) + " (P80 planning upper bound " + whole(unitsP80)
                + ", P90 " + whole(unitsP90) + "); P50 net sales AUD " + money(revP50)
                + " (P80 upper bound AUD " + money(revP80) + ", P90 AUD " + money(revP90) + "). "
                + "Basis: completed trading days through " + response.completeThrough() + "; "
                + response.historyDaysUsed() + " days of history; model " + model
                + "; data quality " + quality + ". "
                + (backtest.isEmpty() ? "No completed backtest folds are available. " : backtest + " ")
                + "Net sales are retail net excluding GST. P80/P90 are planning upper bounds, not guarantees or calibrated confidence intervals. "
                + "This is a statistical forecast, not an observed result, and unmodelled events, weather or stock-outs are not included.";
    }

    private static String backtestText(StoreSalesForecastDtos.Backtest backtest, boolean chinese) {
        if (backtest == null || backtest.folds() <= 0) return "";
        return "回测（" + backtest.folds() + " 个已完成折）：" + metricError(backtest.netRevenue(), "净销售额", chinese)
                + "；" + metricError(backtest.units(), "净销量", chinese) + "。";
    }

    private static String metricError(StoreSalesForecastDtos.MetricBacktest metric, String label, boolean chinese) {
        if (metric == null || (metric.wape() == null && metric.bias() == null)) return label + "无足够误差样本";
        String wape = metric.wape() == null ? "不可用" : pct(metric.wape());
        String bias = metric.bias() == null ? "不可用" : pct(metric.bias());
        return label + " WAPE " + wape + "，Bias " + bias + (chinese ? "（正为高估）" : " (positive means over-forecast)");
    }

    private Answer competitorAnswer(String question, TenantContext tenant, boolean chinese) {
        try {
            AdminAccess.requireAdmin();
        } catch (BusinessException denied) {
            return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE,
                    chinese
                            ? "当前账号没有查看竞品价格观察的管理员权限。"
                            : "Your account does not have administrator access to competitor price observations.",
                    "competitor_price_denied", null, "competitor_price_observation", null, null, null, "denied");
        }
        Long outletId = tenant.requireOutletId();
        if (outletId == null) {
            return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE,
                    chinese ? "当前账号未绑定门店。" : "Your account is not bound to a store.",
                    "competitor_price_unavailable", null, "competitor_price_observation", null, null, null, "unavailable");
        }
        String productQuery = productQuery(question, chinese);
        if (productQuery == null) {
            return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE,
                    chinese
                            ? "要查哪款商品的竞品价？请说出具体商品名，例如“Peroni 的竞品价是多少”。我只回答已审核、含 GST、规格匹配且在有效期内的报价。"
                            : "Which product's competitor price do you want? Name a product, for example \"competitor price for Peroni\". I only answer verified, GST-inclusive, matched and current quotes.",
                    "competitor_price_clarification", null, "competitor_price_observation", null, null, null, "needs_clarification");
        }
        try {
            NativeAiReportQueryService.ProductSearchResult found =
                    reports.searchProducts(tenant, productQuery, 8);
            if (found == null || found.error() != null) {
                return competitorUnavailable(chinese, "暂时无法查询商品目录，因此没有给出竞品价。",
                        "The product catalogue is temporarily unavailable, so I have not quoted a competitor price.");
            }
            if (found.rows().isEmpty()) {
                return competitorUnavailable(chinese,
                        "没有找到本店在售商品「" + productQuery + "」。请使用完整商品名或条码。",
                        "I could not find an active product matching \"" + productQuery + "\". Use the full product name or barcode.");
            }
            Map<String, Object> selected = null;
            if (found.rows().size() == 1) {
                selected = found.rows().getFirst();
            } else {
                String exact = null;
                for (Map<String, Object> row : found.rows()) {
                    String catalogueName = String.valueOf(row.get("name")).trim().replaceAll("\\s+", " ");
                    String typedName = productQuery.trim().replaceAll("\\s+", " ");
                    if (catalogueName.equalsIgnoreCase(typedName)) {
                        exact = String.valueOf(row.get("name"));
                        selected = row;
                        break;
                    }
                }
                if (selected == null) {
                    List<String> names = found.rows().stream().limit(5)
                            .map(row -> String.valueOf(row.get("name"))).toList();
                    return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE,
                            chinese ? "找到多个匹配商品：" + String.join("；", names) + "。请说出完整商品名，我不会猜是哪一款。"
                                    : "Multiple products match: " + String.join("; ", names) + ". Name the exact product; I will not guess.",
                            "competitor_price_clarification", null, "competitor_price_observation", null, null, null, "needs_clarification");
                }
            }
            long productId = ((Number) selected.get("id")).longValue();
            String productName = String.valueOf(selected.get("name"));
            List<CompetitorPriceObservation> observations = competitorPrices.verifiedForProducts(
                    tenant.vendorId(), outletId, List.of(productId), false);
            if (observations == null || observations.isEmpty()) {
                return competitorUnavailable(chinese,
                        "目前没有「" + productName + "」可用的已核验竞品价：仅有通过授权来源、商品匹配与价格审核、含 GST、规格匹配且在有效期内的报价才会被采用。待审核、拒审、过期或来源未授权的报价不能回答。",
                        "There is no verified current competitor quote for \"" + productName + "\" available to answer. Only quotes from authorised sources that passed product-match and price review, include GST, are comparable and are still within the observation window are used. Pending, rejected, stale or unauthorised quotes cannot answer.");
            }
            List<CompetitorPriceObservation> latest = latestPerSourcePack(observations);
            String answer = formatCompetitorQuotes(productName, latest, chinese);
            String latestAt = observations.stream().map(CompetitorPriceObservation::getObservedAt)
                    .filter(java.util.Objects::nonNull).max(LocalDateTime::compareTo)
                    .map(value -> value.toInstant(ZoneOffset.UTC).toString()).orElse(null);
            return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE, answer,
                    "competitor_price_observed", latestAt, "competitor_price_observation",
                    null, null, "UTC", "available");
        } catch (RuntimeException failure) {
            return competitorUnavailable(chinese, "竞品价格数据暂时不可用；我没有用本店价格或推测值替代。",
                    "Competitor price data is temporarily unavailable; I have not substituted our own price or a guess.");
        }
    }

    private static Answer competitorUnavailable(boolean chinese, String zh, String en) {
        return new Answer(DirectAnswerCapabilities.COMPETITOR_PRICE, chinese ? zh : en,
                "competitor_price_unavailable", null, "competitor_price_observation",
                null, null, "UTC", "unavailable");
    }

    private static List<CompetitorPriceObservation> latestPerSourcePack(List<CompetitorPriceObservation> observations) {
        Map<String, CompetitorPriceObservation> unique = new LinkedHashMap<>();
        List<CompetitorPriceObservation> sorted = new ArrayList<>(observations);
        sorted.sort(Comparator.comparing(CompetitorPriceObservation::getObservedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        for (CompetitorPriceObservation item : sorted) {
            String key = item.getSourceId() + "|" + item.getPackSize() + "|" + item.getVolumeMl()
                    + "|" + item.getPriceType() + "|" + item.getUnitPriceBasis();
            unique.putIfAbsent(key, item);
            if (unique.size() >= 8) break;
        }
        return List.copyOf(unique.values());
    }

    private static String formatCompetitorQuotes(String productName, List<CompetitorPriceObservation> quotes,
                                                 boolean chinese) {
        Set<String> sources = new LinkedHashSet<>();
        for (CompetitorPriceObservation q : quotes) if (q.getCompetitor() != null) sources.add(q.getCompetitor());
        StringBuilder out = new StringBuilder(chinese
                ? "「" + productName + "」的已核验竞品报价（" + sources.size() + " 个来源，最多显示最近 " + quotes.size() + " 条可比观察）："
                : "Verified competitor quotes for \"" + productName + "\" (" + sources.size()
                    + " source(s), up to the latest " + quotes.size() + " comparable observations):");
        for (CompetitorPriceObservation q : quotes) {
            String competitor = q.getCompetitor() == null ? "Unknown source" : q.getCompetitor();
            String observed = q.getObservedAt() == null ? "未知" : q.getObservedAt().toLocalDate().toString();
            String pack = q.getPackSize() == null ? "?" : String.valueOf(q.getPackSize());
            String volume = q.getVolumeMl() == null ? null : q.getVolumeMl() + " mL";
            String perLitre = perLitre(q);
            if (chinese) {
                out.append("\n- ").append(competitor).append("：AUD ").append(money(q.getObservedPrice()))
                        .append(" / ").append(pack).append(" 件装");
                if (volume != null) out.append("（").append(volume).append("）");
                if (perLitre != null) out.append("，约 AUD ").append(money(Double.parseDouble(perLitre))).append("/L");
                out.append("；").append(q.getPriceType() == null ? "STANDARD" : q.getPriceType())
                        .append("，观察于 ").append(observed);
                if (q.getEvidenceUrl() != null && !q.getEvidenceUrl().isBlank()) {
                    out.append("；证据：").append(q.getEvidenceUrl());
                }
            } else {
                out.append("\n- ").append(competitor).append(": AUD ").append(money(q.getObservedPrice()))
                        .append(" for a ").append(pack).append("-unit pack");
                if (volume != null) out.append(" (").append(volume).append(")");
                if (perLitre != null) out.append(", about AUD ").append(money(Double.parseDouble(perLitre))).append("/L");
                out.append("; ").append(q.getPriceType() == null ? "STANDARD" : q.getPriceType())
                        .append(", observed ").append(observed);
                if (q.getEvidenceUrl() != null && !q.getEvidenceUrl().isBlank()) {
                    out.append("; evidence: ").append(q.getEvidenceUrl());
                }
            }
        }
        out.append(chinese
                ? "\n口径：仅列通过来源授权、商品匹配与价格审核、含 GST、规格可比且在观察有效期内的记录；这是已观察到的竞品报价，不代表所有竞争对手，也不是我店建议价或已执行改价。数据来源：Orithos 竞品价格观察。"
                : "\nBasis: only observations from authorised sources that passed product-match and price review, include GST, are comparable and are current. These are observed competitor quotes, not every competitor in the market, not our recommended price and not an executed price change. Source: Orithos competitor price observations.");
        return out.toString();
    }

    private static String perLitre(CompetitorPriceObservation q) {
        if (q.getObservedPrice() == null || q.getPackSize() == null || q.getPackSize() <= 0
                || q.getVolumeMl() == null || q.getVolumeMl() <= 0) return null;
        BigDecimal litres = BigDecimal.valueOf(q.getVolumeMl())
                .multiply(BigDecimal.valueOf(q.getPackSize())).divide(BigDecimal.valueOf(1000));
        if (litres.signum() <= 0) return null;
        return q.getObservedPrice().divide(litres, 2, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Extracts only a product phrase; it never turns the rest of the sentence
     * into a database search. Quoted names are strongest, then the phrase
     * immediately before "的竞品/对手价", then common English "price for X".
     */
    static String productQuery(String question, boolean chinese) {
        Matcher quoted = QUOTED_PRODUCT.matcher(question);
        if (quoted.find()) return cleanProduct(quoted.group(1));
        String q = question.trim();
        int cut = firstPositiveIndex(q, "的竞品", "的竞争", "的对手", "的同行", "的别家");
        if (cut > 0) return cleanProduct(q.substring(0, cut));
        for (String suffix : List.of("的竞品价", "的竞品价格", "的对手价", "的同行价")) {
            int idx = q.toLowerCase(Locale.ROOT).indexOf(suffix.toLowerCase(Locale.ROOT));
            if (idx > 0) return cleanProduct(q.substring(0, idx));
        }
        Matcher english = ENGLISH_PRODUCT_OF.matcher(q);
        if (english.find()) return cleanProduct(firstNonBlank(english.group(1), english.group(2)));
        Matcher source = ENGLISH_AFTER_SOURCE.matcher(q);
        if (source.find()) return cleanProduct(source.group(1));
        String lower = q.toLowerCase(Locale.ROOT);
        for (String sourceName : List.of("dan murphy's", "dan murphys", "dan murphy", "bws", "liquorland",
                "first choice", "vintage cellars", "boozebud", "different drop")) {
            int start = lower.indexOf(sourceName);
            if (start >= 0 && lower.matches("(?s).*(?:price|prices|pricing|charge|how\\s*much|cost|quote).*")) {
                String candidate = (q.substring(0, start) + " " + q.substring(start + sourceName.length()))
                        .replaceAll("(?i)\\b(?:what\\s+is|what's|how\\s+much\\s+is|price|prices|pricing|charge|cost|quote|at|from|the|for|of|is|are)\\b", " ")
                        .replace("?", " ");
                candidate = cleanProduct(candidate);
                if (candidate != null) return candidate;
            }
        }
        return null;
    }

    private static int firstPositiveIndex(String text, String... needles) {
        int best = -1;
        for (String needle : needles) {
            int idx = text.indexOf(needle);
            if (idx > 0 && (best < 0 || idx < best)) best = idx;
        }
        return best;
    }

    private static String cleanProduct(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        for (String filler : LEADING_FILLER) {
            if (lower.startsWith(filler.toLowerCase(Locale.ROOT))) {
                value = value.substring(filler.length()).trim();
                break;
            }
        }
        value = value.replaceAll("(?i)^(?:for|of|about|on)\\s+", "")
                .replaceAll("(?i)\\s+(?:的?竞品|的?对手|的?同行)?(?:价格|定价|报价|多少钱|是多少|怎么样|如何|呢|price|prices|pricing|cost|charge|quote)\\s*[?？。.!！]*$", "")
                .replaceAll("^[\\s:：,，]+|[\\s:：,，?？。.!！]+$", "").trim();
        if (value.length() < 2 || value.length() > 120) return null;
        if (Set.of("竞品", "竞争对手", "对手", "同行", "别家", "价格", "定价", "情况", "price", "prices", "pricing").contains(value.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return value;
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private static boolean containsChinese(String value) {
        return value != null && value.chars().anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN);
    }

    private static String whole(Double value) {
        if (value == null || !Double.isFinite(value)) return "—";
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US)).format(value);
    }

    private static String money(BigDecimal value) {
        if (value == null) return "—";
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US)).format(value);
    }

    private static String money(Double value) {
        if (value == null || !Double.isFinite(value)) return "—";
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US)).format(value);
    }

    private static String pct(Double value) {
        if (value == null || !Double.isFinite(value)) return "—";
        return new DecimalFormat("0.0%", DecimalFormatSymbols.getInstance(Locale.US)).format(value);
    }
}
