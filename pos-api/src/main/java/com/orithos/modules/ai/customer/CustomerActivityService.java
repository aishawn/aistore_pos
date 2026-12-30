package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.WorkflowRouteRouter;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerMatch;
import com.orithos.modules.ai.customer.CustomerActivityReader.CustomerValueSummary;
import com.orithos.modules.ai.customer.CustomerActivityReader.FilteredCustomer;
import com.orithos.modules.ai.customer.CustomerActivityReader.FilteredCustomerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PaymentLine;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyer;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductBuyerPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductScope;
import com.orithos.modules.ai.customer.CustomerActivityReader.ProductSearch;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseHistoryPage;
import com.orithos.modules.ai.customer.CustomerActivityReader.PurchaseLine;
import com.orithos.modules.ai.customer.CustomerActivityReader.RevisionLine;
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
import java.time.LocalDateTime;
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
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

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
        boolean chinese = AssistantResponseLanguage.isChinese(question);
        Optional<CustomerValueQuestion> valueQuestion = CustomerValueQuestionParser.parse(question);
        Optional<CustomerFilterQuestion> filterQuestion = valueQuestion.isEmpty()
                ? CustomerFilterQuestionParser.parse(question) : Optional.empty();
        Optional<CustomerHistoryQuestion> historyQuestion = valueQuestion.isEmpty() && filterQuestion.isEmpty()
                ? CustomerHistoryQuestionParser.parse(question) : Optional.empty();
        Optional<CustomerActivityQuestion> parsed = valueQuestion.isEmpty() && filterQuestion.isEmpty()
                && historyQuestion.isEmpty()
                ? CustomerActivityQuestionParser.parse(question) : Optional.empty();
        if (valueQuestion.isEmpty() && filterQuestion.isEmpty() && historyQuestion.isEmpty()
                && parsed.isEmpty()) return Optional.empty();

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
            if (valueQuestion.isPresent()) {
                return Optional.of(answerCustomerValue(valueQuestion.get(), tenant, zone, today, outletId, chinese));
            }
            if (filterQuestion.isPresent()) {
                return Optional.of(answerFilter(filterQuestion.get(), tenant, zone, today, outletId, chinese));
            }
            if (historyQuestion.isPresent()) {
                return Optional.of(answerHistory(historyQuestion.get(), tenant, zone, outletId, chinese));
            }
            CustomerActivityQuestion query = parsed.get();
            DateRange range = CustomerDirectoryService.resolveRange(query.period(), today);
            return Optional.of(switch (query.kind()) {
                case CUSTOMERS_BY_PRODUCT, TOP_BUYERS_BY_PRODUCT -> answerProductScope(
                        query, question, tenant, outletId, zone, range, chinese);
                case CUSTOMER_PURCHASE_HISTORY -> answerPurchaseHistory(
                        query, tenant, outletId, zone, range, chinese);
            });
        } catch (DataAccessException failure) {
            log.warn("Customer activity query failed type={}",
                    failure.getClass().getSimpleName());
            return Optional.of(new Answer(
                    chinese ? "客户购买信息暂时无法查询，请稍后重试。"
                            : "Customer purchase information is temporarily unavailable. Please try again shortly.",
                    "customer_activity_unavailable"));
        }
    }

    private Answer answerHistory(CustomerHistoryQuestion query, TenantContext tenant, ZoneId zone,
                                 long outletId, boolean chinese) {
        if (query.kind() == CustomerHistoryQuestion.Kind.LOYALTY_LEDGER_UNAVAILABLE) {
            return new Answer(chinese
                    ? "当前数据库只有客户的积分余额，没有积分变动流水/台账，因此无法提供积分流水。可以改问“张三的积分”或“列出所有客户的积分”查看当前余额。"
                    : "The database only stores each customer's current points balance; there is no points movement ledger, so a points history cannot be provided. Ask for a customer's current points or list points for all customers instead.",
                    "customer_loyalty_history_unavailable");
        }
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
        String who = customer.name()
                + (customer.code() == null || customer.code().isBlank() ? "" : "（" + customer.code() + "）");
        if (query.kind() == CustomerHistoryQuestion.Kind.PAYMENTS) {
            List<PaymentLine> lines = reader.findCustomerPayments(customer.id(), zone, outletId, query.limit());
            long total = lines.isEmpty() ? 0 : lines.getFirst().totalCount();
            log.info("Customer payments answered rows={} total={} chinese={}", lines.size(), total, chinese);
            if (total == 0) {
                return new Answer(chinese
                        ? "没有找到" + who + "的付款记录。"
                        : "No payment records were found for " + who + ".",
                        "customer_payment_history");
            }
            String listed = lines.size() < total
                    ? (chinese ? "，以下显示最近 " + lines.size() + " 条"
                    : ", showing the latest " + lines.size() + " records")
                    : "";
            StringBuilder out = new StringBuilder(chinese
                    ? "客户：" + who + "。以下为付款记录（按时间倒序；包含销售支付和客户账户付款），共 "
                    + grouped(total) + " 条" + listed + "。状态按原记录显示。\n\n"
                    : "Customer: " + who + ". Payment records, newest first (sale payments and customer account payments); "
                    + grouped(total) + " records" + listed + ". Status is shown as recorded.\n\n");
            out.append(chinese ? "| 时间 | 类型 | 方式 | 状态 | 金额 | 关联销售 |"
                    : "| Time | Type | Method | Status | Amount | Sale |")
                    .append("\n| --- | --- | --- | --- | --- | --- |\n");
            for (PaymentLine line : lines) {
                out.append("| ").append(line.occurredAt() == null ? (chinese ? "未登记" : "Not recorded")
                                : line.occurredAt().format(DATE_TIME))
                        .append(" | ").append("sale".equals(line.source())
                                ? (chinese ? "销售支付" : "Sale payment") : (chinese ? "客户账户付款" : "Account payment"))
                        .append(" | ").append(cell(line.method() == null ? (chinese ? "未登记" : "Not recorded") : line.method()))
                        .append(" | ").append(cell(statusLabel(line.status(), chinese)))
                        .append(" | ").append(money(line.amount()))
                        .append(" | ").append(line.saleId() == null ? "—" : "#" + line.saleId())
                        .append(" |\n");
            }
            return new Answer(out.toString().trim(), "customer_payment_history");
        }

        List<RevisionLine> lines = reader.findCustomerRevisions(customer.id(), outletId, query.limit());
        long total = lines.isEmpty() ? 0 : lines.getFirst().totalCount();
        log.info("Customer revisions answered rows={} total={} chinese={}", lines.size(), total, chinese);
        if (total == 0) {
            return new Answer(chinese
                    ? "没有找到" + who + "的客户资料变更记录。"
                    : "No customer profile change records were found for " + who + ".",
                    "customer_revision_history");
        }
        String listed = lines.size() < total
                ? (chinese ? "，以下显示最近 " + lines.size() + " 条"
                : ", showing the latest " + lines.size() + " records")
                : "";
        StringBuilder out = new StringBuilder(chinese
                ? "客户：" + who + "。以下为客户资料变更记录（按时间倒序），共 " + grouped(total) + " 条"
                + listed + "。\n\n"
                : "Customer: " + who + ". Profile change records, newest first; " + grouped(total) + " records"
                + listed + ".\n\n");
        out.append(chinese ? "| 时间 | 操作 | 字段 | 旧值 | 新值 | 修改人 |"
                : "| Time | Action | Field | Old value | New value | Changed by |")
                .append("\n| --- | --- | --- | --- | --- | --- |\n");
        for (RevisionLine line : lines) {
            String oldValue = CustomerPiiMask.revisionValue(line.fieldName(), line.oldValue());
            String newValue = CustomerPiiMask.revisionValue(line.fieldName(), line.newValue());
            out.append("| ").append(line.createdAt() == null ? (chinese ? "未登记" : "Not recorded")
                            : line.createdAt().format(DATE_TIME))
                    .append(" | ").append(cell(limitCell(line.action(), 60)))
                    .append(" | ").append(cell(limitCell(line.fieldName(), 80)))
                    .append(" | ").append(cell(limitCell(oldValue, 160)))
                    .append(" | ").append(cell(limitCell(newValue, 160)))
                    .append(" | ").append(cell(line.userName() == null ? (chinese ? "未记录" : "Not recorded") : line.userName()))
                    .append(" |\n");
        }
        return new Answer(out.toString().trim(), "customer_revision_history");
    }

    private static String statusLabel(String status, boolean chinese) {
        if (status == null || status.isBlank()) return chinese ? "未记录" : "Not recorded";
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "COMPLETED" -> chinese ? "已完成" : "Completed";
            case "CANCELLED" -> chinese ? "已取消" : "Cancelled";
            case "FAILED" -> chinese ? "失败" : "Failed";
            case "VOIDED" -> chinese ? "已作废" : "Voided";
            default -> status;
        };
    }

    private static String limitCell(String value, int max) {
        if (value == null) return "";
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max - 1) + "…";
    }

    private Answer answerCustomerValue(CustomerValueQuestion query, TenantContext tenant, ZoneId zone,
                                       LocalDate today, long outletId, boolean chinese) {
        DateRange range = CustomerDirectoryService.resolveRange(query.period(), today);
        CustomerValueSummary summary = reader.summarizeCustomerValue(
                range, zone, tenant.vendorId(), outletId);
        SalesLinkage linkage = directoryReader.linkage(tenant.vendorId(), outletId);
        log.info("Customer value answered focus={} purchasingCustomers={} orders={} chinese={}",
                query.focus(), summary.purchasingCustomers(), summary.totalOrders(), chinese);
        if (summary.totalOrders() == 0 || summary.purchasingCustomers() == 0) {
            return new Answer(chinese
                    ? "统计范围：" + rangeLabel(range, true) + "。没有找到已关联客户账户的已完成、未退款销售，"
                    + "因此暂时无法计算客户平均消费、复购率或购买频率。全店客户总数 " + grouped(summary.totalCustomers())
                    + " 位；未关联客户的交易无法归属。"
                    : "Period: " + rangeLabel(range, false)
                    + ". There are no completed, non-refunded sales linked to customer accounts, so customer value "
                    + "metrics cannot be calculated. The store has " + grouped(summary.totalCustomers())
                    + " customers; unlinked sales cannot be attributed.",
                    "customer_value_summary");
        }
        BigDecimal averageSpend = summary.totalSpend().divide(
                BigDecimal.valueOf(summary.purchasingCustomers()), 2, RoundingMode.HALF_UP);
        BigDecimal averageOrder = summary.totalSpend().divide(
                BigDecimal.valueOf(summary.totalOrders()), 2, RoundingMode.HALF_UP);
        BigDecimal frequency = BigDecimal.valueOf(summary.totalOrders()).divide(
                BigDecimal.valueOf(summary.purchasingCustomers()), 2, RoundingMode.HALF_UP);
        BigDecimal repeatRate = BigDecimal.valueOf(summary.repeatCustomers() * 100L).divide(
                BigDecimal.valueOf(summary.purchasingCustomers()), 1, RoundingMode.HALF_UP);
        BigDecimal storeWideAverage = summary.totalCustomers() <= 0 ? BigDecimal.ZERO
                : summary.totalSpend().divide(BigDecimal.valueOf(summary.totalCustomers()), 2, RoundingMode.HALF_UP);

        StringBuilder out = new StringBuilder();
        if (chinese) {
            out.append("统计范围：").append(rangeLabel(range, true)).append("。")
                    .append("仅统计已关联客户账户、已完成且未退款的销售；未关联客户的交易无法归属。\n\n")
                    .append("- 门店客户总数：").append(grouped(summary.totalCustomers())).append(" 位")
                    .append("；有购买记录的已关联客户：").append(grouped(summary.purchasingCustomers())).append(" 位\n")
                    .append("- 已关联销售额：").append(money(summary.totalSpend()))
                    .append("；已完成购买：").append(grouped(summary.totalOrders())).append(" 笔\n")
                    .append("- **平均每位购买客户消费：").append(money(averageSpend)).append("**\n")
                    .append("- 平均每笔消费（已关联）：").append(money(averageOrder)).append("\n")
                    .append("- 平均每位购买客户购买次数（购买频率）：").append(number(frequency)).append(" 笔\n")
                    .append("- 复购客户（购买 2 笔及以上）：").append(grouped(summary.repeatCustomers()))
                    .append(" 位；复购率：").append(number(repeatRate)).append("%\n")
                    .append("- 按全店客户数（含未购买）平均消费：").append(money(storeWideAverage)).append("\n");
        } else {
            out.append("Period: ").append(rangeLabel(range, false))
                    .append(". Only completed, non-refunded sales linked to customer accounts are counted; "
                            + "unlinked sales cannot be attributed.\n\n")
                    .append("- Customers in this store: ").append(grouped(summary.totalCustomers()))
                    .append("; linked customers with purchases: ").append(grouped(summary.purchasingCustomers())).append("\n")
                    .append("- Linked sales amount: ").append(money(summary.totalSpend()))
                    .append("; completed linked sales: ").append(grouped(summary.totalOrders())).append("\n")
                    .append("- **Average spend per purchasing customer: ").append(money(averageSpend)).append("**\n")
                    .append("- Average linked sale value: ").append(money(averageOrder)).append("\n")
                    .append("- Average purchases per purchasing customer: ").append(number(frequency)).append("\n")
                    .append("- Repeat customers (2+ purchases): ").append(grouped(summary.repeatCustomers()))
                    .append("; repeat purchase rate: ").append(number(repeatRate)).append("%\n")
                    .append("- Average spend using all store customers (including non-buyers): ")
                    .append(money(storeWideAverage)).append("\n");
        }
        out.append("\n").append(valueCoverageSentence(linkage, summary, chinese));
        return new Answer(out.toString().trim(), "customer_value_summary");
    }

    private Answer answerFilter(CustomerFilterQuestion query, TenantContext tenant, ZoneId zone,
                                LocalDate today, long outletId, boolean chinese) {
        DateRange createdRange = null;
        if (query.kind() == CustomerFilterQuestion.Kind.CREATED_IN_PERIOD) {
            createdRange = CustomerDirectoryService.resolveRange(query.period(), today);
            if (createdRange == null) {
                createdRange = CustomerDirectoryService.resolveRange(
                        new CustomerDirectoryQuestion.Period(CustomerDirectoryQuestion.PeriodKind.THIS_MONTH, 0), today);
            }
        }
        FilteredCustomerPage page = reader.findFilteredCustomers(
                query, createdRange, today, zone, tenant.vendorId(), outletId);
        String label = filterLabel(query, createdRange, today, chinese);
        log.info("Customer filter answered kind={} rows={} total={} chinese={}",
                query.kind(), page.rows().size(), page.totalCount(), chinese);
        if (query.countOnly()) {
            return new Answer(chinese
                    ? "当前门店符合条件（" + label + "）的客户共 " + grouped(page.totalCount()) + " 位。"
                    : "There are " + grouped(page.totalCount()) + " customers in this store matching " + label + ".",
                    "customer_filter_count");
        }
        if (page.totalCount() == 0) {
            return new Answer(chinese
                    ? "当前门店没有找到符合条件（" + label + "）的客户。"
                    : "No customers in this store match " + label + ".",
                    "customer_filter_list");
        }
        String listed = page.rows().size() < page.totalCount()
                ? (chinese ? "，以下显示前 " + page.rows().size() + " 位"
                : ", showing the first " + page.rows().size())
                : "";
        StringBuilder out = new StringBuilder(chinese
                ? "当前门店符合条件（" + label + "）的客户共 " + grouped(page.totalCount()) + " 位" + listed + "。\n\n"
                : "There are " + grouped(page.totalCount()) + " customers in this store matching " + label + listed + ".\n\n");
        appendFilterTable(out, query.kind(), page.rows(), chinese);
        out.append(chinese ? "\n\n为保护客户隐私，电话和邮箱已脱敏显示。"
                : "\n\nPhone numbers and email addresses are masked for customer privacy.");
        return new Answer(out.toString().trim(), "customer_filter_list");
    }

    private static void appendFilterTable(StringBuilder out, CustomerFilterQuestion.Kind kind,
                                          List<FilteredCustomer> rows, boolean chinese) {
        List<String> headers = new ArrayList<>();
        headers.add(chinese ? "客户" : "Customer");
        switch (kind) {
            case BIRTHDAY_THIS_MONTH, BIRTHDAY_NEXT_MONTH -> headers.add(chinese ? "生日" : "Birthday");
            case OWING_ABOVE, OWING_BELOW -> headers.add(chinese ? "当前欠款" : "Current owing");
            case POINTS_ABOVE, POINTS_BELOW -> headers.add(chinese ? "积分" : "Points");
            case INACTIVE_DAYS, NEVER_PURCHASED -> {
                headers.add(chinese ? "最近购买" : "Last purchase");
                headers.add(chinese ? "购买笔数" : "Orders");
            }
            case CREATED_IN_PERIOD -> headers.add(chinese ? "创建时间" : "Created");
            case GROUP_NAME -> headers.add(chinese ? "客户分组" : "Customer group");
            case MARKETING_OPTED_IN -> headers.add(chinese ? "营销邮件" : "Marketing email");
        }
        headers.add(chinese ? "电话" : "Phone");
        headers.add(chinese ? "邮箱" : "Email");
        out.append("| ").append(String.join(" | ", headers)).append(" |\n| ")
                .append(String.join(" | ", headers.stream().map(h -> "---").toList())).append(" |\n");
        for (FilteredCustomer row : rows) {
            List<String> cells = new ArrayList<>();
            cells.add(cell(row.name()));
            switch (kind) {
                case BIRTHDAY_THIS_MONTH, BIRTHDAY_NEXT_MONTH ->
                        cells.add(row.birthday() == null ? (chinese ? "未登记" : "Not recorded")
                                : row.birthday().format(DATE));
                case OWING_ABOVE, OWING_BELOW -> cells.add(money(row.owing()));
                case POINTS_ABOVE, POINTS_BELOW -> cells.add(number(row.points()));
                case INACTIVE_DAYS, NEVER_PURCHASED -> {
                    cells.add(row.lastPurchase() == null ? (chinese ? "从未购买" : "Never purchased")
                            : row.lastPurchase().format(DATE));
                    cells.add(grouped(row.orderCount()));
                }
                case CREATED_IN_PERIOD -> cells.add(row.createdAt() == null ? (chinese ? "未登记" : "Not recorded")
                        : row.createdAt().toLocalDate().format(DATE));
                case GROUP_NAME -> cells.add(row.groupName() == null || row.groupName().isBlank()
                        ? (chinese ? "未分组" : "No group") : row.groupName());
                case MARKETING_OPTED_IN -> cells.add(chinese ? "已订阅" : "Subscribed");
            }
            cells.add(cell(row.phone() == null ? (chinese ? "未登记" : "Not recorded")
                    : CustomerPiiMask.phone(row.phone())));
            cells.add(cell(row.email() == null ? (chinese ? "未登记" : "Not recorded")
                    : CustomerPiiMask.email(row.email())));
            out.append("| ").append(String.join(" | ", cells)).append(" |\n");
        }
    }

    private static String filterLabel(CustomerFilterQuestion query, DateRange createdRange,
                                      LocalDate today, boolean chinese) {
        return switch (query.kind()) {
            case BIRTHDAY_THIS_MONTH -> chinese
                    ? "本月生日（" + today.getMonthValue() + " 月）" : "birthday this month";
            case BIRTHDAY_NEXT_MONTH -> chinese
                    ? "下月生日（" + today.plusMonths(1).getMonthValue() + " 月）" : "birthday next month";
            case OWING_ABOVE -> (chinese ? "当前欠款 " : "current owing ") + (query.inclusive() ? "≥ " : "> ")
                    + money(query.threshold());
            case OWING_BELOW -> (chinese ? "当前欠款 " : "current owing ") + (query.inclusive() ? "≤ " : "< ")
                    + money(query.threshold());
            case POINTS_ABOVE -> (chinese ? "积分 " : "points ") + (query.inclusive() ? "≥ " : "> ")
                    + number(query.threshold());
            case POINTS_BELOW -> (chinese ? "积分 " : "points ") + (query.inclusive() ? "≤ " : "< ")
                    + number(query.threshold());
            case INACTIVE_DAYS -> chinese
                    ? "最近 " + query.days() + " 天没有购买记录（含从未购买）"
                    : "no purchase in the last " + query.days() + " days (including never purchased)";
            case NEVER_PURCHASED -> chinese ? "从未购买" : "never purchased";
            case CREATED_IN_PERIOD -> chinese
                    ? "创建于 " + rangeLabel(createdRange, true) : "created " + rangeLabel(createdRange, false);
            case GROUP_NAME -> (chinese ? "客户分组为 " : "customer group is ") + query.value();
            case MARKETING_OPTED_IN -> chinese ? "已订阅营销邮件" : "subscribed to marketing email";
        };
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

    private static String valueCoverageSentence(SalesLinkage linkage, CustomerValueSummary summary, boolean chinese) {
        if (linkage == null || linkage.completedSales() <= 0) return "";
        return chinese
                ? "全店共 " + grouped(linkage.completedSales()) + " 笔已完成销售，其中 "
                + grouped(linkage.linkedSales()) + " 笔关联了客户账户（" + grouped(linkage.linkedCustomers())
                + " 位客户）；本指标纳入其中 " + grouped(summary.totalOrders())
                + " 笔未退款的已关联销售，退款/负向记录与未关联交易不计入。"
                : "The store has " + grouped(linkage.completedSales()) + " completed sales; "
                + grouped(linkage.linkedSales()) + " are linked to customer accounts ("
                + grouped(linkage.linkedCustomers()) + " customers). These metrics include "
                + grouped(summary.totalOrders()) + " non-refunded linked sales; refund/negative and unlinked "
                + "records are excluded.";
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
                categories.add("CONFECTIONRY");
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
