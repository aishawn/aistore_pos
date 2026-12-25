package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.WorkflowRouteRouter;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerMatch;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyer;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductScope;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductSearch;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseHistoryPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseLine;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.DateRange;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.SalesLinkage;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Product-scoped customer answers and itemised purchase history. */
@Service
public class CustomerActivityService {

    private static final Logger log = LoggerFactory.getLogger(CustomerActivityService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final CustomerActivityReader reader;
    private final CustomerDirectoryReader directoryReader;
    private final BusinessTimezoneService timezone;

    public CustomerActivityService(CustomerActivityReader reader,
                                   CustomerDirectoryReader directoryReader,
                                   BusinessTimezoneService timezone) {
        this.reader = reader;
        this.directoryReader = directoryReader;
        this.timezone = timezone;
    }

    public Optional<Answer> tryAnswer(String question, TenantContext tenant) {
        if (question == null || question.isBlank()) return Optional.empty();
        if (WorkflowRouteRouter.hasWriteIntent(question)) return Optional.empty();
        Optional<CustomerActivityQuestion> parsed = CustomerActivityQuestionParser.parse(question);
        if (parsed.isEmpty()) return Optional.empty();
        CustomerActivityQuestion query = parsed.get();
        boolean chinese = AssistantResponseLanguage.isChinese(question);

        if (tenant == null || tenant.requireOutletId() == null) {
            return Optional.of(new Answer(chinese ? "当前账号没有绑定门店，暂时无法查询客户购买记录。"
                    : "Your account is not bound to a store, so customer activity is unavailable.",
                    "customer_activity_no_outlet"));
        }
        if (!tenant.canViewCustomers()) {
            return Optional.of(new Answer(
                    chinese ? "当前账号没有查看客户资料的权限，无法查询客户购买信息。请让管理员分配“查看客户”权限。"
                            : "This account does not have permission to view customer details, so customer purchase information cannot be returned. Ask an administrator for the View customers permission.",
                    "customer_activity_no_permission"));
        }

        long outletId = tenant.requireOutletId();
        try {
            ZoneId zone = timezone.zoneForVendor(tenant.vendorId());
            LocalDate today = timezone.today(tenant.vendorId());
            DateRange range = CustomerDirectoryService.resolveRange(query.period(), today);
            return Optional.of(switch (query.kind()) {
                case CUSTOMERS_BY_PRODUCT, TOP_BUYERS_BY_PRODUCT -> answerProductScope(
                        query, question, tenant, outletId, zone, range, chinese);
                case CUSTOMER_PURCHASE_HISTORY -> answerPurchaseHistory(
                        query, tenant, outletId, zone, range, chinese);
            });
        } catch (DataAccessException failure) {
            log.warn("Customer activity query failed type={} kind={}",
                    failure.getClass().getSimpleName(), query.kind());
            return Optional.of(new Answer(
                    chinese ? "客户购买信息暂时无法查询，请稍后重试。"
                            : "Customer purchase information is temporarily unavailable. Please try again shortly.",
                    "customer_activity_unavailable"));
        }
    }

    private Answer answerProductScope(CustomerActivityQuestion query, String question, TenantContext tenant,
                                      long outletId, ZoneId zone, DateRange range, boolean chinese) {
        ProductSearch search = productSearch(query.productTerm());
        ProductScope scope = reader.resolveProducts(query.productTerm(), search, tenant.vendorId(), outletId);
        if (scope.tooBroad()) {
            return new Answer(chinese
                    ? "商品范围“" + query.productTerm() + "”太宽，匹配超过 5,000 个商品，无法可靠按客户汇总。请改用更具体的商品名或品类。"
                    : "The product scope \"" + query.productTerm()
                    + "\" is too broad (more than 5,000 matching products). Use a more specific product name or category.",
                    "customer_activity_scope_too_broad");
        }
        if (scope.empty()) {
            return new Answer(chinese
                    ? "在当前门店没有找到与“" + query.productTerm() + "”匹配的商品或品类。请检查商品名后重试。"
                    : "No product or category in this store matches \"" + query.productTerm()
                    + "\". Check the product name and try again.",
                    "customer_activity_product_not_found");
        }

        boolean top = query.kind() == CustomerActivityQuestion.Kind.TOP_BUYERS_BY_PRODUCT;
        ProductBuyerPage page = reader.findProductBuyers(
                scope, query.metric(), range, zone, tenant.vendorId(), outletId, query.limit());
        SalesLinkage linkage = top ? directoryReader.linkage(tenant.vendorId(), outletId) : null;
        log.info("Customer activity answered kind={} rows={} total={} chinese={}",
                query.kind(), page.rows().size(), page.totalCount(), chinese);
        return new Answer(renderProductAnswer(query, scope, page, linkage, range, top, chinese),
                top ? "customer_product_top_buyers" : "customer_product_buyers");
    }

    private String renderProductAnswer(CustomerActivityQuestion query, ProductScope scope,
                                       ProductBuyerPage page, SalesLinkage linkage, DateRange range,
                                       boolean top, boolean chinese) {
        String scopeLabel = productScopeLabel(query.productTerm(), scope, chinese);
        if (page.totalCount() == 0) {
            String base = chinese
                    ? scopeLabel + "。没有找到在已完成且未退款的销售中购买过该范围商品的客户。"
                    : scopeLabel + ". No customers have completed, non-refunded purchases in this product scope.";
            if (top && range != null) {
                base = chinese ? "统计范围：" + rangeLabel(range, true) + "。" + base
                        : "Period: " + rangeLabel(range, false) + ". " + base;
            }
            return base;
        }

        String listed = page.rows().size() < page.totalCount()
                ? (chinese ? "，以下显示前 " + page.rows().size() + " 位"
                : ", showing the first " + page.rows().size())
                : "";
        StringBuilder out = new StringBuilder();
        if (top) {
            String metric = switch (query.metric()) {
                case UNITS -> chinese ? "购买件数" : "units purchased";
                case SPEND -> chinese ? "销售额" : "sales amount";
                case ORDERS -> chinese ? "购买笔数" : "completed sales count";
            };
            out.append(chinese
                    ? "统计范围：" + rangeLabel(range, true) + "。仅统计已完成、未退款的销售，按" + metric + "排序。"
                    + "未关联客户的交易无法归属到客户。共 " + grouped(page.totalCount()) + " 位客户" + listed + "。"
                    : "Period: " + rangeLabel(range, false)
                    + ". Only completed, non-refunded sales are counted, sorted by " + metric
                    + ". Unlinked sales cannot be attributed to a customer. " + grouped(page.totalCount())
                    + " customers" + listed + ".");
        } else {
            out.append(chinese
                    ? "以下客户在已完成且未退款的销售中购买过该商品范围，按购买件数降序；共 "
                    + grouped(page.totalCount()) + " 位" + listed + "。"
                    : "Customers with completed, non-refunded purchases in this product scope, "
                    + "newest totals first; " + grouped(page.totalCount()) + " customers" + listed + ".");
        }
        out.append("\n").append(scopeLabel).append("\n");
        if (top) out.append(coverageSentence(linkage, chinese)).append("\n");
        out.append("\n| ").append(chinese ? "客户 | 购买件数 | 销售额 | 购买笔数 | 最近购买"
                : "Customer | Units | Sales amount | Orders | Last purchase").append(" |\n")
                .append("| --- | --- | --- | --- | --- |\n");
        for (ProductBuyer row : page.rows()) {
            out.append("| ").append(cell(row.name()))
                    .append(" | ").append(number(row.units()))
                    .append(" | ").append(money(row.salesAmount()))
                    .append(" | ").append(grouped(row.orderCount()))
                    .append(" | ").append(row.lastPurchase() == null ? (chinese ? "未登记" : "Not recorded")
                            : row.lastPurchase().format(DATE))
                    .append(" |\n");
        }
        return out.toString().trim();
    }

    private Answer answerPurchaseHistory(CustomerActivityQuestion query, TenantContext tenant,
                                         long outletId, ZoneId zone, DateRange range, boolean chinese) {
        List<CustomerMatch> matches = reader.findCustomerMatches(
                query.customerSearch(), tenant.vendorId(), outletId, 6);
        if (matches.isEmpty()) {
            return new Answer(chinese
                    ? "在当前门店没有找到匹配“" + query.customerSearch() + "”的客户。可用姓名、客户编号、手机号或邮箱查找。"
                    : "No customer in this store matches \"" + query.customerSearch()
                    + "\". Search by name, customer code, phone or email.",
                    "customer_history_customer_not_found");
        }
        if (matches.size() > 1) {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < Math.min(5, matches.size()); i++) {
                if (i > 0) names.append(chinese ? "、" : ", ");
                CustomerMatch match = matches.get(i);
                names.append(match.name());
                if (match.code() != null && !match.code().isBlank()) names.append("（").append(match.code()).append("）");
            }
            return new Answer(chinese
                    ? "找到多位匹配“" + query.customerSearch() + "”的客户：" + names
                    + "。请用全名或客户编号再问，以免查错客户。"
                    : "Several customers match \"" + query.customerSearch() + "\": " + names
                    + ". Repeat the question with the full name or customer code.",
                    "customer_history_customer_clarify");
        }
        CustomerMatch customer = matches.getFirst();
        PurchaseHistoryPage page = reader.findPurchaseHistory(
                customer.id(), range, zone, tenant.vendorId(), outletId, query.limit());
        log.info("Customer history answered rows={} total={} chinese={}",
                page.lines().size(), page.totalCount(), chinese);
        String who = customer.name()
                + (customer.code() == null || customer.code().isBlank() ? "" : "（" + customer.code() + "）");
        if (page.totalCount() == 0) {
            return new Answer(chinese
                    ? "没有找到" + who + "在" + rangeLabel(range, true) + "的已完成、未退款购买明细。"
                    : "No completed, non-refunded purchase lines were found for " + who
                    + " in " + rangeLabel(range, false) + ".",
                    "customer_purchase_history");
        }
        String listed = page.lines().size() < page.totalCount()
                ? (chinese ? "，以下显示最近 " + page.lines().size() + " 条"
                : ", showing the latest " + page.lines().size() + " lines")
                : "";
        StringBuilder out = new StringBuilder();
        out.append(chinese
                ? "客户：" + who + "。统计范围：" + rangeLabel(range, true) + "。"
                + "以下为已完成、未退款的逐笔购买商品明细（按日期倒序），共 "
                + grouped(page.totalCount()) + " 条" + listed + "。"
                : "Customer: " + who + ". Period: " + rangeLabel(range, false)
                + ". Completed, non-refunded purchase lines, newest first; "
                + grouped(page.totalCount()) + " lines" + listed + ".");
        out.append("\n\n| ").append(chinese ? "日期 | 商品 | 数量 | 金额" : "Date | Product | Quantity | Amount")
                .append(" |\n| --- | --- | --- | --- |\n");
        for (PurchaseLine line : page.lines()) {
            out.append("| ").append(line.purchaseDate().format(DATE))
                    .append(" | ").append(cell(line.productName()))
                    .append(" | ").append(number(line.quantity()))
                    .append(" | ").append(money(line.lineTotal())).append(" |\n");
        }
        return new Answer(out.toString().trim(), "customer_purchase_history");
    }

    private static String productScopeLabel(String term, ProductScope scope, boolean chinese) {
        StringBuilder label = new StringBuilder(chinese
                ? "商品范围：“" + term + "”（匹配 " + grouped(scope.matchedProductCount()) + " 个商品"
                : "Product scope: \"" + term + "\" (" + grouped(scope.matchedProductCount()) + " matching products");
        if (!scope.categoryNames().isEmpty()) {
            List<String> categories = scope.categoryNames();
            label.append(chinese ? "，涉及分类：" : "; categories: ");
            label.append(String.join("、", categories.stream().limit(4).toList()));
            if (categories.size() > 4) label.append(chinese ? " 等" : ", etc.");
        }
        if (!scope.sampleProductNames().isEmpty()) {
            label.append(chinese ? "；示例商品：" : "; sample products: ");
            label.append(String.join("、", scope.sampleProductNames()));
        }
        return label.append("）").toString();
    }

    private static String coverageSentence(SalesLinkage linkage, boolean chinese) {
        if (linkage == null || linkage.completedSales() <= 0) return "";
        return chinese
                ? "全店共 " + grouped(linkage.completedSales()) + " 笔已完成销售，其中 "
                + grouped(linkage.linkedSales()) + " 笔关联了客户账户（" + grouped(linkage.linkedCustomers())
                + " 位客户）；结果仅代表已关联交易。"
                : "The store has " + grouped(linkage.completedSales()) + " completed sales; "
                + grouped(linkage.linkedSales()) + " are linked to customer accounts ("
                + grouped(linkage.linkedCustomers()) + " customers). Results cover only these linked sales.";
    }

    private static String rangeLabel(DateRange range, boolean chinese) {
        if (range == null) return chinese ? "全部历史" : "all time";
        String from = range.from().format(DATE);
        String to = range.to().format(DATE);
        return from.equals(to) ? from : from + (chinese ? " 至 " : " to ") + to;
    }

    private static String grouped(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static String number(BigDecimal value) {
        if (value == null) return "0";
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0).toPlainString() : stripped.toPlainString();
    }

    private static String money(BigDecimal value) {
        BigDecimal amount = value == null ? BigDecimal.ZERO : value;
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        return (amount.signum() < 0 ? "-" : "") + "A$"
                + format.format(amount.abs().setScale(2, RoundingMode.HALF_UP));
    }

    private static String cell(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim().replace("|", "\\|");
    }

    static ProductSearch productSearch(String term) {
        String lower = term == null ? "" : term.trim().toLowerCase(Locale.ROOT);
        if (lower.isBlank()) return new ProductSearch(List.of(), List.of());
        LinkedHashSet<String> names = new LinkedHashSet<>();
        LinkedHashSet<String> categories = new LinkedHashSet<>();
        switch (lower) {
            case "啤酒", "beer" -> { categories.add("BEER"); categories.add("Craft beer"); }
            case "红酒", "葡萄酒", "wine" -> categories.add("WINE");
            case "桃红", "桃红酒", "rose" -> categories.add("Rose");
            case "白酒", "烈酒", "洋酒", "spirits" -> categories.add("SPIRITS");
            case "饮料", "饮品", "beverages", "beverage" -> categories.add("BEVERAGES");
            case "香烟", "烟", "cigs", "tobacco" -> categories.add("CIGS & TOB");
            case "清酒", "sake" -> categories.add("Sake");
            case "烧酒", "soju" -> categories.add("SOJU");
            case "苹果酒", "cider" -> categories.add("Cider");
            case "牛奶", "milk" -> { categories.add("DAIRY"); categories.add("MILK LOCAL"); }
            case "软饮", "soft drink", "soft drinks" -> categories.add("SOFT DRINKS");
            case "零食", "snacks", "snack" -> {
                categories.add("NUTS CHIPS");
                categories.add("CONFECTIONERY");
                categories.add("BISCUITS");
                names.add("snack");
            }
            case "威士忌", "whisky", "whiskey" -> names.addAll(List.of("whisky", "whiskey"));
            case "伏特加", "vodka" -> names.add("vodka");
            case "金酒", "琴酒", "gin" -> names.add("gin");
            case "朗姆", "朗姆酒", "rum" -> names.add("rum");
            case "龙舌兰", "tequila" -> names.add("tequila");
            case "白兰地", "brandy", "cognac" -> names.addAll(List.of("brandy", "cognac"));
            case "香槟", "champagne" -> names.add("champagne");
            case "起泡酒", "sparkling" -> names.add("sparkling");
            default -> names.add(term.trim());
        }
        return new ProductSearch(List.copyOf(names), List.copyOf(categories));
    }

    public record Answer(String text, String fastPathId) {}
}
