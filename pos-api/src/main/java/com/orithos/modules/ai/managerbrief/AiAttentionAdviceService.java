package com.orithos.modules.ai.managerbrief;

import com.orithos.modules.ai.report.TenantContext;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Grounds an "Ask Orithos" question from an AI Today review card in the stored daily brief.
 *
 * <p>The card id is only a lookup key. The answer is built from the current tenant's brief and
 * the evidence stored with that card; the question text is never used to guess intent, filters or
 * quantities. This keeps a vague generated summary from falling into the ad-hoc SQL report path
 * or the stock clarification fallback, and it keeps every number traceable to recorded data.</p>
 */
@Service
public class AiAttentionAdviceService {

    public static final String INTENT = "brief_attention";
    public static final String FAST_PATH_ID = "manager_brief_attention";
    public static final String DATA_SOURCE = "orithos_daily_brief";

    private final AiManagerDailyBriefService briefs;

    public AiAttentionAdviceService(AiManagerDailyBriefService briefs) {
        this.briefs = briefs;
    }

    /**
     * Finds the card in the tenant-scoped brief that the AI Today page is currently showing.
     * The brief service is the same read path as the page, so visibility rules (outlet, cost
     * permission, latest revision) are identical.
     */
    public Optional<Advice> lookup(TenantContext tenant, String rawCardId) {
        String cardId = rawCardId == null ? "" : rawCardId.trim();
        if (tenant == null || cardId.isEmpty() || cardId.length() > 160) return Optional.empty();
        AiManagerDailyBriefResponse brief = briefs.getOrRefresh(tenant, false);
        if (brief == null || brief.cards() == null) return Optional.empty();
        return brief.cards().stream()
                .filter(card -> card.id() != null && cardId.equals(card.id()))
                .findFirst()
                .map(card -> new Advice(brief, card));
    }

    public String answer(Advice advice, boolean chinese) {
        return compose(advice.brief(), advice.card(), chinese);
    }

    public record Advice(AiManagerDailyBriefResponse brief, AiManagerDailyBriefResponse.Card card) { }

    /** English when chinese is false, Simplified Chinese when true. Never calls a model. */
    public static String compose(AiManagerDailyBriefResponse brief, AiManagerDailyBriefResponse.Card card,
                                 boolean chinese) {
        String type = card.type() == null ? "" : card.type().trim().toUpperCase(Locale.ROOT);
        return switch (type) {
            case "INVENTORY_DATA_QUALITY" -> inventoryQuality(brief, card, chinese);
            case "NEGATIVE_STOCK" -> stockGap(card, false, chinese);
            case "RECENT_SALES_NO_STOCK" -> stockGap(card, true, chinese);
            case "SUPPLIER_DATA_MISSING" -> supplierMissing(card, chinese);
            case "COST_DATA_MISSING" -> costMissing(card, chinese);
            case "STORE_GROSS_PROFIT" -> grossProfit(card, chinese);
            case "STORE_REVENUE_TREND" -> revenueTrend(card, chinese);
            case "COST_ABOVE_PRICE" -> costAbovePrice(card, chinese);
            case "REFUND_ANOMALY" -> refundAnomaly(card, chinese);
            case "EXPIRING_STOCK" -> expiringStock(card, chinese);
            default -> generic(card, chinese);
        };
    }

    // ---------------------------------------------------------------------------------------
    // Inventory data quality
    // ---------------------------------------------------------------------------------------

    private static String inventoryQuality(AiManagerDailyBriefResponse brief, AiManagerDailyBriefResponse.Card card,
                                           boolean chinese) {
        Map<String, Object> ev = evidence(card);
        String status = text(ev, "status");
        if (status.isEmpty()) status = "REVIEW";
        Double coverage = number(ev, "coverage");
        Double expected = number(ev, "expectedProducts");
        Double captured = number(ev, "capturedProducts");
        Double gapDays = number(ev, "gapDays");
        Double invalidSnapshots = brief.dataQuality() == null ? null : number(brief.dataQuality().invalidSnapshots());
        Double observedDays = brief.dataQuality() == null ? null : number(brief.dataQuality().observedDays());
        String date = brief.businessDate() == null ? "" : brief.businessDate().toString();
        List<String> facts = new ArrayList<>();
        boolean hasCoverage = coverage != null && expected != null && captured != null && expected > 0;
        if (hasCoverage) {
            String missing = plain(Math.max(0d, expected - captured));
            if (chinese) {
                facts.add("商品覆盖率 " + coveragePercent(coverage) + "%：应有 " + plain(expected) + " 个商品，已记录 "
                        + plain(captured) + " 个" + (expected > captured ? "，" + missing + " 个没有库存记录" : ""));
            } else {
                facts.add("Product coverage was **" + coveragePercent(coverage) + "%**: " + plain(captured) + " of "
                        + plain(expected) + " expected products had a recorded stock value"
                        + (expected > captured ? ", leaving " + missing + " without one" : ""));
            }
        }
        if (invalidSnapshots != null && invalidSnapshots > 0) {
            facts.add(chinese ? "有 " + plain(invalidSnapshots) + " 个无效快照"
                    : plain(invalidSnapshots) + (invalidSnapshots == 1 ? " invalid snapshot" : " invalid snapshots"));
        }
        if (gapDays != null && gapDays > 0) {
            facts.add(chinese ? "缺失 " + plain(gapDays) + " 天库存历史" : plain(gapDays) + " missing inventory days");
        }
        if (observedDays != null && observedDays > 0) {
            facts.add(chinese ? "已观察 " + plain(observedDays) + " 天库存历史" : plain(observedDays) + " days of inventory history observed");
        }

        String why;
        if ("UNAVAILABLE".equalsIgnoreCase(status)) {
            why = chinese ? "本次检查没有可用的库存快照，因此无法验证库存数量。"
                    : "No usable inventory snapshot was available for this check, so stock quantities could not be verified.";
        } else if ("STALE".equalsIgnoreCase(status)) {
            why = chinese ? "覆盖率低于 50%，快照不足以用于验证库存。"
                    : "Coverage is below 50%, so the snapshot is not complete enough to verify stock.";
        } else if ("REVIEW".equalsIgnoreCase(status) && coverage != null && coverage >= 0.85d) {
            why = chinese ? "FRESH 要求所有应有商品都有库存记录、覆盖率达到 85% 以上，并且每条记录都在最近 26 小时内更新。本次覆盖率高于 85%，但状态仍为 REVIEW，说明并非每条库存记录都齐全且最新。"
                    : "A FRESH result requires every expected product to have a stock record, coverage of at least 85%, and each record updated within the last 26 hours. Coverage was above 85% but the status is still REVIEW, so not every stock record is present and current.";
        } else if ("REVIEW".equalsIgnoreCase(status)) {
            why = chinese ? "REVIEW 表示库存数据只得到部分验证：覆盖率低于 85% 的 FRESH 标准，和/或部分记录不是最新的。"
                    : "REVIEW means the inventory data is only partly verified: coverage is below the 85% FRESH threshold and/or some records are not current.";
        } else if ("FRESH".equalsIgnoreCase(status)) {
            why = chinese ? "本次检查状态为 FRESH。这张提醒可能来自较早版本的简报，请以最新简报为准。"
                    : "The current check is FRESH. This card may come from an earlier review; use the latest brief.";
        } else {
            why = chinese ? "状态为 " + safeInline(status) + "，库存数据尚未达到已验证标准。"
                    : "The status is " + safeInline(status) + "; inventory data has not reached the verified standard.";
        }
        boolean incompleteCapture = expected != null && captured != null && captured < expected;
        String draftNote = chinese
                ? (incompleteCapture || (invalidSnapshots != null && invalidSnapshots > 0)
                    ? " 本简报还显示：库存记录不完整（或存在无效的每日快照）。即使覆盖率和时效恢复为 FRESH，在这些问题解决前仍不满足补货草稿的数据条件。"
                    : " 本简报显示库存记录和每日快照完整；在覆盖率和时效恢复为 FRESH 前仍不满足补货草稿的数据条件。")
                : (incompleteCapture || (invalidSnapshots != null && invalidSnapshots > 0)
                    ? " This brief also shows incomplete stock records and/or invalid daily snapshots. Even after coverage and freshness return to FRESH, replenishment drafts remain ineligible until those data issues are resolved."
                    : " This brief shows complete stock records and daily snapshots; replenishment drafts remain ineligible until coverage and freshness return to FRESH.");
        String factsEn = facts.isEmpty() ? "" : "\n\n**What the brief records**\n" + bulletLines(facts);
        String factsZh = facts.isEmpty() ? "" : "\n\n**简报记录的数据**\n" + bulletLines(facts);
        if (chinese) {
            return "**库存数据需要核对**\n\n" + date + " 的库存检查结果为 **" + safeInline(status) + "**。"
                    + (facts.isEmpty() ? "" : factsZh)
                    + "\n\n**为什么会标记**\n" + why
                    + "\n\n**下一步**\n"
                    + "1. 打开[库存 → 补货](/stock/replenishment)，查看哪些库存记录或快照捕获需要处理。\n"
                    + "2. 修正缺失或过期的库存记录，从数据源重新同步库存并重新运行每日检查，确认状态变为 FRESH 且每日快照完整。" + draftNote + "\n"
                    + "3. 在此之前，不要基于这份快照创建补货草稿，也不要把这些库存数量视为已经完全验证。\n\n"
                    + "**这份简报不能说明什么**\n它只提供整体覆盖率、时效和质量计数，不列出受影响的商品，也不说明原因。我没有修改任何库存、价格或订单。";
        }
        return "**Inventory data needs review**\n\nThe inventory check returned **" + safeInline(status)
                + "** for the business date " + date + "." + factsEn
                + "\n\n**Why it was flagged**\n" + why
                + "\n\n**What to do next**\n"
                + "1. Open [Stock → Replenishment](/stock/replenishment) and review which inventory records or snapshot captures need attention.\n"
                + "2. Fix the missing or out-of-date stock records, refresh the inventory data from its source and re-run the daily check, then confirm the status is FRESH and the daily snapshots are complete." + draftNote + "\n"
                + "3. Until then, do not create a replenishment draft from this snapshot or treat these quantities as fully verified.\n\n"
                + "**What the brief does not show**\nIt reports aggregate coverage and quality counts only; it does not list the affected products or the cause. I have not changed any stock, prices or orders.";
    }

    // ---------------------------------------------------------------------------------------
    // Product stock exceptions
    // ---------------------------------------------------------------------------------------

    private static String stockGap(AiManagerDailyBriefResponse.Card card, boolean recentSalesNoStock, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        Double onHand = number(ev, "onHand");
        Double sold = number(ev, "recentSalesUnits");
        String name = productName(card);
        String href = href(card, "/stock/replenishment");
        String onHandText = plain(onHand);
        String soldText = plain(sold);
        if (recentSalesNoStock) {
            if (chinese) {
                return "**近期有销量，但在手库存为零**\n\n“" + name + "”近 30 天记录了 **" + soldText + " 件销量**，当前在手库存为 **" + onHandText + "**。\n\n"
                        + "**下一步**\n"
                        + "1. 到货架和仓库实地确认该商品是否还有实物库存。\n"
                        + "2. 如果有实物库存，检查为什么库存记录为零；如果没有，再查看是否需要补货。可在[库存 → 补货](" + href + ")核对应收货、盘点和近期库存调整。\n"
                        + "3. 任何更正都通过已批准的盘点或库存调整流程处理。不要仅凭这条提醒增加库存或下补货单。\n\n"
                        + "**这些数据能说明什么**\n来源：Orithos POS 库存记录和已完成销售。已记录的销量与在手库存不一致；简报不说明原因，也不能证明实物数量。我没有修改库存或创建订单。";
            }
            return "**Recent sales with no stock on hand**\n\n“" + name + "” has **" + soldText
                    + " units recorded as sold in the last 30 days**, while the recorded on-hand quantity is **" + onHandText + "**.\n\n"
                    + "**What to do next**\n"
                    + "1. Check the shelf and back room to confirm whether the product is physically available.\n"
                    + "2. If it is available, investigate why the stock record is zero; if it is not, check whether it needs reordering. Review receipts, counts and recent stock adjustments in [Stock → Replenishment](" + href + ").\n"
                    + "3. Use the approved stock-count or adjustment workflow for any correction. Do not add stock or place an order from this message alone.\n\n"
                    + "**What the evidence supports**\nSource: Orithos POS stock and completed-sales records. Recorded sales and recorded on-hand stock disagree; the brief does not establish the cause or prove the physical quantity. I have not changed stock or created an order.";
        }
        if (chinese) {
            return "**负库存需要核对**\n\nOrithos 记录“" + name + "”的在手库存为 **" + onHandText + "**，低于零；近 30 天记录销量为 **" + soldText + " 件**。\n\n"
                    + "**下一步**\n"
                    + "1. 暂时不要依据这条库存记录销售或创建补货单；负的在手数量不可能是实际盘点结果。\n"
                    + "2. 在[库存 → 补货](" + href + ")查看该商品最近的库存变动、收货和盘点记录。\n"
                    + "3. 查明原因后，通过已批准的盘点或库存调整流程更正，并重新运行每日检查。\n\n"
                    + "**这些数据能说明什么**\n库存余额被记录为负数；简报没有显示是哪一笔交易造成的。我没有修改库存或创建订单。";
        }
        return "**Negative stock needs reconciliation**\n\nOrithos records **" + onHandText + " on hand** for “" + name
                + "”, which is below zero. The check also reports **" + soldText + " units sold in the last 30 days**.\n\n"
                + "**What to do next**\n"
                + "1. Do not sell from this record or create a replenishment order on the strength of it; a negative on-hand quantity cannot be a physical stock count.\n"
                + "2. Check the product's recent stock movements, receipts and counts in [Stock → Replenishment](" + href + ").\n"
                + "3. Once the cause is identified, correct the balance through the approved count or adjustment workflow and run the check again.\n\n"
                + "**What the evidence supports**\nThe recorded on-hand balance is negative. The brief does not show which transaction caused it. I have not changed stock or created an order.";
    }

    private static String supplierMissing(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        String issue = text(ev, "issue").toUpperCase(Locale.ROOT);
        String name = productName(card);
        String href = href(card, "/products");
        boolean selection = "SELECTION_REQUIRED".equals(issue);
        if (chinese) {
            return "**供应商资料需要核对**\n\n商品目录检查发现“" + name + "”的供应商资料"
                    + (selection ? "需要选择主要供应商。" : "缺失。") + "\n\n"
                    + "**下一步**\n"
                    + "1. 打开[商品](" + href + ")中的该商品，"
                    + (selection ? "从已记录的供应商中选定主要供应商。" : "补充缺失的供应商资料。") + "\n"
                    + "2. 通过正常商品编辑流程保存，然后重新运行每日检查，使该商品能进入供应商比较。\n\n"
                    + "**这些数据能说明什么**\n这是商品目录资料缺口，不代表当前库存或销量有问题。我没有修改商品资料。";
        }
        return "**Supplier details need review**\n\nThe product catalogue check flagged “" + name + "” because its supplier details are "
                + (selection ? "present but no primary supplier is selected." : "missing.") + "\n\n"
                + "**What to do next**\n"
                + "1. Open this product in [Products](" + href + ") and "
                + (selection ? "choose a primary supplier from the recorded suppliers." : "add the missing supplier details.") + "\n"
                + "2. Save the change through the normal product workflow, then re-run the daily check so the product can be included in supplier comparisons.\n\n"
                + "**What the evidence supports**\nThis is a catalogue-data gap, not evidence that current stock or sales are wrong. I have not changed the product record.";
    }

    private static String costMissing(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        String name = productName(card);
        String href = href(card, "/products");
        if (chinese) {
            return "**成本资料需要核对**\n\n商品成本检查无法为“" + name + "”找到经过核验的当前单位成本。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[商品](" + href + ")中的该商品，核对采购成本记录。\n"
                    + "2. 根据可核实的进货单据补充或确认当前单位成本，然后重新运行每日检查。\n"
                    + "3. 在成本得到核验前，不要用估算成本计算毛利或作出定价决定。\n\n"
                    + "**这不代表什么**\n它不表示该商品不盈利，只表示缺少经过核验的成本。我没有修改成本或售价。";
        }
        return "**Cost data needs review**\n\nThe product cost check could not find a verified current unit cost for “" + name + "”.\n\n"
                + "**What to do next**\n"
                + "1. Open this product in [Products](" + href + ") and check its purchase cost record.\n"
                + "2. Add or confirm the current unit cost from a verifiable purchase record, then re-run the daily check.\n"
                + "3. Until the cost is verified, do not use an estimated cost for margin or pricing decisions.\n\n"
                + "**What this does not mean**\nIt does not say the product is unprofitable; it says a verified cost is missing. I have not changed costs or prices.";
    }

    // ---------------------------------------------------------------------------------------
    // Store-wide trading signals
    // ---------------------------------------------------------------------------------------

    private static String grossProfit(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        Double profit = number(ev, "grossProfit");
        Double prior = number(ev, "priorAverage");
        Double netRevenue = number(ev, "netRevenue");
        Double margin = number(ev, "marginPct");
        Double change = number(ev, "changePct");
        String href = href(card, "/reports/dashboard");
        if (chinese) {
            return "**毛利低于上周平均水平**\n\n昨日毛利为 **" + money(profit) + "**，比上周平均 " + money(prior) + " 低 **"
                    + pct(change == null ? null : Math.abs(change)) + "**。昨日不含 GST 的净收入为 " + money(netRevenue)
                    + "，简报记录的毛利率为 " + pct(margin) + "。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[报表 → 仪表盘](" + href + ")，把昨日的销售额、毛利和成本与前一周比较。\n"
                    + "2. 检查毛利下降是否来自销售额减少、折扣、较高的采购成本，或成本记录问题。\n"
                    + "3. 在改动价格或采购前核实成本与毛利；这条信号本身不会自动改价或下单。\n\n"
                    + "**这些数据能说明什么**\n来源：Orithos 已完成销售和商品成本。上周平均来自前一周有交易的日期；它不能证明下降的原因。我没有修改价格或订单。";
        }
        return "**Gross profit is below the prior-week average**\n\nYesterday's gross profit was **" + money(profit)
                + "**, which is **" + pct(change == null ? null : Math.abs(change)) + " below** the prior-week average of " + money(prior)
                + ". Yesterday's net revenue (excluding GST) was " + money(netRevenue) + " and the recorded gross margin was " + pct(margin) + ".\n\n"
                + "**What to do next**\n"
                + "1. Open [Reports → Dashboard](" + href + ") and compare yesterday's sales, gross profit and cost with the prior week.\n"
                + "2. Check whether lower sales, discounting, higher purchase costs or a cost-record issue explains the drop.\n"
                + "3. Verify costs and margins before changing prices or purchasing; this signal does not change prices or place orders.\n\n"
                + "**What the evidence supports**\nSource: Orithos completed sales and product costs. The prior average is taken from trading days in the previous week; this does not prove the cause of the fall. I have not changed prices or orders.";
    }

    private static String revenueTrend(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        Double revenue = number(ev, "revenue");
        Double prior = number(ev, "priorAverage");
        Double change = number(ev, "changePct");
        String href = href(card, "/reports/dashboard");
        if (chinese) {
            return "**营业额低于上周平均水平**\n\n昨日营业额（含 GST）为 **" + money(revenue) + "**，比上周平均 " + money(prior) + " 低 **"
                    + pct(change == null ? null : Math.abs(change)) + "**。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[报表 → 仪表盘](" + href + ")，查看昨日的交易笔数、客单价和销售构成。\n"
                    + "2. 检查昨天是否营业时间较短、比较的是正常营业日、是否有促销结束，或是否有已完成销售尚未导入。\n"
                    + "3. 在确认营业额下降是真实趋势前，不要仅凭这一条信号调整价格、人员或采购。\n\n"
                    + "**这些数据能说明什么**\n来源：Orithos 已完成销售。上周平均来自前一周有交易的日期；单日偏差不能证明长期趋势或原因。我没有修改价格或订单。";
        }
        return "**Takings are below the prior-week average**\n\nYesterday's takings (including GST) were **" + money(revenue)
                + "**, which is **" + pct(change == null ? null : Math.abs(change)) + " below** the prior-week average of " + money(prior) + ".\n\n"
                + "**What to do next**\n"
                + "1. Open [Reports → Dashboard](" + href + ") and look at yesterday's transaction count, average sale and sales mix.\n"
                + "2. Check whether shorter trading hours, a different trading day, a promotion ending or missing completed sales could explain the gap.\n"
                + "3. Do not adjust prices, staffing or purchasing from this single signal until you confirm it is a real trend.\n\n"
                + "**What the evidence supports**\nSource: Orithos completed sales. The prior average is taken from trading days in the previous week; a one-day gap does not prove a longer trend or its cause. I have not changed prices or orders.";
    }

    private static String costAbovePrice(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        Double landed = number(ev, "landedCost");
        Double catalogue = number(ev, "catalogueCost");
        Double increase = number(ev, "increasePct");
        Double sold = number(ev, "soldUnits28d");
        String name = productName(card);
        String href = href(card, "/products");
        if (chinese) {
            return "**采购成本已高于定价基准**\n\n“" + name + "”的落地采购成本为 **" + money(landed) + "**，商品目录成本为 " + money(catalogue)
                    + "，高出 **" + pct(increase) + "**。该商品近 28 天记录销量为 " + plain(sold) + " 件。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[商品](" + href + ")核对该商品的到岸成本，包括近期进货单上的采购价及相关费用。\n"
                    + "2. 如果新成本属实，用已批准的定价流程核对含 GST 的售价与毛利，并检查是否需要调价或与供应商沟通。\n"
                    + "3. 如果成本记录有误，从进货单据更正成本后重新检查；不要自动改价。\n\n"
                    + "**这些数据能说明什么**\n它对比的是到岸采购成本与设定售价时使用的目录成本，说明成本与定价基准出现差距；简报没有给出建议售价。我没有修改价格或成本。";
        }
        return "**Purchase cost is above the pricing basis**\n\nFor “" + name + "”, the landed purchase cost is **" + money(landed)
                + "** against a catalogue cost of " + money(catalogue) + " — **" + pct(increase) + " higher**. The product sold "
                + plain(sold) + " units in the last 28 days.\n\n"
                + "**What to do next**\n"
                + "1. Open the product in [Products](" + href + ") and verify the landed cost against recent purchase records.\n"
                + "2. If the higher cost is correct, review the GST-inclusive shelf price and margin in the approved pricing workflow, and check whether a price or supplier-terms change is warranted.\n"
                + "3. If the cost record is wrong, correct it from purchase records and re-run the check; do not change prices automatically.\n\n"
                + "**What the evidence supports**\nIt compares landed purchase cost with the catalogue cost the shelf price was set from. The brief does not recommend a selling price. I have not changed prices or costs.";
    }

    private static String refundAnomaly(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        Double count = number(ev, "refundCount7d");
        Double amount = number(ev, "refundAmount7d");
        Double rate = number(ev, "refundRate");
        Double priorCount = number(ev, "priorRefundCount7d");
        String href = href(card, "/reports/daily-sales");
        if (chinese) {
            return "**退款需要核对**\n\n近 7 天记录了 **" + plain(count) + " 笔退款**，金额 **" + money(amount) + "**，占记录收入的 "
                    + pct(rate) + "。前 7 天的退款笔数为 " + plain(priorCount) + "。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[报表 → 每日销售](" + href + ")查看这些退款对应的销售和原因。\n"
                    + "2. 检查是否由少数大额退款、录入错误或真实的商品问题造成。\n"
                    + "3. 如果退款记录有误，通过已批准流程更正；汇总数字本身不能证明原因。\n\n"
                    + "**这些数据能说明什么**\n来源：Orithos 已完成销售。简报只汇总笔数、金额和占比，没有逐笔明细。我没有修改或批准任何退款。";
        }
        return "**Refunds need a look**\n\nIn the last 7 days Orithos recorded **" + plain(count) + " refunds** totalling **" + money(amount)
                + "**, equal to " + pct(rate) + " of recorded revenue. The previous 7 days had " + plain(priorCount) + " refunds.\n\n"
                + "**What to do next**\n"
                + "1. Open [Reports → Daily sales](" + href + ") and review the sales and reasons behind these refunds.\n"
                + "2. Check whether a few large refunds, a data-entry error or a genuine product issue explains the change.\n"
                + "3. If a refund record is wrong, correct it through the approved workflow; the aggregate alone does not establish the cause.\n\n"
                + "**What the evidence supports**\nSource: Orithos completed sales. The brief reports count, value and share only, not individual refunds. I have not changed or approved any refund.";
    }

    private static String expiringStock(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        Map<String, Object> ev = evidence(card);
        String name = productName(card);
        String batch = safeInline(text(ev, "batch"));
        String expiry = safeInline(text(ev, "expiryDate"));
        String dateType = safeInline(text(ev, "dateType"));
        Double units = number(ev, "units");
        String href = href(card, "/stock/replenishment");
        if (chinese) {
            return "**批次即将到期**\n\n商品“" + name + "”的批次 " + (batch.isEmpty() ? "" : "“" + batch + "”")
                    + " 的记录到期日期为 **" + expiry + "**，目前仍记录有 **" + plain(units) + " 件**库存。\n\n"
                    + "**下一步**\n"
                    + "1. 打开[库存 → 补货](" + href + ")，到实际存放位置核对批次、数量和到期日期。\n"
                    + "2. 确认商品状况和日期标签后，按门店对临期或过期商品的政策处理（例如折价、退货或报废）。\n"
                    + "3. 任何库存或价格变更都通过正常流程完成；不要仅凭这条提醒自行改库存或改价。\n\n"
                    + "**这些数据能说明什么**\n来源：已收货批次记录。它显示记录的到期日期和剩余库存，但不能替代实物检查。我没有修改库存、价格或订单。";
        }
        return "**A received batch is expiring soon**\n\nFor “" + name + "”, batch " + (batch.isEmpty() ? "" : "“" + batch + "” ")
                + "has a recorded date of **" + expiry + "**" + (dateType.isEmpty() ? "" : " (" + dateType + ")")
                + " and still has **" + plain(units) + " units** recorded in stock.\n\n"
                + "**What to do next**\n"
                + "1. Open [Stock → Replenishment](" + href + ") and physically check the batch, quantity and date label.\n"
                + "2. If the item is approaching expiry, follow the store's approved policy for markdown, return or disposal; do not sell expired stock.\n"
                + "3. Make any stock or price change through the normal workflow; do not adjust stock or prices from this message alone.\n\n"
                + "**What the evidence supports**\nSource: received-batch records. It shows the recorded expiry date and remaining stock, but does not replace a physical check. I have not changed stock, prices or orders.";
    }

    private static String generic(AiManagerDailyBriefResponse.Card card, boolean chinese) {
        String title = safeInline(card.titleEn());
        if (title.isEmpty()) title = safeInline(card.titleZh());
        String name = card.productName() == null || card.productName().isBlank() ? "" : " — " + productName(card);
        String href = href(card, null);
        List<String> facts = new ArrayList<>();
        for (Map.Entry<String, Object> entry : evidence(card).entrySet()) {
            if (facts.size() >= 6) break;
            Object value = entry.getValue();
            if (value == null || value instanceof Map<?, ?> || value instanceof List<?>) continue;
            facts.add(safeInline(entry.getKey()) + ": " + safeInline(String.valueOf(value)));
        }
        String action = href == null ? "" : (chinese ? "\n\n打开[相关页面](" + href + ")查看并核对。" : "\n\nOpen the [related page](" + href + ") to review it.");
        if (chinese) {
            return "**" + (title.isEmpty() ? "今日简报提醒" : title) + name + "**\n\n今日简报标记了这项内容需要核对。"
                    + (facts.isEmpty() ? "" : "\n\n**简报记录的数据**\n" + bulletLines(facts))
                    + action + "\n\n我只引用这份简报中记录的结构化数据；没有修改库存、价格或订单。";
        }
        return "**" + (title.isEmpty() ? "Today's brief item" : title) + name + "**\n\nToday's daily brief flagged this item for review."
                + (facts.isEmpty() ? "" : "\n\n**Recorded evidence**\n" + bulletLines(facts))
                + action + "\n\nI have only used the structured data recorded in the brief; I have not changed stock, prices or orders.";
    }

    // ---------------------------------------------------------------------------------------
    // Formatting helpers
    // ---------------------------------------------------------------------------------------

    private static Map<String, Object> evidence(AiManagerDailyBriefResponse.Card card) {
        return card.evidence() == null ? Map.of() : card.evidence();
    }

    private static String productName(AiManagerDailyBriefResponse.Card card) {
        String name = card.productName();
        if (name == null || name.isBlank()) name = card.titleEn();
        return safeInline(name == null ? "" : name);
    }

    private static String bulletLines(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            if (line == null || line.isBlank()) continue;
            if (!out.isEmpty()) out.append('\n');
            out.append("- ").append(line);
        }
        return out.toString();
    }

    private static String href(AiManagerDailyBriefResponse.Card card, String fallback) {
        String value = card.detailsHref();
        if (value == null || value.length() > 240 || value.startsWith("//") || value.contains("..")
                || !value.matches("/[A-Za-z0-9_\\-/]*")) return fallback;
        return value;
    }

    /** Prevent raw catalogue/summary strings from acting as Markdown or HTML in the chat renderer. */
    private static String safeInline(String input) {
        if (input == null) return "";
        String cleaned = input.replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll("[`*_#<>\\[\\]|\\\\]", " ")
                .replaceAll(" {2,}", " ").trim();
        return cleaned.length() > 180 ? cleaned.substring(0, 177) + "..." : cleaned;
    }

    private static String text(Map<String, Object> values, String key) {
        Object value = values.get(key);
        return value == null ? "" : value.toString().trim();
    }

    private static Double number(Map<String, Object> values, String key) {
        return number(values.get(key));
    }

    private static Double number(Object value) {
        if (value instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        if (value instanceof String s) {
            try {
                double d = Double.parseDouble(s.trim());
                return Double.isFinite(d) ? d : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static DecimalFormat decimal(String pattern, RoundingMode mode) {
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(mode);
        return format;
    }

    private static String plain(Double value) {
        if (value == null) return "not recorded";
        return decimal("#,##0.##", RoundingMode.HALF_UP).format(value);
    }

    /** For percentage-point evidence values such as marginPct, increasePct and changePct. */
    private static String pct(Double value) {
        if (value == null) return "not recorded";
        return decimal("#,##0.##", RoundingMode.HALF_UP).format(value) + "%";
    }

    /** Coverage is a 0..1 fraction. Truncate decimals below 100% so 99.996% never displays as 100%. */
    private static String coveragePercent(Double fraction) {
        if (fraction == null) return "not recorded";
        double percent = Math.max(0d, fraction) * 100d;
        return decimal("#,##0.##", RoundingMode.DOWN).format(percent);
    }

    private static String money(Double value) {
        if (value == null) return "not recorded";
        return "A$" + decimal("#,##0.00", RoundingMode.HALF_UP).format(value);
    }
}
