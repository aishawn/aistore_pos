package com.orithos.modules.ai.answer;

import com.orithos.modules.ai.agent.CapabilityDefinition;
import com.orithos.modules.ai.agent.CapabilityRegistry;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Deterministic, permission-aware help: what the read-only Q&A can answer for this role. */
@Service
public class CapabilityDirectoryService {
    private static final Pattern QUESTION = Pattern.compile(
            "(?is).*(?:你|助手).{0,10}(?:能|会|可以).{0,8}(?:回答|查询|做什么|干什么|帮什么).*"
                    + "|.*(?:支持|可以问|能问|能查).{0,8}(?:哪些|什么).{0,8}(?:问题|能力|指标|数据|报表).*"
                    + "|.*(?:哪些问题|什么问题|什么数据).{0,8}(?:能问|可以问|支持|能查).*"
                    + "|.*(?:我这个角色|我的角色|这个账号|当前账号).{0,14}(?:能|可以).{0,8}(?:看|用|查|访问|回答).{0,8}(?:哪些|什么).*"
                    + "|.*我的权限.{0,12}(?:能|可以).{0,8}(?:做|用|查|看)什么.*"
                    + "|.*\\bwhat\\s+can\\s+(?:you|this\\s+assistant|i)\\s+(?:answer|ask|query|do)\\b.*"
                    + "|.*\\b(?:what|which)\\s+(?:questions?|queries|data)\\s+(?:can|do)\\s+(?:you|i)\\s+(?:answer|ask|query)\\b.*"
                    + "|.*\\bwhat\\s+(?:features?|capabilit(?:y|ies)|permissions?)\\s+(?:can|do)\\s+(?:my\\s+role|i)\\s+(?:use|see|access|ask)\\b.*"
                    // Bare capability questions ("可以做什么？", "能做什么", "有什么功能")
                    // reached the free-form model and answered inconsistently; the
                    // permission-aware registry list is the deterministic source.
                    + "|^(?:请问)?(?:你|你们|助手)?(?:都)?(?:能|可以|会)(?:做|干|问|查)(?:些什么|什么|啥|哪些事|哪些)(?:事情|事|东西)?[?？!！。\\s]*$"
                    + "|^(?:请问)?(?:你|你们|助手)?有(?:什么|哪些)(?:功能|能力|用途)[?？!！。\\s]*$"
    );
    private static final Set<String> SALES = Set.of(
            "report_sales", "report_qty", "report_aov", "report_sales_adjustments", "report_payment_mix",
            "report_top_product", "report_top_product_revenue", "report_top_product_profit",
            "report_top_product_margin", "report_top_category");
    private static final Set<String> OPERATIONS = Set.of(
            "report_inventory_health", "report_stock", "report_stock_summary", "report_dead_stock",
            "report_stock_value", "report_register_closures", "report_purchase_summary");
    private static final Set<String> COST = Set.of(
            "report_stock_value", "report_top_product_profit", "report_top_product_margin");

    private final CapabilityRegistry registry;

    public CapabilityDirectoryService(CapabilityRegistry registry) {
        this.registry = registry;
    }

    public String answer(String question, TenantContext tenant) {
        boolean chinese = containsChinese(question);
        List<CapabilityDefinition> allowed = new ArrayList<>();
        if (tenant != null && tenant.canQueryReport()) {
            for (CapabilityDefinition capability : registry.agentCapabilities()) {
                if (COST.contains(capability.id()) && !tenant.canQueryCost()) continue;
                if ("report_customer_owing_summary".equals(capability.id()) && !tenant.canViewCustomers()) continue;
                allowed.add(capability);
            }
        }
        Map<String, List<CapabilityDefinition>> groups = new LinkedHashMap<>();
        groups.put("销售、利润与支付", new ArrayList<>());
        groups.put("库存、班次与采购", new ArrayList<>());
        groups.put("客户", new ArrayList<>());
        for (CapabilityDefinition capability : allowed) {
            if (SALES.contains(capability.id())) groups.get("销售、利润与支付").add(capability);
            else if (OPERATIONS.contains(capability.id())) groups.get("库存、班次与采购").add(capability);
            else groups.get("客户").add(capability);
        }
        StringBuilder out = new StringBuilder(chinese
                ? "以下是我在当前门店和账号权限下能回答的只读问答能力（不是全部页面功能；写操作仍走页面确认）："
                : "These are the read-only Q&A capabilities available to this account and store (not every page function; writes still use the confirmed page workflow):");
        for (Map.Entry<String, List<CapabilityDefinition>> group : groups.entrySet()) {
            boolean customerDirectory = "客户".equals(group.getKey()) && tenant != null && tenant.canViewCustomers();
            if (group.getValue().isEmpty() && !customerDirectory) continue;
            out.append(chinese ? "\n\n【" + group.getKey() + "】" : "\n\n[" + englishGroup(group.getKey()) + "]");
            for (CapabilityDefinition capability : group.getValue()) {
                out.append(chinese ? "\n- " + capability.title() + "：" + capability.description()
                        : "\n- " + capability.id() + ": " + capability.description());
            }
            if (customerDirectory) {
                out.append(chinese
                        ? "\n- 客户目录与欠款筛选：按权限查询具名客户资料、欠款客户数量和筛选列表（现有确定性目录路径）"
                        : "\n- Customer directory and owing filters: permission-scoped named profiles, owing counts and filtered lists");
            }
        }
        out.append(chinese
                ? "\n\n另外还支持商品目录数量、商品名称/条码查找，以及常规页面帮助和导航。"
                : "\n\nAlso available: catalogue product counts, product name/barcode lookup, and ordinary page help/navigation.");
        if (tenant != null && tenant.canQueryReport()) {
            out.append(chinese ? "\n\n【专用只读能力】" : "\n\n[Specialised read-only answers]");
            out.append(chinese
                    ? "\n- 门店级销量或净销售额预测（默认明天/未来天数；带模型、回测和限制；不做 SKU 级预测）"
                    : "\n- Store-level units or net sales forecast (tomorrow/future horizon; model, backtest and limitations; no SKU-level forecast)");
            if (isAdmin(tenant)) {
                out.append(chinese
                        ? "\n- 已核验竞品价格（仅管理员；只读已审核且未过期观察）"
                        : "\n- Verified competitor prices (administrator only; read-only and current verified observations)");
            }
        }
        out.append(chinese
                ? "\n\n目前会明确拒绝而不是猜数的范围：促销效果/生效状态、礼品卡余额或销售、积分余额/总账、员工销售排行、SKU 级预测、未收货采购、供应商付款、不同单位的直接比较。"
                : "\n\nExplicitly unavailable rather than guessed: promotion attribution/active status, gift-card balances or sales, loyalty points balances/ledger, employee sales rankings, SKU-level forecasts, unreceived purchase orders, supplier payments, and direct comparison across different units.");
        if (allowed.isEmpty()) {
            out.append(chinese
                    ? "\n\n当前角色没有可用的报表问答权限；如有需要请联系管理员分配报表查询权限。"
                    : "\n\nThis role currently has no report-query permissions. Ask an administrator for report access if needed.");
        }
        return out.toString();
    }

    public static boolean matches(String question) {
        return question != null && QUESTION.matcher(question).matches();
    }

    private static String englishGroup(String key) {
        return switch (key) {
            case "销售、利润与支付" -> "Sales, profit and payments";
            case "库存、班次与采购" -> "Inventory, registers and purchasing";
            default -> "Customers";
        };
    }

    private static boolean isAdmin(TenantContext tenant) {
        return tenant.authorities() != null && tenant.authorities().contains("ROLE_ADMIN");
    }

    private static boolean containsChinese(String value) {
        return value != null && value.chars().anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN);
    }
}
