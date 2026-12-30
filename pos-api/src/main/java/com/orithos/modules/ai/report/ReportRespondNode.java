package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.report.ReportQueryService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Comparator;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

/** Builds report answers while preserving the language of the user's question. */
@Component
public class ReportRespondNode implements NodeAction {

    private static final int STOCK_RESULT_LIMIT = 50;

    private static final Pattern PAYMENT_SHARE_HIGHEST = Pattern.compile(
            "(?is)(?:占比|份额|比例|支付方式|付款方式|payment\\s+method|\\bshare\\b)[^。?!？]{0,12}"
                    + "(?:最高|最大|最多|\\btop\\b|\\bhighest\\b|\\blargest\\b|\\bbiggest\\b)"
                    + "|(?:\\bhighest\\b|\\blargest\\b|\\bbiggest\\b|\\btop\\b)[^。?!？]{0,20}\\bshare\\b");
    private static final Pattern PAYMENT_SHARE_LOWEST = Pattern.compile(
            "(?is)(?:占比|份额|比例|支付方式|付款方式|payment\\s+method|\\bshare\\b)[^。?!？]{0,12}"
                    + "(?:最低|最小|最少|\\blowest\\b|\\bsmallest\\b|\\bleast\\b)"
                    + "|(?:\\blowest\\b|\\bsmallest\\b|\\bleast\\b)[^。?!？]{0,20}\\bshare\\b");

    private final AiReportAuditService auditService;

    public ReportRespondNode(AiReportAuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String intent = ReportGraphState.string(state, "intent");
        String question = ReportGraphState.string(state, "question");
        // The explicit assistant preference is authoritative.  Deterministic
        // reports used to follow only the question script, so an English question
        // with "始终使用简体中文回答" still came back in English.
        boolean chinese = AssistantResponseLanguage.isChinese(
                ReportGraphState.string(state, "response_language"), question);
        String error = ReportGraphState.string(state, "sql_error");
        if (error != null && !error.isBlank()) {
            auditService.record(state);
            return Map.of("answer", messageForError(error, intent, chinese));
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) state.value("report_rows").orElse(List.of());
        Map<String, String> slots = ReportGraphState.slots(state);
        String from = slots.getOrDefault("from", "");
        String to = slots.getOrDefault("to", "");
        String dataStatus = ReportGraphState.string(state, "report_data_status");
        Map<String, Object> result = new java.util.HashMap<>();
        String answer = format(intent, rows, from, to, slots, chinese, question);
        if ("report_stock".equals(intent) && "incomplete".equalsIgnoreCase(dataStatus)
                && rows != null && !rows.isEmpty()) {
            answer += chinese
                    ? " 以上为最后记录的库存数量，当前库存无法确认。"
                    : " This is the last recorded stock; current inventory cannot be confirmed.";
        }
        if ("report_dead_stock".equals(intent) && "incomplete".equalsIgnoreCase(dataStatus)) {
            answer = rows == null || rows.isEmpty()
                    ? (chinese ? "无法确认所选期间是否确实没有滞销商品。" : "I cannot confirm that there were no dead-stock items for the selected period.")
                    : answer;
            answer += chinese
                    ? "销售数据更新时间及完整性无法确认，以上结果需核实。"
                    : " Sales data freshness and completeness could not be confirmed; verify these results.";
        }
        result.put("answer", answer);
        if ("report_stock".equals(intent) && rows != null && !rows.isEmpty()) {
            String dataAsOf = trustedStockDataAsOf(rows);
            if (dataAsOf != null) result.put("report_data_as_of", dataAsOf);
        }
        auditService.record(state);
        return result;
    }

    private String format(String intent, List<Map<String, Object>> rows, String from, String to,
                          Map<String, String> slots, boolean chinese, String question) {
        if (rows == null || rows.isEmpty()) {
            return switch (intent == null ? "" : intent) {
                case "report_stock" -> chinese
                        ? "没有找到匹配库存。请在商品目录核对名称、尝试扫描条码，或打开库存列表浏览。"
                        : "No matching stock found. Check the name in Products, try a barcode, or open Stock list.";
                case "report_aov" -> chinese
                        ? rangeText(from, to, true) + "没有已完成销售记录。数据来源：Orithos POS 报表。"
                        : "No completed sales found for " + rangeText(from, to) + ". Source: Orithos POS report.";
                case "report_dead_stock" -> {
                    if (!chinese) {
                        yield "No dead-stock items found for the selected period."
                                + " Try asking for dead stock last 60 days if you want a wider window.";
                    }
                    String dateRange = chineseDateRange(from, to);
                    yield "所选期间未发现符合条件的滞销商品。"
                            + (dateRange.isBlank() ? "" : "销售统计区间：" + dateRange + "。");
                }
                case "report_stock_value" -> "No on-hand products with a recorded cost were found.";
                case "report_qty" -> slots.getOrDefault("product_name", "").isBlank()
                        ? (chinese ? "所选期间没有匹配的销售数量记录。数据来源：Orithos POS 报表。"
                        : "No matching quantity records were found for " + rangeText(from, to) + ". Source: Orithos POS report.")
                        : (chinese
                        ? rangeText(from, to, true) + "的销售明细中没有找到商品「"
                                + slots.get("product_name") + "」的记录；这不表示商品不存在或库存为零。数据来源：Orithos POS 报表。"
                        : "No sales detail matched product \"" + slots.get("product_name") + "\" for "
                                + rangeText(from, to) + ". This does not establish that the product is missing or out of stock. Source: Orithos POS report.");
                case "report_top_category" -> chinese
                        ? "所选期间没有已完成销售记录，暂时无法比较品类销量。"
                        : "No completed sales were recorded for that period, so category sales cannot be ranked.";
                case "report_top_category_revenue" -> chinese
                        ? "所选期间没有已完成销售记录，暂时无法比较品类销售额。"
                        : "No completed sales were recorded for that period, so category revenue cannot be ranked.";
                case "report_top_product" -> {
                    String category = slots.get("category");
                    yield chinese
                            ? category == null || category.isBlank()
                            ? "所选期间没有已完成销售记录，暂时无法比较单品销量。"
                            : "所选期间没有找到「" + category + "」商品的已完成销售记录，暂时无法比较该品类销量。"
                            : category == null || category.isBlank()
                            ? "No completed sales were recorded for that period, so product sales cannot be ranked."
                            : "No completed sales were recorded for products in \"" + category
                            + "\" during that period, so this category cannot be ranked.";
                }
                case "report_top_product_revenue" -> {
                    String category = slots.get("category");
                    String product = slots.get("product_name");
                    yield product != null && !product.isBlank() && productScopeIsSpecific(slots)
                            ? (chinese
                                ? rangeText(from, to, true) + "没有找到商品「" + product
                                        + "」的已完成销售记录；这不表示该商品不存在或库存为零。数据来源：Orithos POS 报表。"
                                : "No completed sales matched product \"" + product + "\" for "
                                        + rangeText(from, to)
                                        + ". This does not establish that the product is missing or out of stock. Source: Orithos POS report.")
                            : chinese
                            ? category == null || category.isBlank()
                            ? "所选期间没有已完成销售记录，暂时无法比较单品销售额。"
                            : "所选期间没有找到「" + category + "」商品的已完成销售记录，暂时无法比较该品类销售额。"
                            : category == null || category.isBlank()
                            ? "No completed sales were recorded for that period, so product revenue cannot be ranked."
                            : "No completed sales were recorded for products in \"" + category
                            + "\" during that period, so this category's revenue cannot be ranked.";
                }
                case "report_top_product_profit", "report_top_product_margin" -> chinese
                        ? "所选期间没有可排名的商品毛利数据。"
                        : "No product gross-profit data was available to rank for that period.";
                case "report_sales_adjustments" -> chinese
                        ? "所选期间没有已报告的退款或折扣销售调整。"
                        : "No reported refund or discount adjustments were found for that period.";
                case "report_payment_mix" -> chinese
                        ? "所选期间没有已完成的支付记录可汇总。"
                        : "No completed payment records were available to summarise for that period.";
                case "report_register_closures" -> chinese
                        ? "所选期间没有已记录的关班现金对账。"
                        : "No recorded register close reconciliations were found for that period.";
                case "report_inventory_health" -> chinese
                        ? "当前没有可用于库存健康汇总的活跃跟踪库存商品。"
                        : "No active tracked products were available for an inventory health summary.";
                case "report_purchase_summary" -> chinese
                        ? "所选期间没有已收货或部分收货的原生采购订单。这不代表没有下过采购单或没有现金支出；未收或未同步映射的订单不在此汇总内。"
                        : "No received or partially received native purchase orders were found for that period. This does not mean no purchase orders or cash payments existed; open or unmapped orders are not included.";
                case "report_customer_owing_summary" -> chinese
                        ? "当前没有客户账户余额记录。"
                        : "No customer account balance records were found.";
                case "report_cost_coverage" -> chinese
                        ? "当前没有活跃且跟踪库存的商品可用于成本覆盖统计。"
                        : "There are no active stock-tracked products available for cost coverage.";
                case "report_sales_by_day" -> chinese
                        ? "所选期间没有已记录的按日销售数据。"
                        : "No recorded daily sales were found for that period.";
                default -> {
                    String category = slots.get("category");
                    boolean categoryScoped = "report_sales".equals(intent)
                            && category != null && !category.isBlank();
                    if (categoryScoped) {
                        yield chinese
                                ? rangeText(from, to, true) + "「" + category
                                        + "」类商品没有已完成销售记录。数据来源：Orithos POS 报表。"
                                : "No completed sales were recorded for products in \"" + category
                                        + "\" for " + rangeText(from, to) + ". Source: Orithos POS report.";
                    }
                    yield "report_sales".equals(intent) && chinese
                            ? rangeText(from, to, true) + "没有已完成销售记录。数据来源：Orithos POS 报表。"
                            : "No completed sales found for " + rangeText(from, to)
                                    + ". Try a wider range — for example ask: sales last 7 days"
                                    + (from != null && !from.isBlank() && from.equals(to)
                                    ? ", or yesterday / last week."
                                    : ".");
                }
            };
        }
        return switch (intent == null ? "" : intent) {
            case "report_sales" -> rows.get(0).containsKey("grossProfit")
                    || Boolean.TRUE.equals(rows.get(0).get("comparison"))
                    ? formatAuthoritativeSales(rows.get(0), from, to, chinese, question)
                    : (slots.get("category") != null && !slots.get("category").isBlank()
                    ? formatSalesSeries(rows, from, to, slots.get("category"), chinese)
                    : formatSeries(rows, "sales", "Sales", from, to));
            case "report_aov" -> formatAov(rows.get(0), from, to, chinese);
            case "report_stock" -> formatStock(rows, slots.get("query"), chinese);
            case "report_stock_summary" -> formatStockSummary(rows.get(0), chinese);
            case "report_dead_stock" -> formatDead(rows, slots.getOrDefault("days", "30"), from, to, chinese,
                    slots.get("category"));
            case "report_stock_value" -> formatStockValue(rows, chinese);
            case "report_qty" -> formatQuantitySeries(
                    rows, from, to, slots.get("product_name"), slots.get("category"), chinese);
            case "report_top_category" -> formatTopCategories(rows, from, to, chinese);
            case "report_top_category_revenue" -> formatTopCategoriesByRevenue(rows, from, to, chinese);
            case "report_top_product" -> formatTopProducts(rows, from, to, slots, chinese, question);
            case "report_top_product_revenue" ->
                    formatTopProductsByRevenue(rows, from, to, slots, chinese, question);
            case "report_top_product_profit" ->
                    formatProductProfit(rows, from, to, chinese, question, false);
            case "report_top_product_margin" ->
                    formatProductProfit(rows, from, to, chinese, question, true);
            case "report_sales_adjustments" -> formatSalesAdjustments(rows.get(0), from, to, chinese);
            case "report_payment_mix" -> formatPaymentMix(rows, from, to, chinese, question);
            case "report_register_closures" -> formatRegisterClosures(rows, from, to, chinese);
            case "report_inventory_health" -> formatInventoryHealth(rows.get(0), chinese);
            case "report_purchase_summary" -> formatPurchaseSummary(rows, from, to, chinese);
            case "report_customer_owing_summary" -> formatCustomerOwing(rows.get(0), chinese);
            case "report_cost_coverage" -> formatCostCoverage(rows.get(0), chinese);
            case "report_sales_by_day" -> formatSalesByDay(rows, from, to, question, chinese);
            case "report_adhoc" -> formatAdhoc(rows, from, to, chinese);
            default -> formatSeries(rows, "sales", "Sales", from, to);
        };
    }

    private String formatSalesAdjustments(Map<String, Object> row, String from, String to, boolean chinese) {
        BigDecimal netSales = ReportQueryService.toDecimal(row.get("netSalesInclGst"));
        BigDecimal grossSales = ReportQueryService.toDecimal(row.get("grossSales"));
        BigDecimal refunds = ReportQueryService.toDecimal(row.get("refunds"));
        BigDecimal discounts = ReportQueryService.toDecimal(row.get("discount"));
        long refundCount = ReportQueryService.toDecimal(row.get("refundTransactions")).longValue();
        long transactions = ReportQueryService.toDecimal(row.get("transactions")).longValue();
        if (chinese) {
            return rangeText(from, to, true) + "销售调整汇总：净销售额（含 GST、退款后）AUD " + money(netSales)
                    + "；退款前销售额 AUD " + money(grossSales) + "；退款 AUD " + money(refunds)
                    + "（" + refundCount + " 笔）；折扣净变动 AUD " + money(discounts)
                    + (discounts.signum() < 0 ? "（负数表示退款/冲回）" : "")
                    + "；销售交易 " + transactions + " 笔。退款已按负向销售从净额冲回。"
                    + "折扣净变动来自销售记录，不是优惠券/促销归因。数据来源：Orithos POS 已报告销售账本。";
        }
        return "Sales adjustments for " + rangeText(from, to) + ": net sales including GST after refunds AUD "
                + money(netSales) + "; gross sales before refunds AUD " + money(grossSales) + "; refunds AUD "
                + money(refunds) + " across " + refundCount + " transactions; net discount movement AUD " + money(discounts)
                + "; " + transactions + " sale transactions. Refunds are already included as negative sales in net sales. "
                + "Net discount movement comes from recorded sale rows, not promotion attribution. Source: reported Orithos POS sales ledger.";
    }

    private String formatPaymentMix(List<Map<String, Object>> rows, String from, String to, boolean chinese,
                                    String question) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) total = total.add(ReportQueryService.toDecimal(row.get("amount")));
        StringBuilder answer = new StringBuilder();
        String q = question == null ? "" : question;
        boolean askHighest = PAYMENT_SHARE_HIGHEST.matcher(q).find();
        boolean askLowest = !askHighest && PAYMENT_SHARE_LOWEST.matcher(q).find();
        if ((askHighest || askLowest) && total.signum() != 0 && !rows.isEmpty()) {
            Map<String, Object> chosen = rows.get(0);
            BigDecimal chosenAmount = ReportQueryService.toDecimal(chosen.get("amount"));
            for (Map<String, Object> row : rows) {
                BigDecimal amount = ReportQueryService.toDecimal(row.get("amount"));
                int cmp = amount.compareTo(chosenAmount);
                if ((askHighest && cmp > 0) || (askLowest && cmp < 0)) {
                    chosen = row;
                    chosenAmount = amount;
                }
            }
            String chosenShare = chosenAmount.multiply(new BigDecimal("100"))
                    .divide(total, 1, RoundingMode.HALF_UP).toPlainString() + "%";
            String chosenMethod = String.valueOf(chosen.getOrDefault("payment_method", "Unknown"));
            answer.append(chinese
                    ? "占比" + (askHighest ? "最高" : "最低") + "的是 " + chosenMethod + "：AUD " + money(chosenAmount)
                        + "（占已记录支付金额的 " + chosenShare + "）。\n"
                    : "The " + (askHighest ? "highest" : "lowest") + " payment share is " + chosenMethod
                        + ": AUD " + money(chosenAmount) + " (" + chosenShare + " of recorded payments).\n");
        }
        answer.append(chinese
                ? rangeText(from, to, true) + "按支付方式的已记录成交金额（含退款负数）："
                : "Recorded sale tender amounts by payment method for " + rangeText(from, to) + " (refunds negative):");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            BigDecimal amount = ReportQueryService.toDecimal(row.get("amount"));
            String share = total.signum() == 0 ? "—"
                    : amount.multiply(new BigDecimal("100")).divide(total, 1, RoundingMode.HALF_UP).toPlainString() + "%";
            answer.append("\n").append(i + 1).append(". ")
                    .append(String.valueOf(row.getOrDefault("payment_method", "Unknown")))
                    .append(chinese ? "：AUD " : ": AUD ").append(money(amount))
                    .append(chinese ? "（占比 " : " (").append(share).append(chinese ? "）" : " share)");
        }
        answer.append(chinese
                ? "\n合计 AUD " + money(total) + "。一单可拆分多种支付，因此支付笔数或涉及订单数不等于销售交易数；"
                    + "金额不含现金取现和找零，不是银行结算金额或支付手续费。数据来源：Orithos POS 已完成支付记录。"
                : "\nTotal AUD " + money(total) + ". A sale can be split across payment methods, so payment rows or linked sales are not transaction counts; "
                    + "cash-out and change are excluded, and this is not a bank settlement or fee total. Source: completed Orithos POS payment records.");
        Object ledgerSalesRaw = rows.get(0).get("ledgerSalesInclGst");
        Object varianceRaw = rows.get(0).get("unreconciledAmount");
        if (ledgerSalesRaw != null && varianceRaw != null) {
            BigDecimal ledgerSales = ReportQueryService.toDecimal(ledgerSalesRaw);
            BigDecimal variance = ReportQueryService.toDecimal(varianceRaw);
            if (variance.abs().compareTo(new BigDecimal("0.01")) > 0) {
                answer.append(chinese
                        ? "\n核对：同一期间报表净销售额（含 GST）为 AUD " + money(ledgerSales)
                            + "，支付记录合计" + (variance.signum() > 0 ? "少 " : "多 ")
                            + "AUD " + money(variance.abs())
                            + "。因此以上只覆盖已记录的支付明细，不能当作全店销售的完整构成；请核查缺少支付记录或舍入差异。"
                        : "\nReconciliation: reported net sales including GST for the same period were AUD "
                            + money(ledgerSales) + "; recorded payments are AUD " + money(variance.abs())
                            + (variance.signum() > 0 ? " lower" : " higher")
                            + ". These percentages therefore cover recorded payment details only, not the complete composition of store sales; review missing payment rows or rounding.");
            }
        }
        return answer.toString();
    }

    private String formatRegisterClosures(List<Map<String, Object>> rows, String from, String to, boolean chinese) {
        BigDecimal expected = BigDecimal.ZERO;
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal variance = BigDecimal.ZERO;
        int incomplete = 0;
        java.util.List<Map<String, Object>> differences = new java.util.ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (Boolean.FALSE.equals(row.get("data_complete"))) incomplete++;
            expected = expected.add(ReportQueryService.toDecimal(row.get("expected")));
            received = received.add(ReportQueryService.toDecimal(row.get("received")));
            BigDecimal rowVariance = ReportQueryService.toDecimal(row.get("variance"));
            variance = variance.add(rowVariance);
            if (rowVariance.abs().compareTo(new BigDecimal("0.01")) >= 0) differences.add(row);
        }
        differences.sort((left, right) -> ReportQueryService.toDecimal(right.get("variance")).abs()
                .compareTo(ReportQueryService.toDecimal(left.get("variance")).abs()));
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + "关班现金对账：" + rows.size() + " 个已记录班次，"
                    + "应有合计 AUD " + money(expected) + "，实点合计 AUD " + money(received)
                    + "，差异（实点−应有）AUD " + money(variance) + "。"
                : "Register close reconciliation for " + rangeText(from, to) + ": " + rows.size()
                    + " recorded closure(s), expected total AUD " + money(expected)
                    + ", counted total AUD " + money(received)
                    + ", variance (counted minus expected) AUD " + money(variance) + ".");
        if (differences.isEmpty()) {
            answer.append(chinese ? "未发现金额差异。" : " No monetary differences were found.");
        } else {
            answer.append(chinese ? "有差异的班次（最多 5 个）：" : " Closures with a difference (up to 5):");
            for (int i = 0; i < Math.min(5, differences.size()); i++) {
                Map<String, Object> row = differences.get(i);
                String closedRaw = String.valueOf(row.getOrDefault("closed_at", ""));
                String closed = closedRaw.length() >= 10 ? closedRaw.substring(0, 10) : closedRaw;
                Object registerName = row.get("register_name");
                String register = registerName == null || String.valueOf(registerName).isBlank()
                        ? "Register #" + row.get("register_id") : String.valueOf(registerName);
                answer.append("\n- ").append(closed).append(" ").append(register)
                        .append(chinese ? "：应有 AUD " : ": expected AUD ").append(money(ReportQueryService.toDecimal(row.get("expected"))))
                        .append(chinese ? "，实点 AUD " : ", counted AUD ").append(money(ReportQueryService.toDecimal(row.get("received"))))
                        .append(chinese ? "，差异 AUD " : ", variance AUD ").append(money(ReportQueryService.toDecimal(row.get("variance"))));
            }
        }
        if (incomplete > 0) {
            answer.append(chinese
                    ? " 另有 " + incomplete + " 个班次的金额字段不完整；合计只含已记录字段，请核对原始关班记录。"
                    : " " + incomplete + " closure(s) had incomplete amount fields; totals only include recorded fields and need checking.");
        }
        answer.append(chinese
                ? " 口径：差异=实点−应有，来自已保存关班记录；应有/实点总额含备用金及非现金方式。这不是当前在班现金或实时钱箱余额，也不使用班次交易数字段。数据来源：Orithos POS 关班记录。"
                : " Variance is counted minus expected from saved closure records; expected/counted totals include the opening float and non-cash methods. "
                    + "This is not the current live drawer or open-session cash, and the closure transaction-count field is not used. Source: Orithos POS register closure records.");
        return answer.toString();
    }

    private String formatInventoryHealth(Map<String, Object> row, boolean chinese) {
        long tracked = ReportQueryService.toDecimal(row.get("trackedSkus")).longValue();
        long positive = ReportQueryService.toDecimal(row.get("positiveSkus")).longValue();
        long negative = ReportQueryService.toDecimal(row.get("negativeSkus")).longValue();
        long zeroRecorded = ReportQueryService.toDecimal(row.get("zeroRecordedSkus")).longValue();
        long missingRows = ReportQueryService.toDecimal(row.get("missingInventoryRows")).longValue();
        String positiveUnits = ReportQueryService.toDecimal(row.get("positiveUnits")).stripTrailingZeros().toPlainString();
        String negativeUnits = ReportQueryService.toDecimal(row.get("negativeUnits")).stripTrailingZeros().toPlainString();
        if (chinese) {
            return "当前库存健康概况（活跃且跟踪库存的 " + tracked + " 个 SKU）："
                    + "有正库存 " + positive + " 个，合计 " + positiveUnits + " 件；"
                    + "负库存 " + negative + " 个，合计 " + negativeUnits + " 件；"
                    + "有库存记录且数量为 0 的 " + zeroRecorded + " 个；"
                    + (missingRows > 0
                        ? "另有 " + missingRows + " 个缺少库存记录，未按 0 或零库存计算。"
                        : "所有跟踪库存的商品都有库存记录。")
                    + "负库存属于数据异常；零库存只表示已有记录数量为 0，不等于应补货或停售。"
                    + "此结果不含库存金额、在途订单或补货建议。数据来源：Orithos POS 当前库存快照。";
        }
        return "Inventory health for " + tracked + " active tracked SKUs: " + positive
                + " have positive stock (" + positiveUnits + " units total); " + negative
                + " have negative stock (" + negativeUnits + " units); " + zeroRecorded
                + " have a recorded zero quantity; "
                + (missingRows > 0
                    ? missingRows + " have no inventory row and are not treated as zero."
                    : "all tracked products have an inventory record.")
                + " Negative stock is a data anomaly. A recorded zero does not by itself mean replenish or discontinue. "
                + "This summary excludes inventory value, purchase-in-transit and replenishment advice. Source: current Orithos POS stock snapshot.";
    }

    private String formatPurchaseSummary(List<Map<String, Object>> rows, String from, String to, boolean chinese) {
        BigDecimal totalCost = ReportQueryService.toDecimal(rows.get(0).get("purchaseTotalCost"));
        long totalOrders = ReportQueryService.toDecimal(rows.get(0).get("purchaseTotalOrders")).longValue();
        int suppliers = (int) ReportQueryService.toDecimal(rows.get(0).get("supplierCount")).longValue();
        boolean feesAvailable = Boolean.TRUE.equals(rows.get(0).get("feesAvailable"));
        boolean freightAvailable = Boolean.TRUE.equals(rows.get(0).get("freightAvailable"));
        List<Map<String, Object>> sorted = new java.util.ArrayList<>(rows);
        sorted.sort((left, right) -> ReportQueryService.toDecimal(right.get("totalCost"))
                .compareTo(ReportQueryService.toDecimal(left.get("totalCost"))));
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + "已收货采购订单成本（仅原生账本，按订单日期）：共 " + totalOrders
                    + " 张、涉及 " + suppliers + " 个供应商，记录成本合计 AUD " + money(totalCost) + "。"
                : "Received purchase-order cost for " + rangeText(from, to) + " (native ledger, by order date): "
                    + totalOrders + " order(s) across " + suppliers + " supplier(s), recorded cost total AUD "
                    + money(totalCost) + ".");
        int n = Math.min(5, sorted.size());
        if (n > 0) {
            answer.append(chinese ? "\n按供应商（最多 5 个）：" : "\nBy supplier (up to 5):");
            for (int i = 0; i < n; i++) {
                Map<String, Object> row = sorted.get(i);
                String name = row.get("name") == null ? "Unknown supplier" : String.valueOf(row.get("name"));
                long orders = ReportQueryService.toDecimal(row.get("orderCount")).longValue();
                answer.append("\n").append(i + 1).append(". ").append(name).append(chinese ? "：AUD " : ": AUD ")
                        .append(money(ReportQueryService.toDecimal(row.get("totalCost"))))
                        .append(chinese ? "，" + orders + " 张订单" : ", " + orders + " order(s)");
            }
        }
        answer.append(chinese
                ? "\n口径：仅含原生账本中已收货/部分收货的 ORDER，按订单日期；记录成本为采购单记录值，不另加减费用或税。"
                    + (feesAvailable ? "" : "费用字段未完整记录。")
                    + (freightAvailable ? "" : "运费字段未完整记录。")
                    + "这不是现金付款、应付账款、未收/在途订单或 Shopfront 全量采购支出，也不用于重算商品成本。"
                    + "数据来源：Orithos POS 原生采购账本。"
                : "\nBasis: native-ledger ORDER rows in RECEIVED or PARTIALLY_RECEIVED status, by order date; recorded cost is the order's recorded value with no extra fee or tax adjustment. "
                    + (feesAvailable ? "" : "Fee fields are not complete. ")
                    + (freightAvailable ? "" : "Freight fields are not complete. ")
                    + "This is not cash paid, accounts payable, open/in-transit orders or the full Shopfront purchase spend, and is not used to recalculate product cost. Source: native Orithos purchase ledger.");
        return answer.toString();
    }

    private String formatCustomerOwing(Map<String, Object> row, boolean chinese) {
        long customers = ReportQueryService.toDecimal(row.get("customerCount")).longValue();
        long owingCustomers = ReportQueryService.toDecimal(row.get("positiveOwingCustomers")).longValue();
        long negativeCustomers = ReportQueryService.toDecimal(row.get("negativeBalanceCustomers")).longValue();
        BigDecimal owing = ReportQueryService.toDecimal(row.get("positiveOwingTotal"));
        BigDecimal credits = ReportQueryService.toDecimal(row.get("negativeBalanceTotal"));
        if (chinese) {
            return "当前门店客户账户余额：共 " + customers + " 位客户，其中当前欠款为正的 " + owingCustomers
                    + " 位，正向余额合计 AUD " + money(owing) + "；负余额账户 " + negativeCustomers
                    + " 位，合计 AUD " + money(credits) + "。这是客户账面 current_owing 的汇总，"
                    + "不是已验证可收回的应收账款，不含账龄或坏账；客户记录中可能包含内部/记账账户，"
                    + "因此不会把它直接称为外部客户欠款。单客户余额可在 Customers 或客户目录按权限查看。"
                    + "数据来源：Orithos POS 客户账户余额。";
        }
        return "Current customer account balances: " + customers + " customer records; " + owingCustomers
                + " have a positive balance totalling AUD " + money(owing) + "; " + negativeCustomers
                + " have a negative balance totalling AUD " + money(credits) + ". This is a summary of the "
                + "current_owing account field, not verified collectable receivables and not an ageing or bad-debt report. "
                + "Customer records may include internal/bookkeeping accounts, so this is not presented as external customer debt. "
                + "View individual balances in Customers or the customer directory with permission. Source: Orithos POS customer account balances.";
    }

    private String formatCostCoverage(Map<String, Object> row, boolean chinese) {
        long active = ReportQueryService.toDecimal(row.get("activeTracked")).longValue();
        long withCost = ReportQueryService.toDecimal(row.get("withCost")).longValue();
        long missing = ReportQueryService.toDecimal(row.get("missingCost")).longValue();
        if (active == 0) {
            return chinese ? "当前没有活跃且跟踪库存的商品可用于成本覆盖统计。"
                    : "There are no active stock-tracked products available for cost coverage.";
        }
        Object coverageValue = row.get("coveragePercent");
        String coverage = coverageValue == null ? "n/a" : ReportQueryService.toDecimal(coverageValue).toPlainString() + "%";
        List<String> names = new java.util.ArrayList<>();
        if (row.get("missingProducts") instanceof List<?> list) {
            for (Object value : list) if (value != null) names.add(String.valueOf(value));
        }
        StringBuilder answer = new StringBuilder(chinese
                ? "当前活跃且跟踪库存的 " + active + " 个商品中，有可用单位成本 " + withCost + " 个、缺成本 " + missing
                    + " 个，成本覆盖率 " + coverage + "。"
                : "Of " + active + " active stock-tracked products, " + withCost + " have a usable unit cost and "
                    + missing + " are missing cost; coverage is " + coverage + ".");
        if (!names.isEmpty()) {
            answer.append(chinese ? "\n缺成本商品（最多列 10 个）：" : "\nProducts missing cost (up to 10):");
            for (String name : names) answer.append(chinese ? "\n- " + name : "\n- " + name);
            if (missing > names.size()) answer.append(chinese
                    ? "\n其余 " + (missing - names.size()) + " 个未在聊天中列出。"
                    : "\nThe remaining " + (missing - names.size()) + " are not listed in chat.");
        }
        answer.append(chinese
                ? "\n口径：当前活跃且跟踪库存商品，按 landed cost、平均成本、成本或目录成本依次回退；这是当前成本字段的覆盖情况，不是历史销售行成本快照的缺口审计，也不能证明已记录成本准确。"
                    + "缺成本会限制毛利和库存价值核算，但本回答不能说明某一历史销售行是否缺成本。"
                    + "数据来源：Orithos POS 当前商品成本。"
                : "\nBasis: active stock-tracked products, using a fallback of landed cost, average cost, cost or catalogue cost. This is current-field coverage, not an audit of historical sale-line cost snapshots and not proof that recorded costs are accurate. Missing cost limits gross-profit and inventory-value calculations, but this answer does not establish which historical sale line lacks a cost. Source: current Orithos POS product costs.");
        return answer.toString();
    }

    private String formatSalesByDay(List<Map<String, Object>> rows, String from, String to,
                                    String question, boolean chinese) {
        List<Map<String, Object>> sorted = new java.util.ArrayList<>(rows);
        sorted.sort(Comparator.comparing(row -> String.valueOf(row.get("date"))));
        Map<String, Object> best = sorted.stream()
                .max(Comparator.comparing(row -> ReportQueryService.toDecimal(row.get("revenue")))).orElseThrow();
        Map<String, Object> worst = sorted.stream()
                .min(Comparator.comparing(row -> ReportQueryService.toDecimal(row.get("revenue")))).orElseThrow();
        BigDecimal total = sorted.stream().map(row -> ReportQueryService.toDecimal(row.get("revenue")))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        boolean asksTrend = q.matches("(?is).*(每天|每日|逐日|按天|按日|趋势|daily|day[- ]by[- ]day|trend|by day|each day).*");
        StringBuilder out = new StringBuilder(chinese
                ? rangeText(from, to, true) + "有记录的营业日 " + sorted.size() + " 天，日营业额合计 AUD "
                    + money(total) + "（含 GST、退款后）。"
                    + "\n最高：" + best.get("date") + "，AUD " + money(ReportQueryService.toDecimal(best.get("revenue")))
                    + "（" + ReportQueryService.toDecimal(best.get("transaction_count")).longValue() + " 笔销售交易）。"
                    + "\n最低：" + worst.get("date") + "，AUD " + money(ReportQueryService.toDecimal(worst.get("revenue")))
                    + "（" + ReportQueryService.toDecimal(worst.get("transaction_count")).longValue() + " 笔销售交易）。"
                : "For " + rangeText(from, to) + ", " + sorted.size() + " recorded trading day(s) total AUD "
                    + money(total) + " in daily revenue (GST-inclusive, after refunds)."
                    + "\nHighest: " + best.get("date") + ", AUD " + money(ReportQueryService.toDecimal(best.get("revenue")))
                    + " (" + ReportQueryService.toDecimal(best.get("transaction_count")).longValue() + " sales transaction(s))."
                    + "\nLowest: " + worst.get("date") + ", AUD " + money(ReportQueryService.toDecimal(worst.get("revenue")))
                    + " (" + ReportQueryService.toDecimal(worst.get("transaction_count")).longValue() + " sales transaction(s)).");
        if (asksTrend) {
            int show = Math.min(31, sorted.size());
            List<Map<String, Object>> selected = sorted.subList(sorted.size() - show, sorted.size());
            out.append(chinese ? "\n按日期（最近 " + show + " 个有销售记录的营业日）：" : "\nBy date (latest " + show + " recorded trading days):");
            for (Map<String, Object> row : selected) {
                out.append(chinese
                        ? "\n- " + row.get("date") + "：AUD " + money(ReportQueryService.toDecimal(row.get("revenue")))
                            + "（" + ReportQueryService.toDecimal(row.get("transaction_count")).longValue() + " 笔）"
                        : "\n- " + row.get("date") + ": AUD " + money(ReportQueryService.toDecimal(row.get("revenue")))
                            + " (" + ReportQueryService.toDecimal(row.get("transaction_count")).longValue() + " transaction(s))");
            }
            if (sorted.size() > show) out.append(chinese
                    ? "\n其余 " + (sorted.size() - show) + " 个较早营业日未在聊天中列出。"
                    : "\nThe earlier " + (sorted.size() - show) + " trading day(s) are not listed in chat.");
        }
        out.append(chinese
                ? "\n口径：仅列已记录销售（含退款/冲回）的营业日，按门店当地日期；没有销售记录的日期不等同于停业；未按小时拆分。"
                    + "数据来源：Orithos POS 原生销售账本。"
                : "\nBasis: only business days with recorded sales/refunds, using the store's local date; a date with no recorded sales is not proof the store was closed. No hourly split. Source: native Orithos sales ledger.");
        return out.toString();
    }

    private String formatStockSummary(Map<String, Object> row, boolean chinese) {
        String units = ReportQueryService.toDecimal(row.get("positiveUnits")).stripTrailingZeros().toPlainString();
        String positiveSkus = ReportQueryService.toDecimal(row.get("positiveSkus")).stripTrailingZeros().toPlainString();
        String negativeSkus = ReportQueryService.toDecimal(row.get("negativeSkus")).stripTrailingZeros().toPlainString();
        String totalSkus = ReportQueryService.toDecimal(row.get("totalSkus")).stripTrailingZeros().toPlainString();
        if (chinese) {
            return "当前有正库存 " + units + " 件，涉及 " + positiveSkus + " 个商品；"
                    + totalSkus + " 个有效商品中有 " + negativeSkus + " 个商品库存为负。"
                    + ("0".equals(negativeSkus) ? "" : "负库存属于数据异常，建议核查库存记录。")
                    + "数据来源：Orithos POS 当前门店库存；库存更新时间未提供，建议核实。";
        }
        return "Current positive on-hand stock is " + units + " units across " + positiveSkus
                + " products. " + negativeSkus + " of " + totalSkus + " active products have negative stock."
                + ("0".equals(negativeSkus) ? "" : " Negative stock is an anomaly; review the inventory records.")
                + " Source: Orithos POS inventory for the current store. Inventory update time is unavailable; verify the snapshot.";
    }

    private String formatAuthoritativeSales(Map<String, Object> row, String from, String to, boolean chinese,
                                            String question) {
        if (Boolean.TRUE.equals(row.get("comparison"))) return formatSalesComparison(row, chinese);
        BigDecimal sales = ReportQueryService.toDecimal(row.get("sales"));
        if (ReportQueryService.toDecimal(row.get("transactions")).signum() == 0) {
            BigDecimal refunds = ReportQueryService.toDecimal(row.get("refunds"));
            if (refunds.signum() > 0) {
                String refundCount = positiveCount(row.get("refundTransactions"));
                return chinese
                        ? rangeText(from, to, true) + "没有已完成销售交易；退款 AUD " + money(refunds)
                                + (refundCount.isEmpty() ? "" : "，共 " + refundCount + " 笔")
                                + "，净营业额 AUD " + money(sales) + "。数据来源：Orithos POS 报表。"
                        : "No completed sale transactions were recorded for " + rangeText(from, to)
                                + "; AUD " + money(refunds) + " in refunds"
                                + (refundCount.isEmpty() ? "" : " across " + refundCount
                                        + ("1".equals(refundCount) ? " refund transaction" : " refund transactions"))
                                + " resulted in net sales of AUD " + money(sales)
                                + ". Source: Orithos POS report.";
            }
            return chinese ? rangeText(from, to, true) + "没有已完成销售记录。数据来源：Orithos POS 报表。"
                    : "No completed sales found for " + rangeText(from, to) + ". Source: Orithos POS report.";
        }
        Object profit = row.get("grossProfit");
        String range = rangeText(from, to, chinese);
        String refundDisclosure = refundDisclosure(row, chinese);
        String transactionCount = ReportAdhocRouter.includeSalesTransactionCount(question)
                ? transactionCountDisclosure(row, chinese) : "";
        String normalizedQuestion = question == null ? "" : question.toLowerCase(Locale.ROOT);
        String compactQuestion = normalizedQuestion.replaceAll("\\s+", "");
        boolean asksGstInclusiveSales = normalizedQuestion.contains("including gst")
                || normalizedQuestion.contains("including goods and services tax")
                || normalizedQuestion.matches("(?s).*\\bincl\\.?\\s*gst.*")
                || normalizedQuestion.matches("(?s).*\\binc\\.?\\s*gst.*")
                || compactQuestion.contains("含gst") || compactQuestion.contains("包含gst")
                || compactQuestion.contains("含商品及服务税") || compactQuestion.contains("包含商品及服务税");
        String gstBasisDisclosure = asksGstInclusiveSales
                ? (chinese ? "（销售额含 GST）" : " (sales include GST)")
                : "";
        if (Boolean.FALSE.equals(row.get("costAvailable")) || profit == null
                || profit.toString().isBlank()) {
            if ("permission".equals(row.get("profitUnavailableReason"))) {
                return chinese
                        ? range + "营业额 AUD " + money(sales) + refundDisclosure + gstBasisDisclosure + transactionCount + "；毛利暂不可用，因为当前账号没有查看成本数据的权限。数据来源：Orithos POS 报表。"
                        : "Sales for " + range + " were AUD " + money(sales)
                            + refundDisclosure
                            + gstBasisDisclosure
                            + transactionCount
                            + "; gross profit is unavailable because your account cannot view cost data. Source: Orithos POS report.";
            }
            if ("tax".equals(row.get("profitUnavailableReason"))) {
                return chinese
                        ? range + "营业额 AUD " + money(sales) + refundDisclosure + gstBasisDisclosure + transactionCount + "；毛利暂不可用，销售税额数据不完整。数据来源：Orithos POS 报表。"
                        : "Sales for " + range + " were AUD " + money(sales)
                            + refundDisclosure
                            + gstBasisDisclosure
                            + transactionCount
                            + "; gross profit is unavailable because sale tax data is incomplete. Source: Orithos POS report.";
            }
            return chinese
                    ? range + "营业额 AUD " + money(sales) + refundDisclosure + gstBasisDisclosure + transactionCount + "；毛利暂不可用，销售成本数据不完整。数据来源：Orithos POS 报表。"
                    : "Sales for " + range + " were AUD " + money(sales)
                        + refundDisclosure
                        + gstBasisDisclosure
                        + transactionCount
                        + "; gross profit is unavailable because sale cost data is incomplete. Source: Orithos POS report.";
        }
        String profitText = money(ReportQueryService.toDecimal(profit));
        return chinese
                ? range + "营业额 AUD " + money(sales) + refundDisclosure + gstBasisDisclosure + "，毛利 AUD " + profitText
                    + transactionCount + "（税前营业额减成本）。数据来源：Orithos POS 报表。"
                : "Sales for " + range + " were AUD " + money(sales) + refundDisclosure + gstBasisDisclosure + " and gross profit was AUD " + profitText
                    + transactionCount + " (ex-GST sales less cost). Source: Orithos POS report.";
    }

    private String transactionCountDisclosure(Map<String, Object> row, boolean chinese) {
        String count = ReportQueryService.toDecimal(row.get("transactions")).stripTrailingZeros().toPlainString();
        return chinese
                ? "，共 " + count + " 笔销售交易"
                : " across " + count + ("1".equals(count) ? " sales transaction" : " sales transactions");
    }

    private String refundDisclosure(Map<String, Object> row, boolean chinese) {
        BigDecimal refunds = ReportQueryService.toDecimal(row.get("refunds"));
        if (refunds.signum() <= 0) return "";
        String refundCount = positiveCount(row.get("refundTransactions"));
        Object grossSalesValue = row.get("grossSales");
        String grossSales = grossSalesValue == null ? ""
                : (chinese ? "，退款前销售额 AUD " : "; gross sales AUD ")
                        + money(ReportQueryService.toDecimal(grossSalesValue));
        return chinese
                ? "（退款 AUD " + money(refunds)
                        + (refundCount.isEmpty() ? "" : "，共 " + refundCount + " 笔") + grossSales + "）"
                : " after AUD " + money(refunds) + " in refunds"
                        + (refundCount.isEmpty() ? "" : " across " + refundCount
                                + ("1".equals(refundCount) ? " refund transaction" : " refund transactions"))
                        + (grossSales.isEmpty() ? "" : " (" + grossSales.substring(2) + ")");
    }

    private String positiveCount(Object value) {
        BigDecimal count = ReportQueryService.toDecimal(value);
        return count.signum() > 0 ? count.stripTrailingZeros().toPlainString() : "";
    }

    @SuppressWarnings("unchecked")
    private String formatSalesComparison(Map<String, Object> row, boolean chinese) {
        Map<String, Object> first = (Map<String, Object>) row.get("first");
        Map<String, Object> second = (Map<String, Object>) row.get("second");
        boolean relative = row.get("firstLabel") != null && row.get("secondLabel") != null;
        String firstDate = displayComparisonPeriod(row, "first", "firstDate", chinese, relative);
        String secondDate = displayComparisonPeriod(row, "second", "secondDate", chinese, relative);
        BigDecimal firstSales = ReportQueryService.toDecimal(first.get("sales"));
        BigDecimal secondSales = ReportQueryService.toDecimal(second.get("sales"));
        BigDecimal firstRefunds = ReportQueryService.toDecimal(first.get("refunds"));
        BigDecimal secondRefunds = ReportQueryService.toDecimal(second.get("refunds"));
        if (ReportQueryService.toDecimal(first.get("transactions")).signum() == 0
                && ReportQueryService.toDecimal(second.get("transactions")).signum() == 0
                && firstRefunds.signum() == 0 && secondRefunds.signum() == 0) {
            return chinese
                    ? firstDate + "和" + secondDate + "均没有已完成销售记录。数据来源：Orithos POS 报表。"
                    : "No completed sales were found on " + firstDate + " or " + secondDate
                        + ". Source: Orithos POS report.";
        }
        String comparison;
        if (relative) {
            comparison = chinese
                    ? firstDate + "营业额 AUD " + money(firstSales) + "；" + secondDate + "营业额 AUD " + money(secondSales)
                    : "Sales for " + firstDate + " were AUD " + money(firstSales)
                        + "; sales for " + secondDate + " were AUD " + money(secondSales);
            comparison += relativeSalesDelta(row, firstSales, secondSales, chinese);
        } else {
            comparison = chinese
                    ? firstDate + "营业额 AUD " + money(firstSales) + "；" + secondDate + "营业额 AUD " + money(secondSales)
                    : "Sales on " + firstDate + " were AUD " + money(firstSales)
                        + "; sales on " + secondDate + " were AUD " + money(secondSales);
        }
        comparison += comparisonRefundDisclosure(first, second, firstDate, secondDate, chinese);
        boolean costComplete = Boolean.TRUE.equals(first.get("costAvailable"))
                && Boolean.TRUE.equals(second.get("costAvailable"))
                && first.get("grossProfit") != null && second.get("grossProfit") != null;
        if (!costComplete) {
            boolean permissionDenied = "permission".equals(first.get("profitUnavailableReason"))
                    || "permission".equals(second.get("profitUnavailableReason"));
            boolean taxIncomplete = "tax".equals(first.get("profitUnavailableReason"))
                    || "tax".equals(second.get("profitUnavailableReason"));
            return comparison + (chinese
                    ? permissionDenied
                        ? "。毛利对比暂不可用，因为当前账号没有查看成本数据的权限。数据来源：Orithos POS 报表。"
                        : taxIncomplete
                            ? "。毛利对比暂不可用，因为至少一个日期的销售税额数据不完整。数据来源：Orithos POS 报表。"
                            : "。毛利对比暂不可用，因为至少一个日期的销售成本数据不完整。数据来源：Orithos POS 报表。"
                    : permissionDenied
                        ? ". Gross profit comparison is unavailable because your account cannot view cost data. Source: Orithos POS report."
                        : taxIncomplete
                            ? ". Gross profit comparison is unavailable because sale tax data is incomplete for at least one date. Source: Orithos POS report."
                            : ". Gross profit comparison is unavailable because sale cost data is incomplete for at least one date. Source: Orithos POS report.");
        }
        return comparison + (chinese
                ? "；毛利分别为 AUD " + money(ReportQueryService.toDecimal(first.get("grossProfit")))
                    + " 和 AUD " + money(ReportQueryService.toDecimal(second.get("grossProfit")))
                    + "（税前营业额减成本）。数据来源：Orithos POS 报表。"
                : "; gross profit was AUD " + money(ReportQueryService.toDecimal(first.get("grossProfit")))
                    + " and AUD " + money(ReportQueryService.toDecimal(second.get("grossProfit")))
                    + " (ex-GST sales less cost). Source: Orithos POS report.");
    }

    /**
     * Relative-period rows carry a human label (昨天 / last week) and inclusive
     * dates; explicit two-date rows keep their bare ISO date display so existing
     * answers are unchanged.
     */
    private String displayComparisonPeriod(Map<String, Object> row, String prefix, String fallbackKey,
                                           boolean chinese, boolean relative) {
        if (!relative) return String.valueOf(row.get(fallbackKey));
        String from = row.get(prefix + "From") == null
                ? String.valueOf(row.get(fallbackKey)) : String.valueOf(row.get(prefix + "From"));
        String to = row.get(prefix + "To") == null ? from : String.valueOf(row.get(prefix + "To"));
        String range = from.equals(to) ? from : (chinese ? from + " 至 " + to : from + " to " + to);
        String label = comparisonLabel(row, prefix, chinese);
        return chinese ? label + "（" + range + "）" : label + " (" + range + ")";
    }

    private String comparisonLabel(Map<String, Object> row, String prefix, boolean chinese) {
        Object label = chinese ? row.get(prefix + "Label") : row.get(prefix + "EnglishLabel");
        if (label == null || String.valueOf(label).isBlank() || "null".equals(String.valueOf(label))) {
            label = row.get(prefix + "Label");
        }
        if (label == null || String.valueOf(label).isBlank() || "null".equals(String.valueOf(label))) {
            label = row.get(prefix + "Date");
        }
        return String.valueOf(label);
    }

    private String relativeSalesDelta(Map<String, Object> row, BigDecimal firstSales, BigDecimal secondSales,
                                      boolean chinese) {
        String firstLabel = comparisonLabel(row, "first", chinese);
        String secondLabel = comparisonLabel(row, "second", chinese);
        BigDecimal delta = firstSales.subtract(secondSales);
        if (delta.signum() == 0) {
            return chinese ? "；" + firstLabel + "与" + secondLabel + "持平"
                    : "; " + firstLabel + " was unchanged from " + secondLabel;
        }
        boolean increase = delta.signum() > 0;
        String percent = "";
        if (secondSales.signum() != 0) {
            BigDecimal pct = delta.abs().multiply(BigDecimal.valueOf(100))
                    .divide(secondSales.abs(), 1, RoundingMode.HALF_UP);
            percent = "（" + (increase ? "+" : "-") + pct.toPlainString() + "%）";
        }
        String amount = "AUD " + money(delta.abs());
        if (chinese) {
            return "；" + firstLabel + "较" + secondLabel + (increase ? "增加 " : "减少 ") + amount
                    + (percent.isEmpty() ? "" : percent);
        }
        return "; " + firstLabel + " was " + amount + (increase ? " more than " : " less than ") + secondLabel
                + (percent.isEmpty() ? "" : " " + percent.replace('（', '(').replace('）', ')'));
    }

    private String comparisonRefundDisclosure(Map<String, Object> first, Map<String, Object> second,
                                              String firstDate, String secondDate, boolean chinese) {
        List<String> breakdown = new java.util.ArrayList<>();
        addRefundBreakdown(breakdown, first, firstDate, chinese);
        addRefundBreakdown(breakdown, second, secondDate, chinese);
        if (breakdown.isEmpty()) return "";
        return chinese
                ? "；退款拆分：" + String.join("；", breakdown)
                : "; refunds: " + String.join("; ", breakdown);
    }

    private void addRefundBreakdown(List<String> breakdown, Map<String, Object> row,
                                    String date, boolean chinese) {
        BigDecimal refunds = ReportQueryService.toDecimal(row.get("refunds"));
        if (refunds.signum() <= 0) return;
        String count = positiveCount(row.get("refundTransactions"));
        Object grossSalesValue = row.get("grossSales");
        String grossSales = grossSalesValue == null ? ""
                : "gross sales AUD " + money(ReportQueryService.toDecimal(grossSalesValue));
        if (chinese) {
            breakdown.add(date + "退款 AUD " + money(refunds)
                    + (count.isEmpty() ? "" : "（" + count + " 笔")
                    + (grossSales.isEmpty() ? "" : (count.isEmpty() ? "（" : "，")
                            + "退款前销售额 AUD " + money(ReportQueryService.toDecimal(grossSalesValue)))
                    + (count.isEmpty() && !grossSales.isEmpty() || !count.isEmpty() ? "）" : ""));
            return;
        }
        String refundCount = count.isEmpty() ? "" : count
                + ("1".equals(count) ? " refund transaction" : " refund transactions");
        String details = refundCount.isEmpty() ? grossSales
                : grossSales.isEmpty() ? refundCount : refundCount + "; " + grossSales;
        breakdown.add(date + " AUD " + money(refunds)
                + (details.isEmpty() ? "" : " (" + details + ")"));
    }

    private String formatSeries(List<Map<String, Object>> rows, String metricKey, String label,
                                String from, String to) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            total = total.add(ReportQueryService.toDecimal(row.get(metricKey)));
        }
        String range = rangeText(from, to);
        String sum = "AUD " + money(total);
        int days = rows.size();
        return label + " for " + range + " total " + sum + " (" + days + (days == 1 ? " day)." : " days).");
    }

    /**
     * Category-scoped sales totals. A category revenue question is a daily
     * series like the store-wide one, so without the category label the sum
     * reads as the whole-store figure.
     */
    private String formatSalesSeries(List<Map<String, Object>> rows, String from, String to,
                                     String category, boolean chinese) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            total = total.add(ReportQueryService.toDecimal(row.get("sales")));
        }
        int days = rows.size();
        String sum = "AUD " + money(total);
        if (chinese) {
            return rangeText(from, to, true) + "「" + category + "」类商品营业额 " + sum
                    + "（" + days + " 个有销售记录的日期）。数据来源：Orithos POS 报表。";
        }
        return "Sales for products in the \"" + category + "\" category for " + rangeText(from, to)
                + " total " + sum + " (" + days + (days == 1
                ? " day with sales). Source: Orithos POS report."
                : " days with sales). Source: Orithos POS report.");
    }

    private String formatQuantitySeries(List<Map<String, Object>> rows, String from, String to,
                                        String productName, String category, boolean chinese) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            total = total.add(ReportQueryService.toDecimal(row.get("qty")));
        }
        int days = rows.size();
        if (productName != null && !productName.isBlank()) {
            return chinese
                    ? rangeText(from, to, true) + "商品「" + productName + "」售出 "
                            + total.stripTrailingZeros().toPlainString() + " 件（"
                            + days + " 个有销售记录的日期）。数据来源：Orithos POS 报表。"
                    : "Product \"" + productName + "\" sold "
                            + total.stripTrailingZeros().toPlainString() + " units for "
                            + rangeText(from, to) + " (" + days + (days == 1
                            ? " day with sales). Source: Orithos POS report."
                            : " days with sales). Source: Orithos POS report.");
        }
        if (category != null && !category.isBlank()) {
            return chinese
                    ? rangeText(from, to, true) + "「" + category + "」类商品售出 "
                            + total.stripTrailingZeros().toPlainString() + " 件（"
                            + days + " 个有销售记录的日期）。数据来源：Orithos POS 报表。"
                    : "Products in the \"" + category + "\" category sold "
                            + total.stripTrailingZeros().toPlainString() + " units for "
                            + rangeText(from, to) + " (" + days + (days == 1
                            ? " day with sales). Source: Orithos POS report."
                            : " days with sales). Source: Orithos POS report.");
        }
        if (chinese) {
            return rangeText(from, to, true) + "商品销量合计 "
                    + total.stripTrailingZeros().toPlainString() + " 件（"
                    + days + " 个有销售记录的日期）。数据来源：Orithos POS 报表。";
        }
        return "Quantity sold for " + rangeText(from, to) + " total "
                + total.stripTrailingZeros().toPlainString() + " units ("
                + days + (days == 1 ? " day)." : " days).");
    }

    private String formatAov(Map<String, Object> row, String from, String to, boolean chinese) {
        String range = rangeText(from, to, chinese);
        String aov = "AUD " + money(ReportQueryService.toDecimal(row.get("aov")));
        String tickets = ReportQueryService.toDecimal(row.get("tickets")).stripTrailingZeros().toPlainString();
        if (chinese) {
            return range + "平均客单价 " + aov + "，基于 " + tickets + " 笔销售交易。数据来源：Orithos POS 报表。";
        }
        return "Average Ticket for " + range + " is " + aov + " across " + tickets
                + ("1".equals(tickets) ? " sale transaction. Source: Orithos POS report."
                : " sales transactions. Source: Orithos POS report.");
    }

    private String formatTopCategories(List<Map<String, Object>> rows, String from, String to, boolean chinese) {
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + "品类销量排名（按售出件数，前 " + rows.size() + " 名）："
                : "Top " + rows.size() + " categories by units sold for " + rangeText(from, to) + ":");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String category = String.valueOf(row.getOrDefault("category", "Uncategorised"));
            String units = ReportQueryService.toDecimal(row.get("units_sold"))
                    .stripTrailingZeros().toPlainString();
            String sales = money(ReportQueryService.toDecimal(row.get("sales_amount")));
            answer.append("\n").append(i + 1).append(". ").append(category)
                    .append(chinese ? "：售出 " : ": ").append(units)
                    .append(chinese ? " 件，销售额 AUD " : " units sold, sales AUD ").append(sales);
        }
        answer.append(chinese
                ? "\n数据来源：Orithos POS 已完成销售记录；按销量排序，销售额含 GST，金额仅供参考。"
                : "\nSource: completed Orithos POS sales; ranked by units. Sales values include GST and are for context only.");
        return answer.toString();
    }

    private String formatTopCategoriesByRevenue(List<Map<String, Object>> rows, String from, String to, boolean chinese) {
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + "品类销售额排名（按销售额，前 " + rows.size() + " 名）："
                : "Top " + rows.size() + " categories by sales revenue for " + rangeText(from, to) + ":");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String category = String.valueOf(row.getOrDefault("category", "Uncategorised"));
            String sales = money(ReportQueryService.toDecimal(row.get("sales_amount")));
            String units = ReportQueryService.toDecimal(row.get("units_sold")).stripTrailingZeros().toPlainString();
            answer.append("\n").append(i + 1).append(". ").append(category)
                    .append(chinese ? "：销售额 AUD " : ": sales AUD ").append(sales)
                    .append(chinese ? "，售出 " : ", ").append(units)
                    .append(chinese ? " 件" : " units sold");
        }
        if (rows.size() >= 2) {
            BigDecimal first = ReportQueryService.toDecimal(rows.get(0).get("sales_amount"));
            BigDecimal second = ReportQueryService.toDecimal(rows.get(1).get("sales_amount"));
            if (first.signum() > 0 && second.signum() >= 0) {
                answer.append(chinese
                        ? "\n第 1 名比第 2 名销售额多 AUD " + money(first.subtract(second)) + "。"
                        : "\n#1 is ahead of #2 by AUD " + money(first.subtract(second)) + " in sales revenue.");
            }
        }
        answer.append(chinese
                ? "\n口径：按已完成销售记录的销售额（含 GST）从高到低排序，不是按销量排序；销售额不是利润，也不能归因到促销或顾客偏好。数据来源：Orithos POS 已报告销售账本。"
                : "\nBasis: completed-sale sales amount including GST, sorted highest first; this is not a units ranking, not profit, and not promotion/customer-preference attribution. Source: reported Orithos POS sales ledger.");
        return answer.toString();
    }

    private String formatTopProducts(List<Map<String, Object>> rows, String from, String to,
                                     Map<String, String> slots, boolean chinese, String question) {
        String category = slots == null ? null : slots.get("category");
        String scope = category == null || category.isBlank()
                ? (chinese ? "单品" : "products")
                : (chinese ? "「" + category + "」类商品" : "products in \"" + category + "\"");
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + scope + "销量排名（按售出件数，前 " + rows.size() + " 名）："
                : "Top " + rows.size() + " " + scope + " by units sold for " + rangeText(from, to) + ":");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String name = String.valueOf(row.getOrDefault("name", ""));
            String units = ReportQueryService.toDecimal(row.get("units_sold"))
                    .stripTrailingZeros().toPlainString();
            String sales = money(ReportQueryService.toDecimal(row.get("sales_amount")));
            answer.append("\n").append(i + 1).append(". ").append(name)
                    .append(chinese ? "：售出 " : ": ").append(units)
                    .append(chinese ? " 件，销售额 AUD " : " units sold, sales AUD ").append(sales);
        }
        if (rows.size() >= 2) {
            BigDecimal firstUnits = ReportQueryService.toDecimal(rows.get(0).get("units_sold"));
            BigDecimal secondUnits = ReportQueryService.toDecimal(rows.get(1).get("units_sold"));
            if (firstUnits.signum() > 0 && secondUnits.signum() >= 0) {
                BigDecimal gap = firstUnits.subtract(secondUnits);
                answer.append(chinese
                        ? "\n第 1 名比第 2 名多售出 " + gap.stripTrailingZeros().toPlainString() + " 件。"
                        : "\n#1 sold " + gap.stripTrailingZeros().toPlainString() + " more units than #2.");
            }
        }
        answer.append(chinese
                ? "\n数据来源：Orithos POS 已完成销售记录；按销量排序，销售额含 GST。"
                : "\nSource: completed Orithos POS sales; ranked by units. Sales values include GST.");
        if (ReportQuestionSlots.asksWhy(question)) {
            answer.append(chinese
                    ? " 我只能根据账本销量说明排名和差距，无法推断陈列、促销或顾客偏好等原因。"
                    : " Ranking and unit gaps come from the ledger only; I cannot infer display, promotion, or customer-preference causes.");
        }
        return answer.toString();
    }

    private String formatTopProductsByRevenue(List<Map<String, Object>> rows, String from, String to,
                                              Map<String, String> slots, boolean chinese, String question) {
        String category = slots == null ? null : slots.get("category");
        String product = slots == null ? null : slots.get("product_name");
        if (product != null && !product.isBlank() && productScopeIsSpecific(slots)) {
            BigDecimal totalUnits = BigDecimal.ZERO;
            BigDecimal totalSales = BigDecimal.ZERO;
            for (Map<String, Object> row : rows) {
                totalUnits = totalUnits.add(ReportQueryService.toDecimal(row.get("units_sold")));
                totalSales = totalSales.add(ReportQueryService.toDecimal(row.get("sales_amount")));
            }
            String label = rows.size() == 1
                    ? String.valueOf(rows.getFirst().getOrDefault("name", product)) : product;
            return (chinese
                    ? rangeText(from, to, true) + "商品「" + label + "」"
                            + (rows.size() > 1 ? "（匹配 " + rows.size() + " 个商品）" : "")
                            + "销售额 AUD " + money(totalSales) + "，售出 "
                            + totalUnits.stripTrailingZeros().toPlainString()
                            + " 件。数据来源：Orithos POS 已完成销售记录；销售额含 GST。"
                    : "Product \"" + label + "\""
                            + (rows.size() > 1 ? " (" + rows.size() + " matching products)" : "")
                            + " generated AUD " + money(totalSales) + " in sales for "
                            + rangeText(from, to) + " across "
                            + totalUnits.stripTrailingZeros().toPlainString()
                            + " units sold. Source: completed Orithos POS sales; sales include GST.");
        }
        String scope = category == null || category.isBlank()
                ? (chinese ? "单品" : "products")
                : (chinese ? "「" + category + "」类商品" : "products in \"" + category + "\"");
        StringBuilder answer = new StringBuilder(chinese
                ? rangeText(from, to, true) + scope + "销售额排名（按销售额，前 " + rows.size() + " 名）："
                : "Top " + rows.size() + " " + scope + " by sales revenue for " + rangeText(from, to) + ":");
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String name = String.valueOf(row.getOrDefault("name", ""));
            String sales = money(ReportQueryService.toDecimal(row.get("sales_amount")));
            String units = ReportQueryService.toDecimal(row.get("units_sold"))
                    .stripTrailingZeros().toPlainString();
            answer.append("\n").append(i + 1).append(". ").append(name)
                    .append(chinese ? "：销售额 AUD " : ": sales AUD ").append(sales)
                    .append(chinese ? "，售出 " : ", ").append(units)
                    .append(chinese ? " 件" : " units sold");
        }
        if (rows.size() >= 2) {
            BigDecimal firstSales = ReportQueryService.toDecimal(rows.get(0).get("sales_amount"));
            BigDecimal secondSales = ReportQueryService.toDecimal(rows.get(1).get("sales_amount"));
            if (firstSales.signum() > 0) {
                BigDecimal gap = firstSales.subtract(secondSales);
                answer.append(chinese
                        ? "\n第 1 名比第 2 名多 AUD " + money(gap) + " 销售额。"
                        : "\n#1 generated AUD " + money(gap) + " more revenue than #2.");
            }
        }
        answer.append(chinese
                ? "\n数据来源：Orithos POS 已完成销售记录；按销售额排序，销售额含 GST。"
                : "\nSource: completed Orithos POS sales; ranked by sales value. Sales values include GST.");
        if (ReportQuestionSlots.asksWhy(question)) {
            answer.append(chinese
                    ? " 我只能根据账本销售额说明排名和差距，无法推断陈列、促销或顾客偏好等原因。"
                    : " Ranking and revenue gaps come from the ledger only; I cannot infer display, promotion, or customer-preference causes.");
        }
        return answer.toString();
    }

    /**
     * Renders the shared product-profit result. Coverage is decided by the
     * query service before this method: an incomplete result is a single
     * summary row and must never be presented as a ranking with a winner.
     */
    private String formatProductProfit(List<Map<String, Object>> rows, String from, String to,
                                       boolean chinese, String question, boolean byMargin) {
        Map<String, Object> first = rows.get(0);
        boolean incomplete = "incomplete".equalsIgnoreCase(String.valueOf(first.get("reportDataStatus")));
        if (incomplete && !first.containsKey("name")) {
            long missingCost = ReportQueryService.toDecimal(first.get("missingCostLines")).longValue();
            long missingTax = ReportQueryService.toDecimal(first.get("missingTaxLines")).longValue();
            long totalLines = ReportQueryService.toDecimal(first.get("totalLines")).longValue();
            if (chinese) {
                return (byMargin ? rangeText(from, to, true) + "暂不能确定毛利率最高的商品"
                        : rangeText(from, to, true) + "暂不能确定毛利额最高的商品")
                        + "：共 " + totalLines + " 条商品销售行中，"
                        + (missingCost > 0 ? missingCost + " 条缺少可验证的成交单位成本" : "成本完整")
                        + (missingTax > 0 ? "，" + missingTax + " 条缺少销售税额" : "")
                        + "。缺失数据不会按 0 或当前成本回填，因此现在不宣布最高。"
                        + "请先补齐成本/税额后重试；这是商品毛利，不是净利润。数据来源：Orithos POS 已报告销售行。";
            }
            return (byMargin ? "I cannot yet identify the highest gross-margin product for "
                    : "I cannot yet identify the highest gross-profit product for ")
                    + rangeText(from, to) + ": "
                    + missingCost + " of " + totalLines + " product sale lines lack a verifiable recorded unit cost"
                    + (missingTax > 0 ? " and " + missingTax + " lack tax" : "")
                    + ". Missing data is not treated as zero or replaced with today's cost, so I will not announce a winner. "
                    + "Complete the cost/tax data and ask again. This is merchandise gross profit, not net profit.";
        }
        boolean margin = byMargin;
        String title = chinese
                ? rangeText(from, to, true)
                    + (margin
                    ? "商品毛利率排名（期间售出至少 5 件且净销售额为正；前 " + rows.size() + " 名）："
                    : "商品毛利额排名（按已记录毛利额；前 " + rows.size() + " 名）：")
                : (margin
                    ? "Top " + rows.size() + " products by gross margin for " + rangeText(from, to)
                        + " (at least 5 units sold and positive net revenue):"
                    : "Top " + rows.size() + " products by gross profit for " + rangeText(from, to) + ":");
        StringBuilder answer = new StringBuilder(title);
        if (incomplete) {
            if (answer.length() > 0 && (answer.charAt(answer.length() - 1) == '：'
                    || answer.charAt(answer.length() - 1) == ':')) {
                answer.setLength(answer.length() - 1);
            }
            long missingCost = ReportQueryService.toDecimal(first.get("missingCostLines")).longValue();
            long missingTax = ReportQueryService.toDecimal(first.get("missingTaxLines")).longValue();
            long totalLines = ReportQueryService.toDecimal(first.get("totalLines")).longValue();
            answer.append(chinese
                    ? "（仅限成本与税额完整、可核算的商品；全期间 " + totalLines + " 条商品销售行中有 "
                        + missingCost + " 条缺成本" + (missingTax > 0 ? "、" + missingTax + " 条缺税" : "")
                        + "，因此不能确认以下候选是全店第一）"
                    : " (complete cost/tax lines only: " + missingCost + " of " + totalLines
                        + " lines lack cost" + (missingTax > 0 ? ", " + missingTax + " lack tax" : "")
                        + "; these candidates cannot be confirmed as the definitive store winner)")
                    .append(chinese ? "：" : ":");
        }
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String name = String.valueOf(row.getOrDefault("name", ""));
            BigDecimal profit = ReportQueryService.toDecimal(row.get("gross_profit"));
            BigDecimal marginPct = row.get("gross_margin_pct") == null ? null
                    : ReportQueryService.toDecimal(row.get("gross_margin_pct"));
            String units = ReportQueryService.toDecimal(row.get("units_sold")).stripTrailingZeros().toPlainString();
            String netRevenue = money(ReportQueryService.toDecimal(row.get("net_revenue_ex_gst")));
            answer.append("\n").append(i + 1).append(". ").append(name);
            if (chinese) {
                answer.append("：毛利额 AUD ").append(money(profit))
                        .append("，毛利率 ").append(marginPct == null ? "不适用"
                                : marginPct.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%")
                        .append("，净销售额 AUD ").append(netRevenue)
                        .append("，售出 ").append(units).append(" 件");
            } else {
                answer.append(": gross profit AUD ").append(money(profit))
                        .append(", gross margin ").append(marginPct == null ? "not applicable"
                                : marginPct.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%")
                        .append(", net revenue AUD ").append(netRevenue)
                        .append(", ").append(units).append(" units sold");
            }
        }
        answer.append(chinese
                ? "\n口径：毛利额 = 折后净销售额（去 GST，含退款冲回）− 成交时单位成本快照 × 净数量。"
                    + (incomplete ? "当前只列已完整核算的候选，缺失部分未按 0 或当前成本回填。" : "覆盖完整；")
                    + "这是商品毛利，不含工资、房租、支付手续费或损耗，不是净利润。"
                    + "数据来源：Orithos POS 已报告商品销售行。"
                : "\nBasis: gross profit = discounted net sales excluding GST, including refund reversals, "
                    + "less the recorded unit cost snapshot at sale time times net quantity. "
                    + (incomplete ? "Only fully covered candidates are listed; missing lines were not treated as zero or replaced with current cost. " : "Coverage is complete. ")
                    + "This is merchandise gross profit, not net profit: wages, rent, payment fees and shrinkage "
                    + "are excluded. Source: reported Orithos POS product sale lines.");
        if (ReportQuestionSlots.asksWhy(question)) {
            answer.append(chinese
                    ? " 这份结果只能说明毛利排名和差额，不能证明促销、陈列、供应商或顾客偏好等原因。"
                    : " This result describes the ranking and gap only; it does not establish causes such as promotions, display, suppliers or customer preference.");
        }
        return answer.toString();
    }

    /**
     * The normal ranking has no product_name.  FillReportSlotsNode only leaves
     * product_name on a single-product follow-up (and removes a conflicting
     * category), so that one-row aggregate is rendered as a product figure
     * rather than a misleading “ranking of one”.
     */
    private static boolean productScopeIsSpecific(Map<String, String> slots) {
        if (slots == null) return false;
        String name = slots.get("product_name");
        return name != null && !name.isBlank() && !CategoryLexicon.isCategoryConcept(name)
                && (slots.get("category") == null || slots.get("category").isBlank());
    }

    private String formatStock(List<Map<String, Object>> rows, String query, boolean chinese) {
        String label = query == null || query.isBlank() ? (chinese ? "当前库存" : "Stock") : query;
        if (rows.size() == 1) {
            Map<String, Object> row = rows.get(0);
            String name = String.valueOf(row.getOrDefault("name", ""));
            BigDecimal quantity = ReportQueryService.toDecimal(row.get("quantity"));
            String amount = quantity.stripTrailingZeros().toPlainString();
            if (quantity.signum() < 0) {
                return chinese
                        ? name + "：系统记录库存为 " + amount + " 件，负库存属于数据异常，请核查库存记录。"
                                + stockAsOfSuffix(rows, true)
                        : name + ": system-recorded stock is " + amount
                                + "; negative stock is a data anomaly and should be reviewed."
                                + stockAsOfSuffix(rows, false);
            }
            return name + (chinese ? "库存：" : ": ") + amount + (chinese ? " 件" : "")
                    + stockAsOfSuffix(rows, chinese);
        }

        StringBuilder sb = new StringBuilder();
        boolean resultLimitReached = rows.size() >= STOCK_RESULT_LIMIT;
        if (chinese) {
            sb.append(resultLimitReached ? "至少 50 个商品匹配 " : "多个商品匹配 ").append(label).append("：");
        } else {
            sb.append(resultLimitReached ? "At least 50 products match " : "Multiple products match ")
                    .append(label).append(": ");
        }
        int n = Math.min(rows.size(), 8);
        sb.append(rows.stream().limit(n)
                .map(row -> String.valueOf(row.getOrDefault("name", "")))
                .collect(Collectors.joining(chinese ? "；" : "; ")));
        if (rows.size() > n) sb.append(chinese ? "……等" : " …and more");
        sb.append(chinese
                ? "。请提供准确商品名称或条码，以查询单个商品库存。"
                : ". Please specify the exact product name or barcode to check one item's stock.");
        return sb.toString();
    }

    private static String stockAsOfSuffix(List<Map<String, Object>> rows, boolean chinese) {
        String dataAsOf = trustedStockDataAsOf(rows);
        if (dataAsOf == null) {
            return chinese ? "（库存更新时间未知，请核实）"
                    : " (inventory update time unknown; verify before relying on it)";
        }
        return (chinese ? "（库存更新于 " : " (inventory updated: ") + dataAsOf + (chinese ? "）" : ")");
    }

    private static String trustedStockDataAsOf(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) return null;
        List<String> timestamps = rows.stream()
                .map(row -> row.get("dataAsOf"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(value -> !value.isBlank())
                .toList();
        return timestamps.size() == rows.size()
                ? timestamps.stream().min(String::compareTo).orElse(null)
                : null;
    }

    private String formatDead(List<Map<String, Object>> rows, String days, String from, String to, boolean chinese,
                              String category) {
        String prefix = rows.size() == 50 ? "Top 50 " : rows.size() + " ";
        String categoryLabel = category == null || category.isBlank() ? ""
                : (chinese ? "（筛选：" + category + "）" : " (filter: " + category + ")");
        if (chinese) {
            String summary = rows.size() == 50
                    ? "最近" + days + "天内符合条件的滞销商品" + categoryLabel + "，最多展示前50个"
                    : "最近" + days + "天内，发现 " + rows.size() + " 个滞销商品" + categoryLabel;
            String dateRange = chineseDateRange(from, to);
            StringBuilder body = new StringBuilder(summary + "（当前库存大于0，期间销量为0）。");
            if (!rows.isEmpty() && rows.size() <= 8) {
                body.append("包括：");
                body.append(rows.stream()
                        .map(row -> String.valueOf(row.getOrDefault("name", "")))
                        .collect(Collectors.joining("、")));
                body.append("。");
            }
            body.append("数据来源：Orithos 当前库存及 POS 销售记录");
            body.append(dateRange.isBlank() ? "。" : "；销售统计区间：" + dateRange + "。");
            return body.toString();
        }
        return prefix + "dead-stock item(s) in the last " + days
                + " days (on hand > 0, qty sold = 0)" + categoryLabel + "."
                + " Source: Orithos on-hand stock and POS sales; sales period: " + rangeText(from, to) + ".";
    }

    private static String chineseDateRange(String from, String to) {
        if (from == null || from.isBlank()) return to == null ? "" : to;
        if (to == null || to.isBlank() || from.equals(to)) return from;
        return from + " 至 " + to;
    }

    private String formatStockValue(List<Map<String, Object>> rows, boolean chinese) {
        Map<String, Object> summary = rows.get(0);
        boolean hasStoreTotal = summary.containsKey("store_inventory_value_total");
        BigDecimal storeTotal = ReportQueryService.toDecimal(summary.get("store_inventory_value_total"));
        int valuedCount = ReportQueryService.toDecimal(summary.get("valued_product_count")).intValue();
        int excludedCount = ReportQueryService.toDecimal(summary.get("excluded_product_count")).intValue();
        int inactiveCount = ReportQueryService.toDecimal(summary.get("inactive_product_count")).intValue();
        BigDecimal inactiveValue = ReportQueryService.toDecimal(summary.get("inactive_inventory_value_total"));
        if (hasStoreTotal && valuedCount == 0) {
            String unavailable = chinese
                    ? "库存金额暂不可用：没有可验证的商品成本；有库存但未计价的商品数为 " + excludedCount + "。"
                    : "Inventory value is unavailable because no on-hand products have verifiable positive costs; "
                            + excludedCount + " products were not valued.";
            if (inactiveCount > 0) {
                unavailable += chinese
                        ? "其中停用商品有 " + inactiveCount + " 个在库，成本未核实；核对状态前请勿将其视为正常在售库存。"
                        : " " + inactiveCount + " inactive product(s) are on hand with unverified cost; "
                                + "verify their status before treating them as active stock.";
            }
            return unavailable;
        }
        BigDecimal topTotal = BigDecimal.ZERO;
        StringBuilder sb = new StringBuilder(chinese ? "库存资金占用最高的商品：" : "Top inventory cash usage: ");
        int n = Math.min(rows.size(), 8);
        int displayed = 0;
        for (int i = 0; i < n; i++) {
            Map<String, Object> row = rows.get(i);
            Object rawValue = row.get("inventory_value");
            if (rawValue == null) continue;
            BigDecimal value = ReportQueryService.toDecimal(rawValue);
            topTotal = topTotal.add(value);
            if (displayed++ > 0) sb.append("; ");
            sb.append(row.getOrDefault("name", "")).append(" AUD ").append(money(value));
        }
        if (hasStoreTotal) {
            if (chinese) {
                sb.append("。已知成本库存小计（含停用商品）AUD ").append(money(storeTotal))
                        .append("，覆盖 ").append(valuedCount).append(" 个商品；另有 ")
                        .append(excludedCount).append(" 个商品未计价，完整库存金额暂不可用。前 ")
                        .append(Math.min(8, valuedCount)).append(" 个商品小计 AUD ").append(money(topTotal))
                        .append("。");
                if (inactiveCount > 0) {
                    sb.append("其中停用商品有 ").append(inactiveCount).append(" 个在库");
                    if (inactiveValue.signum() > 0) {
                        sb.append("，可计成本部分 AUD ").append(money(inactiveValue));
                    } else {
                        sb.append("，成本未核实");
                    }
                    sb.append("；扣除停用商品后，在售商品已知成本小计 AUD ")
                            .append(money(storeTotal.subtract(inactiveValue)));
                    sb.append("；核对状态前请勿将其视为正常在售库存。");
                }
                sb.append("数据来源：Orithos 当前库存和商品成本快照。");
            } else {
                sb.append(". Known-cost on-hand inventory subtotal (including inactive stock): AUD ")
                        .append(money(storeTotal)).append(" across ").append(valuedCount)
                        .append(" products; ").append(excludedCount)
                        .append(" products were not valued, so the complete inventory value is unavailable. Top ")
                        .append(Math.min(8, valuedCount)).append(" items subtotal AUD ").append(money(topTotal))
                        .append(".");
                if (inactiveCount > 0) {
                    sb.append(" Includes ").append(inactiveCount).append(" inactive product(s) on hand");
                    if (inactiveValue.signum() > 0) {
                        sb.append("; known-cost portion AUD ").append(money(inactiveValue));
                    } else {
                        sb.append(" with unverified cost");
                    }
                    sb.append(". Active-product known-cost subtotal excluding inactive stock: AUD ")
                            .append(money(storeTotal.subtract(inactiveValue)));
                    sb.append("; verify their status before treating them as active stock.");
                }
                sb.append(" Source: Orithos on-hand quantities and product costs; current snapshot.");
            }
            return sb.toString();
        }
        if (chinese) {
            sb.append("；以上仅为返回商品小计 AUD ").append(money(topTotal))
                    .append("，缺少完整范围汇总，不能视为全店总额。");
        } else {
            sb.append(". Returned items subtotal AUD ").append(money(topTotal))
                    .append("; a complete storewide total is unavailable.");
        }
        return sb.toString();
    }

    private String formatAdhoc(List<Map<String, Object>> rows, String from, String to, boolean chinese) {
        String range = rangeText(from, to, chinese);
        Map<String, Object> first = rows.get(0);
        if (rows.size() == 1) {
            String body = first.entrySet().stream()
                    .map(e -> e.getKey() + "=" + String.valueOf(e.getValue()))
                    .collect(Collectors.joining(", "));
            return range + ": " + body;
        }
        return range + (chinese ? "：" + rows.size() + " 行。" : ": " + rows.size() + " row(s).");
    }

    private String messageForError(String error, String intent, boolean chinese) {
        if (error.startsWith("GUARD:") || error.startsWith("NL2SQL_")
                || "SQL_GUARD_REJECTED".equals(error)) {
            return chinese ? "这个问题未通过安全校验，无法查询。"
                    : "That question cannot be queried (security check failed).";
        }
        return switch (error) {
            case "NO_PERMISSION" -> chinese ? "当前账号没有查询报表的权限。"
                    : "You do not have permission to query reports.";
            case "NO_OUTLET" -> chinese ? "当前账号尚未绑定门店。"
                    : "Your account is not bound to a store.";
            case "NEED_PRODUCT" -> chinese
                    ? "请告诉我具体商品名称，例如：“Coca Cola 还有多少库存？”"
                    : "Please tell me the product name, for example: how much Coca Cola is in stock.";
            case "NO_COST_PERMISSION" -> chinese ? "当前账号没有查询库存成本的权限。"
                    : "You do not have permission to query inventory cost.";
            case "NO_CUSTOMER_PERMISSION" -> chinese ? "当前账号没有查看客户账款的权限。"
                    : "You do not have permission to view customer balances.";
            case "NATIVE_REPORT_UNAVAILABLE" -> chinese
                    ? (isStockIntent(intent)
                        ? "当前暂时无法读取 Orithos 库存数据，请打开库存列表人工核对或稍后重试。"
                        : "Orithos 报表服务暂时不可用，请稍后重试。")
                    : (isStockIntent(intent)
                        ? "I could not read Orithos stock data right now. Open the stock list to check manually, or try again shortly."
                        : "Orithos reporting is temporarily unavailable. Please try again.");
            case "AUTHORITATIVE_REPORT_INCOMPLETE" -> chinese
                    ? "权威报表缺少计算客单价所需的数据，暂时无法提供结果。请稍后重试。"
                    : "The authoritative report is missing data required to calculate average sale. Please try again shortly.";
            case "NATIVE_REPORT_UNSUPPORTED" -> chinese
                    ? "暂不支持这种自定义查询。可比较两个明确日期的销售额，例如：比较2026年10月14日和2026年10月15日销售额。"
                    : "That custom report is not supported. You can compare sales on two explicit dates, for example: "
                        + "Compare sales on 14 Oct 2026 with 15 Oct 2026.";
            case "COST_DATA_UNAVAILABLE" -> chinese
                    ? "库存现金价值暂不可用，因为当前报表数据源没有可信的商品成本数据。"
                    : "Inventory cash value is unavailable because this reporting source does not contain trusted product cost data.";
            case "QUOTA_EXCEEDED" -> chinese ? "本店本小时的 AI 报表额度已用完，请稍后重试。"
                    : "This store has reached its hourly report quota. Try again later.";
            default -> chinese ? "查询失败，请稍后重试。" : "The query failed. Please try again.";
        };
    }

    private static boolean isStockIntent(String intent) {
        return "report_stock".equals(intent) || "report_stock_value".equals(intent);
    }

    private static String rangeText(String from, String to) {
        if (from == null || from.isBlank()) {
            return "the period";
        }
        if (from.equals(to) || to == null || to.isBlank()) {
            return from;
        }
        return from + " to " + to;
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second == null ? "" : second;
    }

    private static String rangeText(String from, String to, boolean chinese) {
        if (!chinese) return rangeText(from, to);
        if (from == null || from.isBlank()) {
            return to == null || to.isBlank() ? "所选期间" : to;
        }
        return chineseDateRange(from, to);
    }

    private static String money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
