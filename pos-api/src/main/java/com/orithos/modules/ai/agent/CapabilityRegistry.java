package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.context.ReportMetricContext;
import com.orithos.modules.ai.report.ReportTemplateRegistry;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Code-first capability catalogue for the read-only query agent.
 *
 * <p>Ids deliberately match the existing report template intents. The
 * registry adds the missing semantics, argument limits and "not for"
 * boundaries without moving any report SQL or changing any metric
 * definition. A future capability is added here and backed by an existing
 * deterministic handler; prompt text alone never makes something supported.
 * </p>
 */
@Component
public class CapabilityRegistry {
    /**
     * Slots the report pipeline adds or uses for anaphora/product focus. They
     * are not Planner input fields, but are legitimate execution fields after a
     * deterministic shortcut has selected a capability.
     */
    private static final Set<String> COMMON_EXECUTION_SLOTS =
            Set.of("from", "to", "days", "focus_product_name", "focus_product_id", "focus_product_units",
                    // Internal continuity marker only ever written by the agent
                    // adapter after a clarification; never accepted from a model plan.
                    "pending_clarification",
                    // Carried metric context written by the deterministic follow-up
                    // classifier before a period/category switch so a later
                    // "差多少？" can be answered from the previous result. These are
                    // not query filters and are never Planner input fields.
                    ReportMetricContext.PREV_VALUE, ReportMetricContext.PREV_INTENT,
                    ReportMetricContext.PREV_PERIOD_FROM, ReportMetricContext.PREV_PERIOD_TO);
    /**
     * Aliases produced by the deterministic follow-up normalisers. Planner
     * output is intentionally narrower; these fields exist so deterministic
     * product-scoped flows can be checked by the same execution contract.
     */
    private static final Map<String, Set<String>> EXECUTION_ALIASES = Map.of(
            "report_sales", Set.of("product_name", "product_id", "query", "sales_tax_basis"),
            "report_qty", Set.of("product_name", "product_id"),
            "report_top_product", Set.of("product_name", "product_id"),
            "report_top_product_revenue", Set.of("product_name", "product_id"),
            "report_stock", Set.of("product_name", "product_id")
    );

    private final List<CapabilityDefinition> definitions;
    private final Map<String, CapabilityDefinition> byId;

    public CapabilityRegistry() {
        this(defaultDefinitions());
    }

    public CapabilityRegistry(List<CapabilityDefinition> definitions) {
        if (definitions == null || definitions.isEmpty()) {
            throw new IllegalArgumentException("at least one capability is required");
        }
        Map<String, CapabilityDefinition> map = new LinkedHashMap<>();
        for (CapabilityDefinition definition : definitions) {
            if (map.putIfAbsent(definition.id(), definition) != null) {
                throw new IllegalArgumentException("duplicate capability id: " + definition.id());
            }
            if (!ReportTemplateRegistry.TEMPLATE_INTENTS.contains(definition.id())) {
                throw new IllegalArgumentException("capability has no report template handler: " + definition.id());
            }
        }
        this.definitions = List.copyOf(map.values());
        this.byId = Map.copyOf(map);
    }

    public List<CapabilityDefinition> definitions() {
        return definitions;
    }

    public List<CapabilityDefinition> agentCapabilities() {
        return definitions.stream().filter(CapabilityDefinition::agentExposed).toList();
    }

    public Optional<CapabilityDefinition> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(byId.get(id.trim().toLowerCase()));
    }

    /**
     * Execution-time allowlist for a capability. This is the same declaration
     * used by the Planner for allowed input slots plus only the server-side
     * aliases that the deterministic report normaliser may produce. Unknown
     * filters never pass silently.
     */
    public Set<String> executionSlots(String id) {
        Optional<CapabilityDefinition> found = find(id);
        if (found.isEmpty()) return Set.of();
        Set<String> allowed = new java.util.LinkedHashSet<>(found.get().allowedSlots());
        allowed.addAll(COMMON_EXECUTION_SLOTS);
        allowed.addAll(EXECUTION_ALIASES.getOrDefault(found.get().id(), Set.of()));
        return Set.copyOf(allowed);
    }

    /**
     * Compact capability manifest for the planner. Keep "not for" in the
     * manifest: adjacent report names (units vs revenue, product vs category)
     * are the exact places where a forced-fit error is most likely.
     */
    public String promptManifest() {
        return agentCapabilities().stream()
                .map(this::manifestLine)
                .collect(Collectors.joining("\n"));
    }

    private String manifestLine(CapabilityDefinition capability) {
        String fields = capability.allowedSlots().isEmpty()
                ? "无参数"
                : capability.allowedSlots().stream().sorted().collect(Collectors.joining(","));
        String limit = capability.maxLimit() == null ? "" : "；limit 上限 " + capability.maxLimit();
        return "- " + capability.id() + "：" + capability.description()
                + " 允许字段={" + fields + "}" + limit
                + "。不用于：" + capability.notFor();
    }

    private static List<CapabilityDefinition> defaultDefinitions() {
        return List.of(
                new CapabilityDefinition(
                        "report_sales", "销售额汇总",
                        "按期间汇总销售额/营业额/流水（金额，含 GST）；也可给出全店已记录商品毛利（去 GST 净销售减成本）以及 How did we do / How was trade 等营业额问法。",
                        "不是销量件数、平均客单价、订单笔数，也不是商品/品类/员工/客户/供应商排行；单品利润排行用 report_top_product_profit 或 report_top_product_margin。",
                        Set.of("from", "to", "category"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_sales_by_day", "按营业日销售额",
                        "按营业日汇总营业额（含 GST、退款后）和交易数，可答每日趋势、哪一天最高或最低；仅全部商品合计。",
                        "不是小时段、品类/商品日趋势、预测或利润；没有销售记录的日期不等于停业。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_qty", "售出件数",
                        "按期间统计已售件数，可按品类或单个商品名称过滤；bottles/cans/瓶/件等是计数单位，不是商品名。",
                        "不是销售额、客单价、购买人数或任何排行。",
                        Set.of("from", "to", "category", "query"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_sales_adjustments", "退款与折扣",
                        "按期间汇总退款金额/笔数、折扣金额、净销售额（含 GST、退款后）。",
                        "不是退款原因、支付方式拆分、商品退货明细、促销归因或净利润。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_payment_mix", "支付方式汇总",
                        "按期间和支付方式汇总已记录成交金额（含退款负数、不含找零或现金取现）。",
                        "不是交易笔数、银行结算、支付手续费或净利润。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_register_closures", "关班现金对账",
                        "按期间汇总已记录关班：应有、实点、差异（实点−应有，含备用金），并列出有差异的班次。",
                        "不是在班实时现金、销售流水、交易笔数或员工绩效。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_aov", "平均客单价",
                        "按期间计算平均客单价和销售交易笔数；how many transactions/orders/tickets 也问交易笔数。",
                        "不是销售额、销量或排行。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_top_product", "商品销量排行",
                        "按售出件数从高到低给商品排名，可按品类过滤；默认 10、最多 50。",
                        "不是按销售额排名，也不是品类、滞销、库存、员工、客户或品牌排行。",
                        Set.of("from", "to", "category", "limit"), Set.of(), 50, true, true),
                new CapabilityDefinition(
                        "report_top_product_revenue", "商品销售额排行",
                        "按销售额（金额）从高到低给商品排名，可按品类过滤；默认 10、最多 50。",
                        "不是按售出件数排名，也不是品类、库存、员工、客户或品牌排行。",
                        Set.of("from", "to", "category", "limit"), Set.of(), 50, true, true),
                new CapabilityDefinition(
                        "report_top_product_profit", "商品毛利额排行",
                        "按商品毛利额排行（折后去 GST 净额含退款冲回 −成交成本快照×净数量）；可按品类，默认最近 7 完整营业日；覆盖不足不宣布全店第一。",
                        "不是净利润、营业额、销量、毛利率排行或全店毛利；不推断原因，不含不跟踪库存的商品。",
                        Set.of("from", "to", "category", "limit"), Set.of(), 20, true, false),
                new CapabilityDefinition(
                        "report_top_product_margin", "商品毛利率排行",
                        "按商品毛利率排行（期间至少售出 5 件且净销售额为正）；默认最近 7 完整营业日；覆盖不足不宣布全店第一。",
                        "不是毛利额排行、净利润、营业额或销量；不推荐低样本或负收入商品。",
                        Set.of("from", "to", "category", "limit"), Set.of(), 20, true, false),
                new CapabilityDefinition(
                        "report_top_category", "品类销量排行",
                        "按售出件数从高到低给商品品类排名。",
                        "不是单个商品排名，也不能按客户、员工、品牌或供应商排行。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_top_category_revenue", "品类销售额排行",
                        "按期间商品品类销售额（含 GST）从高到低排名前 10；不是销量排行。",
                        "不是按销量、利润、品牌、员工或客户排行，也不能替代单个商品销售额排行。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_stock", "单品当前库存",
                        "查询一个具体商品的当前库存数量；必须提供商品名称或 SKU。",
                        "不是全店/品类库存汇总、库存价值或库存最多排行。",
                        Set.of("query"), Set.of("query"), null, true, false),
                new CapabilityDefinition(
                        "report_stock_summary", "全店库存概况",
                        "当前门店正库存总件数和负库存商品数量。",
                        "不是单个商品库存、零库存或缺货商品数、库存金额或商品目录总数。",
                        Set.of(), Set.of(), null, true, false),
                new CapabilityDefinition(
                        "report_dead_stock", "滞销商品",
                        "找出有库存但指定回溯窗口内没有销售的商品；默认 30 天，可按品类过滤。",
                        "不是销量最低或卖得最差的排行，也不是库存金额。",
                        Set.of("days", "category", "from", "to"), Set.of(), null, true, false),
                new CapabilityDefinition(
                        "report_stock_value", "库存资金占用",
                        "按当前库存成本价值（库存资金占用、库存价值、库存值、inventory value）从高到低查看商品；固定最多展示前 8 个，不支持自定义数量；受成本覆盖和权限限制。",
                        "不是库存件数、库存最多排行、销量排行或销售毛利排行；不支持指定前 N 名数量。",
                        Set.of(), Set.of(), null, true, false),
                new CapabilityDefinition(
                        "report_inventory_health", "库存健康概况",
                        "当前活跃且跟踪库存的商品：正库存、负库存、有记录为零库存、缺库存记录的 SKU 数及正负库存件数；缺行不当零。",
                        "不是补货建议、库存金额、滞销、库存最多排行、在途库存或实时盘存差异。",
                        Set.of(), Set.of(), null, true, false),
                new CapabilityDefinition(
                        "report_purchase_summary", "采购订单成本汇总",
                        "按期间和供应商汇总已收货/部分收货原生采购单的记录成本与订单数，按订单日期。",
                        "不是付款/现金流、未收订单、Shopfront全量采购支出、应付账款或商品成本重算。",
                        Set.of("from", "to"), Set.of(), null, true, true),
                new CapabilityDefinition(
                        "report_customer_owing_summary", "客户账面欠款",
                        "当前客户账户余额汇总：客户数、正欠款账户数与合计、负余额账户数与合计。",
                        "不是可收回的应收账款、账龄/坏账、单客户资料或购买排行；含未剔除的内部/记账账户。",
                        Set.of(), Set.of(), null, true, false),
                new CapabilityDefinition(
                        "report_cost_coverage", "当前商品成本覆盖",
                        "当前活跃且跟踪库存商品的单位成本覆盖：有成本/缺成本数量、覆盖率及最多10个缺成本商品名。",
                        "不是历史销售行成本快照缺口审计，不证明成本准确；无成本权限不可查，不是采购支出或毛利排行。",
                        Set.of(), Set.of(), null, true, false)
        );
    }
}
