package com.orithos.modules.ai.replenishment;

import com.orithos.modules.ai.AssistantDisplayText;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.config.CorrelationIdContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Builds a short in-chat restock summary so navigate intents return catalogue-aware
 * text plus a CTA instead of a bare page jump.
 */
@Component
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true")
public class ReplenishmentChatBrief {

    private static final Logger log = LoggerFactory.getLogger(ReplenishmentChatBrief.class);

    private final ReplenishmentWorkspaceService replenishmentService;

    public ReplenishmentChatBrief(ReplenishmentWorkspaceService replenishmentService) {
        this.replenishmentService = replenishmentService;
    }

    public String brief(String question, TenantContext tenant) {
        long startedAt = System.nanoTime();
        boolean chinese = isChinese(question);
        String revenueNote = asksAboutRevenue(question) ? " " + revenueDisclosure(chinese) : "";
        boolean alcoholOnly = isAlcoholScoped(question);
        int coverageDays = asksForNextWeek(question) ? 7 : 21;
        if (tenant == null) {
            logFailureOutcome("tenant_unavailable", startedAt);
            return unavailableMessage(question);
        }
        try {
            ReplenishmentPlan plan = replenishmentService.replenishmentSnapshot(
                    tenant, coverageDays, 3, alcoholOnly);
            if (plan == null) {
                logFailureOutcome("service_unavailable", startedAt);
                return unavailableMessage(question);
            }
            int dataGapCount = plan.dataGapCount();
            String sourceNote = sourceNote(plan, chinese, alcoholOnly);
            if ("NO_DATA".equalsIgnoreCase(plan.dataQualityStatus())) {
                logOutcome("no_sales_data", dataGapCount, startedAt);
                return chinese
                        ? "所选期间没有可验证的销售历史，未生成补货数量。请先同步销售数据或打开补货页面核查。" + sourceNote
                        : "No verifiable sales history is available for this period, so no replenishment quantities were generated. "
                                + "Sync sales data or open replenishment to review." + sourceNote + revenueNote;
            }
            if ("DATA_INCOMPLETE".equalsIgnoreCase(plan.dataQualityStatus())
                    && (plan.top() == null || plan.top().isEmpty())) {
                logOutcome("incomplete_data", dataGapCount, startedAt);
                String gaps = String.join(", ", plan.dataGaps().stream().limit(3).toList());
                return chinese
                        ? "补货建议数据不完整，暂不生成数量：" + gaps + "。" + sourceNote
                                + "已转人工审核；" + incompleteDataGuidance(plan, true) + revenueNote
                        : "Replenishment data is incomplete, so no quantities were generated: "
                                + gaps + ". " + sourceNote
                                + " Manual review is required. " + incompleteDataGuidance(plan, false) + revenueNote;
            }
            if (plan.itemsNeedingOrder() <= 0 || plan.top() == null || plan.top().isEmpty()) {
                logOutcome("success_empty", dataGapCount, startedAt);
                return chinese
                        ? "当前库存可覆盖未来 " + plan.coverageDays() + " 天，暂时没有补货数量建议。" + sourceNote + "打开补货页面查看。"
                        : "No restock quantities are suggested right now — forecast stock covers the " + plan.coverageDays() + "-day target window. "
                                + sourceNote + " Tap below to open replenishment." + revenueNote;
            }
            StringBuilder sb = new StringBuilder();
            if (chinese) {
                sb.append("建议补货（覆盖 ").append(plan.coverageDays()).append(" 天）：")
                        .append(plan.itemsNeedingOrder()).append(" 个商品需要补货。\n");
            } else {
                sb.append("Top restock suggestions (").append(plan.coverageDays()).append("d cover): ")
                        .append(plan.itemsNeedingOrder()).append(" item")
                        .append(plan.itemsNeedingOrder() == 1 ? "" : "s").append(" need order.\n");
            }
            if (!revenueNote.isEmpty()) {
                sb.append(revenueNote.trim()).append('\n');
            }
            if (asksToExcludeNegativeStock(question)) {
                sb.append(chinese
                        ? "已按你的要求排除负库存商品；以下建议只使用库存数量可核验且未为负数的商品。\n"
                        : "Negative-stock products are excluded as requested. The suggestions below use only products with verifiable, non-negative stock.\n");
            }
            if (asksAboutShortage(question)) {
                sb.append(chinese
                        ? "按近期销售速度与 " + plan.coverageDays()
                                + " 天覆盖目标估算，以下商品库存偏低或已缺货，建议优先补货；"
                                + "负库存属于数据异常，不按缺货处理，也不参与数量计算。\n"
                        : "Based on the recent sales pace and a " + plan.coverageDays()
                                + "-day cover target, these are the low or out-of-stock items to prioritise. "
                                + "Negative stock is a data anomaly, not a shortage, and is not used for quantities.\n");
            }
            sb.append(sourceNote).append("\n");
            for (ReplenishmentSuggestion item : plan.top()) {
                sb.append("\n• ").append(AssistantDisplayText.productName(item.name()))
                        .append(chinese ? " — 建议订购 " : " — order ").append(formatQty(item.suggestedQuantity()));
                String pack = packDescription(item, chinese);
                if (!pack.isEmpty()) sb.append(chinese ? "（" : " (").append(pack).append(chinese ? "）" : ")");
                if (item.onHand() != null && item.onHand() <= 0) {
                    sb.append(chinese ? "（当前缺货）" : " (out of stock)");
                } else if (item.daysOfStock() != null && item.unitsPerDay() > 0) {
                    sb.append(chinese ? "（约剩 " : " (≈").append(formatDays(item.daysOfStock()))
                            .append(chinese ? " 天）" : "d left)");
                } else if (item.unitsPerDay() <= 0) {
                    sb.append(chinese ? "（销售速度不足，无法估算库存覆盖天数）"
                            : " (stock cover unavailable: no recorded sales pace)");
                }
                if (item.leadTimeDays() != null && item.leadTimeDays() > 0) {
                    sb.append(chinese ? "；供应商记录交期约 " : "; supplier-recorded lead time: about ")
                            .append(item.leadTimeDays())
                            .append(chinese ? " 天（不是确认到货日期）" : " days (not a confirmed arrival date)");
                } else {
                    sb.append(chinese ? "；供应商交期未记录，到货时间未知" : "; supplier lead time not recorded, arrival timing unknown");
                }
            }
            sb.append(chinese ? "\n\n打开补货页面审核数量并确认订单。"
                    : "\n\nTap below to review quantities and confirm any order.");
            if ("DATA_INCOMPLETE".equalsIgnoreCase(plan.dataQualityStatus())) {
                String gaps = String.join(", ", plan.dataGaps().stream().limit(3).toList());
                sb.append(chinese ? "\n\n部分商品因数据不全暂未纳入：" : "\n\nSome items are excluded pending data review: ")
                        .append(gaps).append(". ").append(incompleteDataGuidance(plan, chinese));
            }
            logOutcome(dataGapCount == 0 ? "success" : "partial_data", dataGapCount, startedAt);
            return sb.toString();
        } catch (AccessDeniedException e) {
            logFailureOutcome("permission", startedAt);
            return unavailableMessage(question, "permission");
        } catch (DataAccessException e) {
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            String sqlState = root instanceof java.sql.SQLException sql ? sql.getSQLState() : null;
            String category = failureCategory(sqlState);
            log.warn("AI replenishment query failed correlationId={} category={} exceptionType={} sqlState={} dataGapCount=unknown elapsedMs={}",
                    CorrelationIdContext.current(), category, exceptionType(e), sqlState,
                    elapsedMs(startedAt));
            return unavailableMessage(question, category);
        } catch (Exception e) {
            log.warn("AI replenishment failed correlationId={} category=service exceptionType={} dataGapCount=unknown elapsedMs={}",
                    CorrelationIdContext.current(), exceptionType(e), elapsedMs(startedAt));
            return unavailableMessage(question);
        }
    }

    private static String failureCategory(String sqlState) {
        if ("42501".equals(sqlState)) return "permission";
        if ("57014".equals(sqlState)) return "timeout";
        if (sqlState != null && sqlState.startsWith("08")) return "connection";
        return "query";
    }

    private static String unavailableMessage(String question, String category) {
        if ("permission".equals(category)) {
            return isChinese(question)
                    ? "当前账号没有权限查询补货数据，尚未生成建议。请联系管理员检查门店权限。"
                    : "You do not have permission to query replenishment data, so no suggestions were generated. Ask an administrator to check store access.";
        }
        if ("timeout".equals(category)) {
            return isChinese(question)
                    ? "补货查询超时，未生成建议。请稍后重试或打开补货页面。"
                    : "The replenishment query timed out, so no suggestions were generated. Retry shortly or open replenishment.";
        }
        return unavailableMessage(question);
    }

    private static void logOutcome(String category, int dataGapCount, long startedAt) {
        log.info("AI replenishment brief correlationId={} category={} dataGapCount={} elapsedMs={}",
                CorrelationIdContext.current(), category, dataGapCount, elapsedMs(startedAt));
    }

    private static void logFailureOutcome(String category, long startedAt) {
        log.info("AI replenishment brief correlationId={} category={} dataGapCount=unknown elapsedMs={}",
                CorrelationIdContext.current(), category, elapsedMs(startedAt));
    }

    private static String incompleteDataGuidance(ReplenishmentPlan plan, boolean chinese) {
        int inventoryGaps = plan.inventoryGapCount();
        int supplierGaps = plan.supplierGapCount();
        int costGaps = plan.costGapCount();
        int recentDemandGaps = plan.recentDemandGapCount();
        if (inventoryGaps == 0 && supplierGaps == 0 && costGaps == 0 && recentDemandGaps == 0) {
            return chinese
                    ? "请人工核对库存记录、供应商资料和成本后重试。"
                    : "Review inventory records, supplier details and costs, then retry.";
        }
        if (chinese) {
            StringBuilder guidance = new StringBuilder("数据待核对：");
            boolean first = true;
            if (inventoryGaps > 0) {
                guidance.append("负库存待核对 ").append(inventoryGaps).append(" 项");
                first = false;
            }
            if (supplierGaps > 0) {
                if (!first) guidance.append("；");
                guidance.append("供应商资料不完整 ").append(supplierGaps).append(" 项");
                first = false;
            }
            if (costGaps > 0) {
                if (!first) guidance.append("；");
                guidance.append("缺少有效采购成本 ").append(costGaps).append(" 项");
                first = false;
            }
            if (recentDemandGaps > 0) {
                if (!first) guidance.append("；");
                guidance.append("近期无销量但此前有销量 ").append(recentDemandGaps)
                        .append(" 项，请确认是否缺货或停售");
            }
            guidance.append("。完成核对后会重新纳入可下单数量。");
            return guidance.toString();
        }
        StringBuilder guidance = new StringBuilder("Data review required: ");
        boolean first = true;
        if (inventoryGaps > 0) {
            guidance.append("negative stock records needing reconciliation for ")
                    .append(inventoryGaps).append(" item").append(inventoryGaps == 1 ? "" : "s");
            first = false;
        }
        if (supplierGaps > 0) {
            if (!first) guidance.append("; ");
            guidance.append("supplier details incomplete for ")
                    .append(supplierGaps).append(" item").append(supplierGaps == 1 ? "" : "s");
            first = false;
        }
        if (costGaps > 0) {
            if (!first) guidance.append("; ");
            guidance.append("positive recorded purchase cost missing for ")
                    .append(costGaps).append(" item").append(costGaps == 1 ? "" : "s");
            first = false;
        }
        if (recentDemandGaps > 0) {
            if (!first) guidance.append("; ");
            guidance.append("no recent demand after earlier sales for ")
                    .append(recentDemandGaps).append(" item").append(recentDemandGaps == 1 ? "" : "s")
                    .append(" (confirm out of stock or discontinued)");
        }
        guidance.append(". These items return to order-ready quantities after review.");
        return guidance.toString();
    }

    private static long elapsedMs(long startedAt) {
        return Math.max(0, (System.nanoTime() - startedAt) / 1_000_000L);
    }

    private static String exceptionType(Throwable error) {
        String simpleName = error.getClass().getSimpleName();
        return simpleName.isBlank() ? error.getClass().getSuperclass().getSimpleName() : simpleName;
    }

    private static String unavailableMessage(String question) {
        return isChinese(question)
                ? "补货建议暂不可用，请打开补货页面重试。"
                : "Replenishment suggestions are unavailable right now. Open replenishment to retry.";
    }

    private static boolean isChinese(String text) {
        return AssistantResponseLanguage.isChinese(text);
    }

    static boolean isAlcoholScoped(String text) {
        return text != null && text.matches("(?is).*(\\balcohol\\b|\\bwines?\\b|\\bbeers?\\b|\\bliquors?\\b|\\bspirits?\\b|\\bwhisk(?:y|e)y\\b|\\bciders?\\b|酒|葡萄酒|红酒|白酒|啤酒|洋酒|烈酒|果酒|米酒|清酒|伏特加|威士忌|鸡尾酒).*");
    }

    static boolean asksForNextWeek(String text) {
        return text != null && text.matches("(?is).*(下周|未来一周|接下来一周|未来7天|未来 7 天|next week|coming week|next 7 days|next seven days).*");
    }

    static boolean asksAboutRevenue(String text) {
        return text != null && text.matches("(?is).*(营业额|营收|销售收入|销售金额|流水|进账|\\brevenue\\b|\\bturnover\\b|\\btakings\\b|\\bsales\\s+(?:revenue|income)\\b).*");
    }

    private static String revenueDisclosure(boolean chinese) {
        return chinese
                ? "补货数量按近期销售速度、当前库存和覆盖目标估算，不是用营业额直接推算的；营业额本身不足以决定进货量。"
                : "Replenishment quantities are estimated from the recent sales pace, current stock and the cover target; "
                        + "they are not calculated from revenue. Revenue alone is not enough to decide how much to order.";
    }

    /** True when the user asks which goods are short, not only "what should we order". */
    static boolean asksAboutShortage(String text) {
        return text != null && text.matches("(?is).*(?:"
                + "缺货|缺(?:什么|啥|哪些|哪种|哪类|哪款)货|不够卖|断货|快(?:要)?断货|没货"
                + "|(?:需要|要|得|该)(?:进|补|订|备)(?:多少|几)(?:种|类|款|样)"
                + "|(?:进|补|订|备)(?:多少|几)(?:种|类|款|样).{0,12}(?:商品|产品|货)"
                + "|(?:什么|啥|哪些|哪种|哪款)(?:商品|产品|货)?(?:缺了|缺货|不够卖|卖完了|卖光了|售罄了?)"
                + "|(?:卖完了|卖光了|售罄了?)"
                + "|out\\s+of\\s+stock|stock\\s*out|stockout|running\\s+low|low\\s+(?:in\\s+)?stock"
                + "|short\\s+(?:on|of)|running\\s+out\\s+of|sold\\s+out|out\\s+of\\s+(?:stock|goods)"
                + ").*");
    }

    /** The ledger already excludes negative stock; acknowledge that explicitly when asked. */
    static boolean asksToExcludeNegativeStock(String text) {
        if (text == null) return false;
        String q = text.toLowerCase(Locale.ROOT).replace('？', '?').replace('，', ',');
        return q.matches("(?is).*(?:除了|除开|排除|去掉|剔除|不要|不考虑|忽略|不包括|不含).{0,16}(?:负数|负库存|库存为负|负的).*")
                || q.matches("(?is).*(?:负数|负库存|库存为负|负的).{0,8}(?:除外|不要|不考虑|排除|剔除|不计).*")
                || q.matches("(?is).*(?:exclude|excluding|except|without|ignore|drop|remove|other than|apart from|aside from).{0,28}(?:negative\\s+(?:stock|inventory|on[- ]hand|items?|ones?)|negative).*")
                || q.matches("(?is).*(?:negative\\s+(?:stock|inventory|on[- ]hand|items?|ones?)).{0,16}(?:excluded|exclude|ignored|not included|removed|drop).*");
    }

    private static String formatQty(double qty) {
        if (Math.abs(qty - Math.rint(qty)) < 1e-6) {
            return String.valueOf((long) Math.rint(qty));
        }
        return String.format(java.util.Locale.ROOT, "%.1f", qty);
    }

    private static String packDescription(ReplenishmentSuggestion item, boolean chinese) {
        Double caseQuantity = item.caseQuantity();
        if (caseQuantity == null || !Double.isFinite(caseQuantity) || caseQuantity <= 1) return "";
        double cases = item.suggestedQuantity() / caseQuantity;
        if (Math.abs(cases - Math.rint(cases)) < 0.000001) {
            String count = formatQty(Math.rint(cases));
            return chinese
                    ? count + " 箱，每箱 " + formatQty(caseQuantity) + " 件"
                    : count + (Math.rint(cases) == 1 ? " case of " : " cases of ")
                            + formatQty(caseQuantity) + " units";
        }
        return chinese
                ? "箱规每箱 " + formatQty(caseQuantity) + " 件"
                : "case size " + formatQty(caseQuantity) + " units";
    }

    private static String formatDays(double days) {
        if (days < 0) {
            return "0";
        }
        if (days < 10) {
            return String.format(java.util.Locale.ROOT, "%.1f", days);
        }
        return String.valueOf(Math.round(days));
    }

    private static String dataDate(Instant value, boolean chinese) {
        return value == null ? (chinese ? "未知" : "unknown") : DateTimeFormatter.ISO_INSTANT.format(value);
    }

    private static String sourceNote(ReplenishmentPlan plan, boolean chinese, boolean alcoholOnly) {
        String from = localDate(plan.periodFrom(), chinese);
        String to = localDate(plan.periodTo(), chinese);
        String zone = plan.timeZone() == null || plan.timeZone().isBlank()
                ? (chinese ? "未知" : "unknown") : plan.timeZone();
        if (chinese) {
            return "数据来源：Orithos POS 销售与库存账本；" + (alcoholOnly
                    ? "酒类范围按商品名称、品类和系列中的可识别关键词匹配，未识别商品不纳入；"
                    : "商品范围：本店全部纳入库存管理的商品；") + "销售窗口：" + from + " 至 " + to
                    + "（最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权，门店时区 " + zone + "）；"
                    + "销售数据更新时间：" + dataDate(plan.salesDataAsOf(), true)
                    + "；库存最新更新时间：" + dataDate(plan.inventoryDataAsOf(), true)
                    + "。库存缺失或为负、未关联供应商、缺少有效采购成本、或近 28 天无销量但此前有销量的商品不生成可下单数量；库存超过 24 小时未更新只影响草稿下单资格；节假日和门店活动日历未纳入。";
        }
        return "Source: Orithos POS sales and inventory ledger; " + (alcoholOnly
                ? "alcohol scope matches recognized keywords in product, category and family names; unclassified products are excluded; "
                : "scope: all inventory-tracked store products; ") + "sales window " + from + " to " + to
                + " (latest 28 days compared with the prior 28 days; weighted 70/30 when both have sales, store timezone "
                + zone + "); sales data updated " + dataDate(plan.salesDataAsOf(), false)
                + "; latest inventory update " + dataDate(plan.inventoryDataAsOf(), false)
                + ". Items with missing or negative inventory, no linked supplier, no positive recorded purchase cost, or zero recent demand after earlier demand do not get order-ready quantities; inventory older than 24 hours only blocks draft ordering; public holidays and store events are not included.";
    }

    private static String localDate(LocalDate value, boolean chinese) {
        return value == null ? (chinese ? "未知" : "unknown") : DateTimeFormatter.ISO_LOCAL_DATE.format(value);
    }
}
