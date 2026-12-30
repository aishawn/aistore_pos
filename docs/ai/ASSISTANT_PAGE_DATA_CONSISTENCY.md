# 插件 AI 与页面数据口径统一设计

Status: active (2026-12-29) · Scope: Orithos POS `pos-api` + `pos-ui` (SKR / Demo 共用)

## 1. 目标

插件（Orithos Assistant / Orthos Assistant）回答里的每一个数字、每一条"需要补货 / 需要核对"列表、
每一句规模描述（覆盖天数、单位、SKU 数、门店范围、数据时间），都必须能对应到 Orithos 页面上
同一个可见指标、同一份数据、同一套过滤与四舍五入规则。页面和插件不允许各自实现同一口径。

判定标准（可验证）：

1. 对同一门店、同一时刻、同一业务日，**页面展示值 == 插件回答值**（允许因页面分页只差截断，
   但插件必须标注截断前的完整数量）。
2. 每个数字带口径：指标名、状态过滤、业务日期/时区、单位（件/箱/元）、是否含退款、
   是否只看在售（ACTIVE）、数据新鲜度（数据时间 / 部分数据原因）。
3. 列表项原因一致：页面上某 SKU 不在可下单列表里，插件不能把它当作可下单数量报出；
   反之页面列出的可下单行，插件不能漏掉。
4. 数据不完整时的语义一致：未纳入计算的商品说明为"需要核对资料/暂未纳入"，而不是
   让用户误以为这些商品没有需求。

## 2. 分层：单一权威来源

```
Orithos 账本 (PostgreSQL: sale / sale_item / product / product_inventory / ...)
        │
        ▼
领域 Service（唯一计算点，无 UI / 无 AI 逻辑）
  ReportQueryService     补货 ReplenishmentWorkspaceService    定价 PriceSuggestionService
        │                         │                                     │
        ├──────────────┬──────────┴──────────┬──────────────┐          │
        ▼              ▼                     ▼              ▼          ▼
   页面 REST API   插件只读 Brief /     插件助手报表     AI 决策/影子   Quick Command 预览
  (/api/reports,   Preview 端点         (/reports/*)                        │
   /api/stock/…)   (Controller 复用)
        │                                │
        ▼                                ▼
   页面组件只做展示             插件只做序列化/自然语言表达（数字全部来自同一对象）
```

硬规则：

- **插件不得重算指标。** `ReplenishmentChatBrief`、`StoreOpportunitiesBriefService`、
  `AiCommandService.replenishmentPreview`、`AiDecisionService` / `AiDecisionShadowScheduler`
  只允许调用权威 Service 得到同一快照对象，再取字段拼文案。
- **同一对象供两端序列化。** 页面 API 返回 `ReplenishmentWorkspaceView`（含 `snapshot`），
  插件端点返回 `AssistantReplenishmentPreviewResponse`（由同一个 `ReplenishmentPlan` 映射），
  brief 文案也从该对象取数。
- **模板 SQL 只作为低权限只读层**（`orithos_ai_ro` 角色 + `ai_rpt_*` 视图），
  其视图与过滤条件必须与 `ReportQueryService` 保持一致；能用领域查询的意图不再走模板。
- **不复制算法。** 例：补货数量、状态分类、`risk`、`dataIssues` 只有
  `ReplenishmentDecisionEngine` / `ReplenishmentWorkspaceService` 一份实现。
- **文案由字段驱动。** 回答里的"部分商品数据不全"必须由 `reviewRequiredCount` / `dataGapCount`
  驱动，不在文案层另写"排除数量 = 总数 - top.size()"。

## 3. 统一口径登记表

| 领域 / 指标 | 唯一权威来源 | 状态过滤 | 时间口径 | 单位 | 页面消费 | 插件消费 | 本轮状态 |
|---|---|---|---|---|---|---|---|
| 待补货 SKU 数（To order 424） | `ReplenishmentWorkspaceService.replenishmentSnapshot()` | `suggestedQuantity > 0 && recommendationStatus == READY` | 当前库存 + AI forecast v8 / rules_v1（与页面同算法） | 行（SKU） | `OdooReplenishmentPage` `orderReadyItems.length` | `/api/ai/assistant/replenishment-report` `itemsNeedingOrder`、chat brief、store opportunities brief、quick command | ✅ 已统一（424 = 424） |
| 待补货件数（12,342 units） | 同上 `toOrderUnits` | 同上 | 同上 | 件（units） | `totalOrderReadyUnits` | `preview.toOrderUnits` | ✅ 已统一 |
| 紧急缺货数（278 Urgent stockouts） | 同上 `urgentStockoutCount` | `risk == HIGH \|\| (onHand <= 0 && soldUnits > 0)` | 同上 | 行 | `urgentRiskCount` / `urgent` 列表 | `preview.urgentStockoutCount` | ✅ 已统一 |
| 需核对数据（3,424 Needs data review） | 同上 `reviewRequiredCount` / `reviewIssueCounts` | `recommendationStatus == REVIEW_DATA` | 同上 | 行 | 卡片计数 + `review` 列表 | `preview.dataGapCount` + 原因统计 | ✅ 已统一（含负库存） |
| 部分数据排除 vs 可建议 | 同上：建议列表只含 READY 可下单行；需核对行保留有建议量但不计入 `itemsNeedingOrder` | 同上 | 同上 | 行 | 列表/状态徽标 | `top`（仅 READY）+ `dataGaps`（需核对原因）+ `recentDemandGapCount` | ✅ 已统一（文案从"排除"改为"需核对资料"） |
| 负库存 / 缺供应商 / 缺成本 / 近期无销量（recent demand gap） | 同上 `reviewIssueCounts` 的 `NEGATIVE_STOCK` / `SUPPLIER_*` / `REVIEW_COST_PRICE` / `RECENT_DEMAND_GAP` | 同上 | 同上 | 行 | `negativeStockCount` / 下拉筛选 `missing_data` 等 | `inventoryGapCount` / `supplierGapCount` / `costGapCount` / `recentDemandGapCount` | ✅ 已统一 |
| 商品目录总数 | `ai_rpt_product_count`（catalogue-confirmed 范围） | 全部非删除状态（与 `/api/products` 一致） | — | 个 | `/api/products` `total` | `product_count` 回答与卡片 | ✅ 本轮修复（此前 489 vs 424/489 vs 4491） |
| 可售商品数 | 同上 | `status == ACTIVE` | — | 个 | 商品页仅展示 ACTIVE 或在售筛选 | `product_count` 回答中"其中可售 N 个" | ✅ 本轮修复 |
| 库存 / 在手件数 | `ReportQueryService` / `ai_rpt_inventory` JOIN `ai_rpt_product` | `p.status == 'ACTIVE'`（未删除） | 快照时间 `updated_at` | 件 | 库存页默认 `status=ACTIVE` | `report_stock`、库存汇总 | ✅ 本轮修复（`report_stock` 增加 ACTIVE） |
| 销售额 / 销量 / 件数 | `ReportQueryService.REPORTABLE_SALE_STATUS_SQL` | `sale.status IN ('COMPLETED','INCOMPLETE','REFUNDED')` | 门店时区业务日 `COALESCE(business_date, DATE(local_sold_at), created_at @ store tz)` | 元（澳元含 GST）/ 件 | `/api/reports/*`、`/api/reports/native-overview` | `NativeAiReportQueryService` 权威路径、`ai_rpt_sale_item` 模板路径 | ✅ 本轮修复（视图状态与报表服务一致，退款负行净额） |
| Top 商品 / Top 品类 | 报表页按同一视图 + 业务日 | 可售/在售 | 门店时区业务日 | 元 / 件 | 报表 Top 组件 | `report_top_*` 模板或权威查询 | ✅（同一视图，见迭代项） |
| 客单价 AOV | `ReportQueryService` | REPORTABLE 状态 | 门店时区业务日 | 元 | 报表页 | `report_aov` 走权威查询 | ✅ 已在权威路径 |
| 支付方式占比 / 交接班 / 采购汇总 / 客户欠款 | `ReportQueryService` | 报表同源 | 门店时区 | 元 / 笔 | 对应报表页 | 权威查询路径 | ✅ 已在权威路径 |
| 定价建议（增价 / 缺成本） | `PriceSuggestionService.page(tenant, 0.30 margin, offset 0, limit 80)` | `RAISE` / `review_*` / `MISSING_COST` | 实时 | 元 | `/api/products/price-suggestions` 默认参数 | `NativePriceSuggestionService.detailedReview`（同参数） | ✅ 已同源 |
| 销售预测 | `StoreSalesForecastService` | 同源 | 门店时区 | 元 | 预测页 | DirectAnswer & Assistant 端点 | ✅ 已同源 |

## 4. 插件端消费规则（已落地）

- **补货**：`ReplenishmentWorkspaceService.replenishmentSnapshot(tenant[, coverageDays, limit, alcoholOnly])`
  返回 `ReplenishmentPlan`（追加 `toOrderUnits`、`urgentStockoutCount`、`recentDemandGapCount`、
  `reviewIssueCounts`、`inventoryStatus`）。`ReplenishmentWorkspaceView.snapshot` 嵌入页面响应。
  - `ReplenishmentChatBrief.brief()` 不再注入 `NativeReplenishmentService`。
  - `StoreOpportunitiesBriefService.build()`、`AiCommandService.replenishmentPreview()`、
    `AiDecisionService.previewReplenishment()`、`AiDecisionShadowScheduler.generateReplenishment()`
    全部改为调用该快照；旧 `NativeReplenishmentService` 已删除。
  - `AssistantReplenishmentPreviewResponse.from(plan)` 透出新字段，前端 `assistant-operations-preview.ts`
    做空值容错解析并展示与卡片一致的口径（部分数据 badge 按 `dataGapCount` / `inventoryGapCount` /
    `supplierGapCount` / `costGapCount` / `recentDemandGapCount`）。
  - 文案统一："需要核对资料 / 暂未纳入计算"，不再把需核对商品说成"被排除"或漏报。
- **商品计数**：回答区分"目录总数"与"其中可售"，避免页面 `products` 总数与插件"可售"口径混用；
  `productCountIsZero` 解析兼容新措辞。
- **报表**：`ai_rpt_sale_item` / `ai_rpt_customer_sale` 的状态过滤与 `ReportQueryService` 改为同一集合；
  `report_stock` 限定 `p.status = 'ACTIVE'`；权威查询路径（`NativeAiReportQueryService`）继续优先于模板 SQL。
- **不再允许的错误模式**：
  - 插件自己用 `top.size()` 充当 `itemsNeedingOrder`；
  - 插件用 `excluded = itemsNeedingOrder - items.size()` 推断"排除数量"；
  - 视图状态过滤只写 `COMPLETED` 而报表服务用 `REPORTABLE_SALE_STATUS_SQL`；
  - 员工页面默认 ACTIVE、插件查询却不限状态。

## 5. 本轮验证

- 改动文件：
  - `pos-api/src/main/java/com/orithos/modules/ai/replenishment/ReplenishmentWorkspaceService.java`
  - `.../ai/replenishment/ReplenishmentPlan.java`、`ReplenishmentWorkspaceView.java`
  - `.../ai/replenishment/ReplenishmentChatBrief.java`
  - `.../ai/replenishment/StoreOpportunitiesBriefService.java`
  - `.../ai/replenishment/AssistantReplenishmentPreviewResponse.java`（及对应 controller/consumer）
  - `.../ai/report/NativeAiReportQueryService.java`、`ReportTemplateRegistry.java`
  - `.../ai/node/ClassifyQueryNode.java`、`.../ai/PosAssistantGraphService.java`
  - `pos-api/src/main/resources/db/migration_ai_report_views.sql`
  - `pos-ui/src/components/OdooReplenishmentPage.tsx`、`pos-ui/src/lib/assistant-operations-preview.ts`
  - 相关单测（补货/助手/命令/AI 决策/报表/节点）
- 单测：本轮新增/调整后，`Replenishment*`、`StoreOpportunitiesBriefServiceTest`、
  `AiAssistantReadOnlyReportControllerTest`、`AiCommand*`、`AiDecision*` 75 项通过；
  报表/节点/卡片相关 127 项通过（命令：`mvn -q -o test -Dtest=...`）。
- 契约测试（2026-12-30）：
  - 共享 fixture `pos-api/src/test/resources/assistant/replenishment-alignment-fixture.json`
    同时被 `AssistantReplenishmentAlignmentContractTest`（Java，4 项）与
    `pos-ui/src/lib/replenishment-assistant-alignment.test.ts`（Node，3 项）读取。
  - 断言页面快照字段、页面商品行本地推导（`replenishment-headline.ts`，同时是页面旧
    payload 的 fallback）与插件 preview 卡片（经 `readOperationsPreview` +
    `parseReplenishmentBrief`）的 KPI 完全一致；`StoreOpportunitiesBriefService` 的
    replenishment section 与 preview 逐字段相等；chat brief 文案引用同一 snapshot。
  - `assistant-operations-preview.ts` 新增导出 `normalizeReplenishmentPreviewPlan`
    做字段校验、数值归一化与 `reviewIssueCounts` 清洗，旧 API 缺新增字段时回退旧语义。
- 线上验证（上一轮已部署）：SKR 424 SKU / 12,342 件 / 278 紧急缺货 / 3,424 需核对，
  页面与 `/api/ai/assistant/replenishment-report`、chat brief 一致。

## 6. 仍存差异与迭代路线

P0（下一轮优先）：

1. **业务日兜底时区**：`ai_rpt_sale_item` / `ai_rpt_customer_sale` 当前用
   `COALESCE(s.business_date, DATE(COALESCE(s.local_sold_at, s.created_at)))`，其中
   `DATE(created_at)` 随数据库会话时区，而 `ReportQueryService` 用
   `DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE <store tz>)`。无 `business_date` 且无
   `local_sold_at` 的历史行在午夜附近可能跨日差异。修复方向：视图不自行判定时区，
   由应用层按 `ReportQueryService` 计算业务日（模板 SQL 参数化 `timezone`）或在 view 中 JOIN
   `settings(company.timezone)`。
2. **日报表明细模板 `dataAsOf`**：`report_sales` / `report_qty` 的 `sales()` 返回按业务日分组行，
   未带 `dataAsOf`；补上与 `nativeSalesByDay` 相同的 `MAX(sold_at)` 数据时间，页面同样显示。
3. **库存价值公式**：插件 `report_stock_value` 模板按 `case_cost/case_quantity` 优先于 `cost`
   服务端计算；页面 `pos-ui/src/lib/inventory-report.ts` 的 `totalStockValue` 为前端汇总。
   改为页面调用同一服务端库存估值端点（或同公式共享），并以 P0 对齐测试锁定。
4. **AI 模板 SQL 与报表页分页口径**：模板 `LIMIT` 与页面分页不同（Top 10、死库存 50 行），
   插件输出需标注"前 N 条"并透出完整总数（当前无总数列）。
5. **死库存状态**：`report_dead_stock` 尚未限定 `p.status = 'ACTIVE'`（页面默认 ACTIVE），
   需确认后在模板/权威查询二选一并加口径测试。

P1：

6. **结构化契约测试**：补货领域已完成（Java + Node 共用 fixture，见第 5 节）；待扩展到
   报表/库存/定价（对同一数据库 fixture 同时调用页面 service 方法与插件
   `NativeAiReportQueryService` / `PriceSuggestionService` 路径，断言每个字段相等）；
   新增页面 KPI 时同 PR 必须更新契约测试。
7. **口径元数据随回应返回**：插件每个回答附带 `metrics`（name, value, unit, filter, period,
   timezone, dataAsOf, freshness），前端统一渲染"口径条"，减少自然语言歧义。
8. **Deep link 双向一致**：插件"打开补货/库存"链接必须带与回答相同的筛选（coverage/供应商/状态），
   页面落地后计数与插件一致。
9. **NL2SQL / 兜底路径**：确保无模板可用的兜底问题不会以"自由生成 SQL 自由算数"绕过权威口径；
   无法保证一致时明确拒绝并说明需要的能力（而不是返回可能对不上的数字）。
10. **回归监控**：部署后读 store-scoped 端点与页面渲染值做自动化对账（只读），差异告警。

## 7. 防回归检查清单

- 新增/修改指标时：只在一个 service 加字段；页面 API 与插件 preview/brief 从同一对象取值；
  更新 `ASSISTANT_PAGE_DATA_CONSISTENCY.md` 登记表；补契约单测。
- 新增 SQL 模板时：只查 `ai_rpt_*` 视图；视图状态过滤必须引用与 `ReportQueryService`
  相同的语义并在注释里写明；禁止 `GRANT` 基础表给 `orithos_ai_ro`。
- 回答文案中出现数字/计数时：只能引用结构化字段，禁止在文案层做 `size()` 推断或再计算。
- PR 检查：同一指标的页面单测与插件单测断言同一预期值。

## 8. 2026-12-30 采购单口径修复记录

- **现场问题**：插件问“最近有下采购单么？”返回“暂时无法读取采购单记录，请稍后重试”。
  根因有两层：(1) 生产磁盘 100% 导致 AI 只读视图不可用（运维已清理 WAL/槽，slots 与
  `max_slot_wal_keep_size` 属运维变更，不在本仓库）；(2) 视图恢复后插件累计 **2568** vs
  页面累计 **2487**（SKR，81 条隐藏的旧 Shopfront 重复单被插件计入），SCA 近 30 天
  插件 **19** 条“未取消” vs 页面 **20** 条（页面列表含 1 条 CANCELLED）。
- **统一口径（来源：页面 `OrderMapper.xml` `filters`，不是 AI 单独定义）**：
  `type = 'ORDER'`、租户 outlet 存在且 `deleted_at IS NULL`、`NOT EXISTS` 旧 Shopfront
  重复单隐藏规则（`shopfront_purchase_order_business_mapping` + 已映射/回执/被合并豁免）、
  **包含所有状态**；“进行中”=`OPEN`/`SENT`/`PARTIALLY_RECEIVED`；“最近”窗口按业务日
  `order_date` 闭区间过滤。
- **实现**：
  - `AiReportTenantProvisioner.PURCHASE_VIEW_SQL`：`ai_rpt_purchase_order` 视图 SQL 应用同一
    页面可见性规则（`%1$d` outlet 参数重写；`ai_rpt_purchase_order_item` 同步参数化）。
    `AiReportDataSourceRegistry.jdbc(outletId)` 每次 `ensureOutlet` 都 `CREATE OR REPLACE VIEW`，
    部署后下一次 AI 查询即生效。
  - `ReportQueryService.purchaseOrderCounts`：total/outstanding 走同一可见性与状态规则。
  - `NativeAiReportQueryService.recentPurchaseOrders`：窗口内总数 = 页面列表 total（含取消），
    追加 `cancelled_orders`，行集合 = 页面默认列表（含 CANCELLED）；
    `RecentPurchaseOrders` 追加 `cancelledOrderCount`（保留 6 参兼容构造器）。
  - `DirectAnswerService.recentPurchaseOrdersAnswer`：文案输出“共 N 条采购单（其中 C 条已取消、
    N-C 条未取消）”，不再把“未取消”当作总数；已有成功/失败分类提示保留。
  - 所有 AI 报表 `catch` 补 `log.warn`（intent/query、outlet、异常类型与 message；不含 SQL/凭据）。
- **测试与验收**：
  - `AiReportPurchaseViewSqlTest` 锁定视图可见性 SQL；`NativeAiReportQueryServiceTest` 覆盖
    `cancelled_orders` 与行 SQL 不按状态过滤；`DirectAnswerServiceTest` 覆盖中英文取消计数文案。
  - 生产只读验证（2026-12-30，SQL 与 `PURCHASE_VIEW_SQL` 同文）：SKR total=2487、outstanding=4、
    12/01–12/30=63；SCA total=626、outstanding=0、12/01–12/30=20（cancelled=1），与
    `/api/orders` 页面计数一致。
