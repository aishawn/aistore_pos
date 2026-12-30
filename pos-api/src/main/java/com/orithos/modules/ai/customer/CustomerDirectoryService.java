package com.orithos.modules.ai.customer;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.WorkflowRouteRouter;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.Address;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.Addresses;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.CustomerProfile;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.CustomerProfilePage;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.DateRange;
import com.orithos.modules.ai.customer.CustomerDirectoryReader.SalesLinkage;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Answers read-only customer directory questions from Orithos master data.
 *
 * <p>Contact details are returned only for the authenticated outlet and only
 * when the live role carries {@code customers.view} (or admin). The service
 * never accepts tenant ids or SQL from the question, and its answer for this
 * turn is built deterministically without sending fetched customer data to a
 * model. Existing conversation memory may still retain the answer as history
 * for later turns; this service does not change that storage contract.</p>
 */
@Service
public class CustomerDirectoryService {

    private static final Logger log = LoggerFactory.getLogger(CustomerDirectoryService.class);
    private static final int TABLE_COLUMN_LIMIT = 6;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final CustomerDirectoryReader reader;
    private final BusinessTimezoneService timezone;
    private final CustomerActivityService activityService;

    public CustomerDirectoryService(CustomerDirectoryReader reader, BusinessTimezoneService timezone) {
        this(reader, timezone, null);
    }

    @Autowired
    public CustomerDirectoryService(CustomerDirectoryReader reader, BusinessTimezoneService timezone,
                                    CustomerActivityService activityService) {
        this.reader = reader;
        this.timezone = timezone;
        this.activityService = activityService;
    }

    /**
     * Storewide completed-sale linkage counts from the same native sale ledger
     * as the customer directory coverage line. Other answer paths that quote
     * "linked customers" coverage must use this instead of a wider report view
     * that also contains incomplete or refunded sales.
     */
    public SalesLinkage coverage(long vendorId, long outletId) {
        return reader.linkage(vendorId, outletId);
    }

    public Optional<Answer> tryAnswer(String question, TenantContext tenant) {
        return tryAnswer(question, tenant, null, null);
    }

    /**
     * Answers a customer question, optionally resolving a field-only follow-up
     * against the previous customer directory query. A projection ("只要手机号")
     * keeps the previous mode, period, ranking, search and limit; it only
     * changes which columns are rendered. Without previous customer context the
     * utterance is parsed as a fresh, unfiltered directory query.
     */
    public Optional<Answer> tryAnswer(String question, TenantContext tenant,
                                      String lastIntent, Map<String, String> lastSlots) {
        if (question == null || question.isBlank()) return Optional.empty();
        if (WorkflowRouteRouter.hasWriteIntent(question)) return Optional.empty();
        if (activityService != null) {
            Optional<CustomerActivityService.Answer> activity = activityService.tryAnswer(question, tenant);
            if (activity.isPresent()) {
                return Optional.of(new Answer(activity.get().text(), activity.get().fastPathId()));
            }
        }
        Optional<CustomerDirectoryQuestion> parsed = CustomerDirectoryQuestionParser.parse(question);
        if (parsed.isEmpty()) return Optional.empty();

        boolean chinese = AssistantResponseLanguage.isChinese(question);
        if (tenant == null || tenant.requireOutletId() == null) {
            return Optional.of(new Answer(
                    chinese ? "当前账号没有绑定门店，暂时无法查询客户资料。"
                            : "Your account is not bound to a store, so customer details are unavailable.",
                    "customer_directory_no_outlet"));
        }
        if (!tenant.canViewCustomers()) {
            return Optional.of(new Answer(
                    chinese ? "当前账号没有查看客户资料的权限，无法在聊天中返回客户信息。请让管理员分配“查看客户”权限。"
                            : "This account does not have permission to view customer details, so customer information cannot be returned in chat. Ask an administrator for the View customers permission.",
                    "customer_directory_no_permission"));
        }

        CustomerDirectoryQuestion query = parsed.get();
        if ("customer_directory".equals(lastIntent)
                && CustomerDirectoryQuestionParser.isBareProjection(question)) {
            CustomerDirectoryQuestion previous = CustomerDirectoryQuestion.fromSlots(lastSlots).orElse(null);
            if (previous != null && !previous.countOnly()) {
                query = new CustomerDirectoryQuestion(
                        query.fields(), previous.mode(), previous.rankBySpend(), previous.search(),
                        previous.presentFields(), previous.absentFields(),
                        previous.anyContactPresent(), previous.anyContactAbsent(),
                        previous.period(), previous.limit(), false, true);
            }
        }
        Optional<CustomerDirectoryGuard.Reason> guard = CustomerDirectoryGuard.check(question, query);
        if (guard.isPresent()) {
            CustomerDirectoryGuard.Reason reason = guard.get();
            log.info("Customer directory question clarified instead of dropping a condition reason={}", reason);
            return Optional.of(new Answer(CustomerDirectoryGuard.message(reason, chinese),
                    reason.fastPathId(), query.toSlots()));
        }
        long outletId = tenant.requireOutletId();
        try {
            ZoneId zone = timezone.zoneForVendor(tenant.vendorId());
            LocalDate today = timezone.today(tenant.vendorId());
            DateRange range = resolveRange(query.period(), today);

            if (query.countOnly()) {
                long count = reader.countProfiles(query, range, zone, tenant.vendorId(), outletId);
                return Optional.of(new Answer(countAnswer(query, count, chinese),
                        "customer_directory_count", query.toSlots()));
            }

            CustomerProfilePage page = reader.findProfiles(
                    query, range, zone, tenant.vendorId(), outletId);
            SalesLinkage linkage = query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS
                    || query.mode() == CustomerDirectoryQuestion.Mode.RECENT_BUYERS
                    ? reader.linkage(tenant.vendorId(), outletId) : null;
            String answer = renderAnswer(query, page, linkage, range, chinese);
            log.info("Customer directory answered mode={} rows={} total={} chinese={}",
                    query.mode(), page.rows().size(), page.totalCount(), chinese);
            return Optional.of(new Answer(answer, "customer_directory", query.toSlots()));
        } catch (DataAccessException failure) {
            log.warn("Customer directory query failed type={} mode={}",
                    failure.getClass().getSimpleName(), query.mode());
            return Optional.of(new Answer(
                    chinese ? "客户资料暂时无法查询，请稍后重试。"
                            : "Customer details are temporarily unavailable. Please try again shortly.",
                    "customer_directory_unavailable"));
        }
    }

    private String renderAnswer(CustomerDirectoryQuestion query, CustomerProfilePage page,
                                SalesLinkage linkage, DateRange range, boolean chinese) {
        if (page.totalCount() == 0) {
            return emptyAnswer(query, range, chinese);
        }

        List<CustomerField> columns = columnsFor(query);
        StringBuilder out = new StringBuilder(intro(query, page, linkage, range, chinese));
        out.append("\n\n");
        if (columns.size() <= TABLE_COLUMN_LIMIT) {
            appendTable(out, columns, page.rows(), chinese);
        } else {
            appendProfiles(out, columns, page.rows(), chinese);
        }
        if (columns.contains(CustomerField.PHONE) || columns.contains(CustomerField.PHONE_LAST4)
                || columns.contains(CustomerField.EMAIL)) {
            out.append("\n");
            out.append(chinese ? "\n为保护客户隐私，手机号和邮箱已脱敏显示。"
                    : "\n\nPhone numbers and email addresses are masked for customer privacy.");
        }
        return out.toString().trim();
    }

    private static List<CustomerField> columnsFor(CustomerDirectoryQuestion query) {
        LinkedHashSet<CustomerField> columns = new LinkedHashSet<>();
        columns.add(CustomerField.NAME);

        EnumSet<CustomerField> selected = query.fields().isEmpty()
                ? EnumSet.noneOf(CustomerField.class) : EnumSet.copyOf(query.fields());
        if (selected.isEmpty()) {
            switch (query.mode()) {
                case TOP_BUYERS -> selected = EnumSet.of(
                        CustomerField.ORDER_COUNT, CustomerField.TOTAL_SPENT, CustomerField.LAST_PURCHASE);
                case RECENT_BUYERS -> selected = EnumSet.of(
                        CustomerField.LAST_PURCHASE, CustomerField.ORDER_COUNT, CustomerField.TOTAL_SPENT);
                case ALL -> selected = EnumSet.of(CustomerField.PHONE, CustomerField.EMAIL);
                case SPECIFIC -> selected = CustomerField.allFields();
            }
        }
        columns.addAll(selected);
        if (query.projectionOnly()) {
            return List.copyOf(columns);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS) {
            columns.add(CustomerField.ORDER_COUNT);
            columns.add(CustomerField.TOTAL_SPENT);
            columns.add(CustomerField.LAST_PURCHASE);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.RECENT_BUYERS) {
            columns.add(CustomerField.LAST_PURCHASE);
        }
        return List.copyOf(columns);
    }

    private static String intro(CustomerDirectoryQuestion query, CustomerProfilePage page,
                                SalesLinkage linkage, DateRange range, boolean chinese) {
        String listed = page.rows().size() < page.totalCount()
                ? (chinese ? "，以下显示前 " + page.rows().size() + " 位"
                : ", showing the first " + page.rows().size())
                : "";
        if (query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS) {
            String metric = query.rankBySpend() ? (chinese ? "销售额" : "sales amount")
                    : (chinese ? "购买笔数" : "completed sales count");
            String intro = chinese
                    ? "统计范围：" + rangeLabel(range, true) + "。仅统计已关联客户账户、已完成且未退款的销售；"
                    + "未关联客户的交易无法归属。按" + metric + "排序，共 " + grouped(page.totalCount())
                    + " 位符合条件的客户" + listed + "。"
                    : "Period: " + rangeLabel(range, false)
                    + ". Only completed, non-refunded sales linked to a customer account are counted; "
                    + "unlinked sales cannot be attributed. Sorted by " + metric + "; "
                    + grouped(page.totalCount()) + " matching customers" + listed + ".";
            return intro + coverageSentence(linkage, chinese);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.RECENT_BUYERS) {
            String recentRange = range == null
                    ? (chinese ? "全部历史（按最近购买日期倒序）" : "all history (newest first)")
                    : rangeLabel(range, chinese);
            String intro = chinese
                    ? "统计范围：" + recentRange + "。以下列出有已完成购买记录的"
                    + "已关联客户；仅统计未退款销售，未关联客户的交易无法归属。共 " + grouped(page.totalCount())
                    + " 位" + listed + "。"
                    : "Period: " + recentRange
                    + ". Customers with completed purchases are listed newest first; only non-refunded sales "
                    + "linked to a customer account are counted and unlinked sales cannot be attributed. "
                    + grouped(page.totalCount()) + " customers" + listed + ".";
            return intro + coverageSentence(linkage, chinese);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.SPECIFIC) {
            return chinese
                    ? "在当前门店找到 " + grouped(page.totalCount()) + " 位匹配“" + query.search() + "”的客户" + listed + "。"
                    : "Found " + grouped(page.totalCount()) + " customers matching \"" + query.search()
                    + "\" in the current store" + listed + ".";
        }
        String conditions = conditionLabel(query, chinese);
        if (chinese) {
            return conditions.isBlank()
                    ? "当前门店共有 " + grouped(page.totalCount()) + " 位客户" + listed + "。"
                    : "当前门店符合条件（" + conditions + "）的客户共 " + grouped(page.totalCount()) + " 位" + listed + "。";
        }
        return conditions.isBlank()
                ? "There are " + grouped(page.totalCount()) + " customers in this store" + listed + "."
                : "There are " + grouped(page.totalCount()) + " customers in this store matching "
                + conditions + listed + ".";
    }

    private static String coverageSentence(SalesLinkage linkage, boolean chinese) {
        if (linkage == null || linkage.completedSales() <= 0) return "";
        return chinese
                ? " 全店共 " + grouped(linkage.completedSales()) + " 笔已完成销售，其中 "
                + grouped(linkage.linkedSales()) + " 笔关联了客户账户（" + grouped(linkage.linkedCustomers())
                + " 位客户）；以下结果仅代表已关联交易。"
                : " The store has " + grouped(linkage.completedSales()) + " completed sales; "
                + grouped(linkage.linkedSales()) + " are linked to customer accounts ("
                + grouped(linkage.linkedCustomers()) + " customers). Results cover only these linked sales.";
    }

    private static String countAnswer(CustomerDirectoryQuestion query, long count, boolean chinese) {
        String conditions = conditionLabel(query, chinese);
        if (chinese) {
            return conditions.isBlank()
                    ? "当前门店共有 " + grouped(count) + " 位客户。"
                    : "当前门店符合条件（" + conditions + "）的客户共 " + grouped(count) + " 位。";
        }
        return conditions.isBlank()
                ? "There are " + grouped(count) + " customers in this store."
                : "There are " + grouped(count) + " customers in this store matching " + conditions + ".";
    }

    private String emptyAnswer(CustomerDirectoryQuestion query, DateRange range, boolean chinese) {
        if (query.mode() == CustomerDirectoryQuestion.Mode.SPECIFIC) {
            return chinese
                    ? "在当前门店没有找到匹配“" + query.search() + "”的客户。可按姓名、编号、公司、手机号或邮箱查找；请检查拼写后重试。"
                    : "No customer in the current store matches \"" + query.search()
                    + "\". Search by name, code, company, phone or email and check the spelling.";
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS
                || query.mode() == CustomerDirectoryQuestion.Mode.RECENT_BUYERS) {
            return chinese
                    ? "统计范围：" + rangeLabel(range, true) + "。没有找到符合条件且已关联客户账户的已完成销售记录；未关联客户的交易无法归属。"
                    : "Period: " + rangeLabel(range, false)
                    + ". No completed sales in this period are linked to a matching customer account; unlinked sales cannot be attributed.";
        }
        String conditions = conditionLabel(query, chinese);
        if (chinese) {
            return conditions.isBlank() ? "当前门店没有找到客户。"
                    : "当前门店没有找到符合条件（" + conditions + "）的客户。";
        }
        return conditions.isBlank() ? "No customers were found in this store."
                : "No customers in this store match " + conditions + ".";
    }

    private static String conditionLabel(CustomerDirectoryQuestion query, boolean chinese) {
        List<String> labels = new ArrayList<>();
        if (query.anyContactPresent()) labels.add(chinese ? "有联系方式" : "has contact details");
        if (query.anyContactAbsent()) labels.add(chinese ? "没有联系方式" : "has no contact details");
        for (CustomerField field : query.presentFields()) {
            labels.add((chinese ? "有" : "has ") + field.label(chinese));
        }
        for (CustomerField field : query.absentFields()) {
            labels.add((chinese ? "没有" : "no ") + field.label(chinese));
        }
        return String.join(chinese ? "、" : "; ", labels);
    }

    private static void appendTable(StringBuilder out, List<CustomerField> columns,
                                    List<CustomerProfile> rows, boolean chinese) {
        out.append("| ");
        out.append(columns.stream().map(field -> cell(field.label(chinese))).reduce((a, b) -> a + " | " + b).orElse(""));
        out.append(" |\n| ");
        out.append(columns.stream().map(field -> "---").reduce((a, b) -> a + " | " + b).orElse(""));
        out.append(" |\n");
        for (CustomerProfile row : rows) {
            out.append("| ");
            List<String> cells = new ArrayList<>();
            for (CustomerField column : columns) {
                cells.add(cell(value(row, column, chinese)));
            }
            out.append(String.join(" | ", cells)).append(" |\n");
        }
    }

    private static void appendProfiles(StringBuilder out, List<CustomerField> columns,
                                       List<CustomerProfile> rows, boolean chinese) {
        List<CustomerField> details = columns.stream().filter(field -> field != CustomerField.NAME).toList();
        for (int index = 0; index < rows.size(); index++) {
            CustomerProfile row = rows.get(index);
            out.append("**").append(index + 1).append(". ").append(cell(value(row, CustomerField.NAME, chinese)))
                    .append("**\n");
            for (CustomerField field : details) {
                String value = formatValue(row, field, chinese);
                if (value != null) {
                    out.append("- ").append(field.label(chinese)).append("：").append(cell(value)).append("\n");
                }
            }
            out.append("\n");
        }
    }

    private static String value(CustomerProfile row, CustomerField field, boolean chinese) {
        String formatted = formatValue(row, field, chinese);
        return formatted == null ? (chinese ? "未登记" : "Not recorded") : formatted;
    }

    private static String formatValue(CustomerProfile row, CustomerField field, boolean chinese) {
        if (field == CustomerField.PHONE_LAST4) {
            return maskedLast4(row.values().get(CustomerField.PHONE));
        }
        return formatValue(field, row.values().get(field), chinese);
    }

    /** Only the last four digits leave the service; the full number is never rendered. */
    private static String maskedLast4(Object raw) {
        if (raw == null) return null;
        List<String> parts = new ArrayList<>();
        if (raw instanceof Iterable<?> values) {
            for (Object value : values) {
                String masked = maskedLast4Value(value == null ? null : value.toString());
                if (masked != null) parts.add(masked);
            }
        } else {
            String masked = maskedLast4Value(raw.toString());
            if (masked != null) parts.add(masked);
        }
        return parts.isEmpty() ? null : String.join(" / ", parts);
    }

    private static String maskedLast4Value(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.trim();
        String digits = cleaned.replaceAll("\\D", "");
        if (digits.length() < 4) return CustomerPiiMask.phone(cleaned);
        return "****" + digits.substring(digits.length() - 4);
    }

    private static String formatValue(CustomerField field, Object raw, boolean chinese) {
        if (raw == null) return null;
        return switch (field) {
            case PHONE -> joinMaskedValues(raw, " / ", false);
            case EMAIL -> joinMaskedValues(raw, chinese ? "；" : "; ", true);
            case ADDRESS -> formatAddresses((Addresses) raw, chinese);
            case BIRTHDAY -> raw instanceof LocalDate date ? date.format(DATE) : raw.toString();
            case ORDER_COUNT -> grouped(((Number) raw).longValue());
            case TOTAL_SPENT, ACCOUNT_LIMIT, CURRENT_OWING -> money((BigDecimal) raw);
            case LOYALTY_POINTS, LOYALTY_RATE -> plainDecimal((BigDecimal) raw);
            case ALLOW_MARKETING_EMAILS -> yesNo((Boolean) raw, chinese);
            case LOYALTY_ENABLED -> chinese ? ((Boolean) raw ? "已启用" : "未启用")
                    : ((Boolean) raw ? "Enabled" : "Disabled");
            case OVERRIDE_CUSTOMER_GROUP, DISABLE_PROMOTIONS, REQUIRE_ORDER_REFERENCE ->
                    yesNo((Boolean) raw, chinese);
            case CREATED_AT, UPDATED_AT -> raw instanceof LocalDateTime time ? time.format(DATE_TIME)
                    : raw.toString();
            case LAST_PURCHASE -> raw instanceof LocalDate date ? date.format(DATE) : raw.toString();
            default -> raw.toString();
        };
    }

    private static String joinMaskedValues(Object raw, String separator, boolean email) {
        if (!(raw instanceof Iterable<?> values)) {
            String single = raw.toString().trim();
            if (single.isEmpty()) return null;
            return email ? CustomerPiiMask.email(single) : CustomerPiiMask.phone(single);
        }
        List<String> nonBlank = new ArrayList<>();
        for (Object value : values) {
            if (value != null && !value.toString().isBlank()) {
                String cleaned = value.toString().trim();
                nonBlank.add(email ? CustomerPiiMask.email(cleaned) : CustomerPiiMask.phone(cleaned));
            }
        }
        return nonBlank.isEmpty() ? null : String.join(separator, nonBlank);
    }

    private static String formatAddresses(Addresses addresses, boolean chinese) {
        String billing = oneLine(addresses.billing());
        String delivery = oneLine(addresses.delivery());
        if (billing == null && delivery == null) return null;
        if (billing != null && delivery != null) {
            if (billing.equals(delivery)) return billing;
            return (chinese ? "账单：" : "Billing: ") + billing
                    + (chinese ? "；送货：" : "; Delivery: ") + delivery;
        }
        return billing != null ? billing : delivery;
    }

    private static String oneLine(Address address) {
        if (address == null) return null;
        List<String> parts = new ArrayList<>();
        for (String part : new String[]{address.line1(), address.line2(), address.suburb(),
                address.postcode(), address.region(), address.country()}) {
            if (part != null && !part.isBlank()) parts.add(part.trim());
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static String money(BigDecimal value) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        String formatted = format.format(value.abs().setScale(2, RoundingMode.HALF_UP));
        return (value.signum() < 0 ? "-" : "") + "A$" + formatted;
    }

    private static String plainDecimal(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0).toPlainString() : stripped.toPlainString();
    }

    private static String yesNo(boolean value, boolean chinese) {
        return chinese ? (value ? "是" : "否") : (value ? "Yes" : "No");
    }

    private static String cell(String value) {
        if (value == null) return "";
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.replace("|", "\\|");
    }

    private static String grouped(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    static DateRange resolveRange(CustomerDirectoryQuestion.Period period, LocalDate today) {
        if (period == null) return null;
        return switch (period.kind()) {
            case TODAY -> new DateRange(today, today);
            case YESTERDAY -> new DateRange(today.minusDays(1), today.minusDays(1));
            case LAST_DAYS -> new DateRange(today.minusDays(Math.max(1, period.amount()) - 1L), today);
            case LAST_WEEKS -> new DateRange(today.minusWeeks(Math.max(1, period.amount())).plusDays(1), today);
            case LAST_MONTHS -> new DateRange(today.minusMonths(Math.max(1, period.amount())).plusDays(1), today);
            case THIS_MONTH -> new DateRange(today.withDayOfMonth(1), today);
            case LAST_MONTH -> new DateRange(today.minusMonths(1).withDayOfMonth(1),
                    today.withDayOfMonth(1).minusDays(1));
            case THIS_YEAR -> new DateRange(today.withDayOfYear(1), today);
            case LAST_YEAR -> new DateRange(today.minusYears(1).withDayOfYear(1),
                    today.withDayOfYear(1).minusDays(1));
        };
    }

    private static String rangeLabel(DateRange range, boolean chinese) {
        if (range == null) return chinese ? "全部历史" : "all time";
        String from = range.from().format(DATE);
        String to = range.to().format(DATE);
        return from.equals(to) ? from : from + (chinese ? " 至 " : " to ") + to;
    }

    public record Answer(String text, String fastPathId, Map<String, String> slots) {
        public Answer {
            slots = slots == null ? Map.of() : Map.copyOf(slots);
        }

        public Answer(String text, String fastPathId) {
            this(text, fastPathId, Map.of());
        }
    }
}
