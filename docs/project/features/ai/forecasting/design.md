# 销量预测与补货：设计与实现

更新日期：2026-12-30；保护期与可解释性实现见提交 `fc7ea89948d6139a28861250f9d71b4687160ba8`，在途库存修正见 `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f`，覆盖情景与交期缺口提示见 `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`，缺失交期 SKU 明细见 `b6c41a299bcd77113c1538645b0e90875f5e166a`（UI token 对齐 `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`），历史基线见[基线](../../../baseline.md)。负责人待指定。

## 业务与数据流

Orithos 后端按门店/货品读取原生销售、库存、成本、售价、供应商、箱规/MOQ → 在预测服务可用且该商品预测可用时调用 forecast-service；否则显式使用近期加权需求规则 → 计算保护期目标库存并扣除现有与在途 → 人工审核。当前补货工作区接口是 `GET /api/replenishment/plan`。它不读取 Odoo，也不创建采购单；RFQ/采购草稿仍由单独门禁和人工确认控制。

## 建议算法（2026-12-30）

- `coverageDays` 是用户选择的复核覆盖 `C`（默认 21 天），不是总保护期。记录的交期 `L` 为正数时保护期 `P = C + L`；`L` 缺失时 `L = 0`，该行会带 `LEAD_TIME_MISSING` 警告并明确说明只使用复核覆盖，不会把缺失交期偷偷当“足够”。
- AI 可用时：`central = 保护窗口内 P50 日均 × P`，`buffer = max(P80 − P50, 0) 的日均 × P`，`target = central + buffer`。这里的 P80 缓冲是预测区间宽度带来的不确定缓冲，不是经覆盖率校准的 80% 服务水平保证，也尚未转化为缺货/持有成本最优解。
- 规则回退时：使用近期 28 天与前 28 天的最近需求加权（最近有需求时 0.7/0.3，否则取较大者），`target = 规则日均 × P`，不虚构 P80 缓冲。
- `available = on_hand + on_order`，`shortfall = max(target − available, 0)`；按箱规向上取整，并至少满足 MOQ。`on_order` 和预测源的同步新鲜度仍按各自数据契约核对。
- 预测请求 horizon 取所有行的最大保护期，限制在 28..90 天；超过 horizon 的日需求沿用现有 `forecastDailyDemand` 的均值外推规则，不把 P80 当日保证。

## 在途库存口径（2026-12-30 后续）

- `product_inventory.on_order` 不是采购流程维护的字段，补货与预测风险读取不得再用它作为在途量。
- 共享 CTE `OpenOrderStockQuery.CTE` 按 `outlet_id + product_id` 汇总 `purchase_order.type='ORDER'` 且状态属于 `OPEN`、`SENT`、`PARTIALLY_RECEIVED` 的采购行：`remaining = max(ordered_quantity - received_quantity, 0)`。原生 Orithos 采购行的数量单位是箱，需乘以该行 `case_quantity`（无效时回退 1）；`entered_as='SHOPFRONT'` 的导入行数量已是单品单位，不再乘箱规。
- 工作区 `available = on_hand + on_order`；每日库存快照、预测风险、决策 shadow 与零售 shadow 也使用同一 CTE，避免不同接口对“在途”给出不同答案。SQL 只读，不创建或修改采购单。
- 该契约依赖当前采购写入方和 Shopfront 导入方的行单位约定；任一写入方改单位时，必须同步修改共享查询及其回归测试。线上真实单据核对仍是放行条件，本地静态 SQL 断言不能替代 PostgreSQL 执行验收。

## 审计与阻断

- 原生库存 SQL 返回真实 `pi.quantity`，负库存不再 `THEN 0` 静默归零；负库存和最近 28 天需求缺失的行保持 `REVIEW_DATA`、建议量 0。
- 只有在需求大于 0 且存在保护期缺口时，才检查供应商、成本、售价：供应商缺失/多供应商待选、成本缺失、售价缺失、售价去 10% GST 后低于 `landed_cost` 均阻断该行并归入 `REVIEW_DATA`。没有需求或库存已覆盖的行不再被这些商业字段污染为“需复核”。因此 `reviewRequiredCount` 表达真正需要人工动作的行。
- 保护期小于箱规/MOQ 触发的最小订单量时，可能按 MOQ 购买多于缺口；理由会显示缺口、最低订购量、箱规和取整结果。箱规字段仍可能缺失并按整件取整，数据 owner 仍需补齐。
- 采购草稿的阻断说明现在给出具体缺口数量：库存映射异常、负库存、过期/未验证记录、观察天数不足、快照缺口/无效快照；仍要求完整连续的原生快照。只读建议不会自动写入采购或库存。

## 可解释性 UI

- 工作区列表卡片和表格显示 `shortReason`（后端一句简略建议）及非阻断警告胶囊；缺交期、规则回退、低置信度等可被人工看到。无 `shortReason` 的旧响应回退显示 `reason`。
- 详情抽屉 `ForecastDetailDrawer` 在打开时先渲染 `RecommendationRationale`：状态、结论、逐步 `reasonParts`、阻断/警告标签；即使 forecast detail 仍在加载或请求失败，用户也能看到建议为什么成立。随后展示预测图、数据证据和决策算式（central、P80 缓冲、target、现有/在途、缺口、箱规取整）。
- API 新增字段：`ReplenishmentWorkspaceProduct.shortReason`、`warnings`，及 `ForecastCalculation.reviewDays`、`leadTimeDays`、`leadTimeAssumed`、`safetyBufferUnits`、`targetUnits`、`availableUnits`。`effectiveCoverageDays` / `coverageDays` 保留名称以兼容旧客户端，但值现在是保护期 `P`，不是旧 `max(C,L)`。

## 覆盖情景对比与交期缺口（2026-12-30 后续）

- 用户选择 21 天以外的复核覆盖（7/14/28/42 天）时，补货页额外请求同一门店、同一酒精范围/筛选模式下的 21 天计划作为“当前基线”参照，并用 `compareReplenishmentScenarios` 对比两组 READY 建议：建议件数、件数差、新增/不再需要 SKU、原 SKU 增加/减少、按已记录单位成本估算的成本差。该 21 天结果不是自动推荐目标；比较只是帮助人工看到调整覆盖的后果。
- 成本差只计算有正数已记录单位成本的行；缺成本的行单独显示“未定价、成本差未包含”，不编造成本、税费、到岸毛利或供应报价。补货草稿、MOQ/箱规取整、P80 缓冲和预测模型均不由该对比重算。
- 额外基线请求失败只在对比面板内显示错误和重试，不替换主计划，也不改变主计划的可下单状态；请求受覆盖/范围/异常模式切换保护并会取消旧请求。
- 只要存在“建议件数 > 0 且交期缺失/无效”的行，页面顶部横幅显示受影响 SKU 数、件数及供应商操作入口（单供应商直达供应商编辑页，多供应商进入供应商列表），并说明这些行仅使用复核覆盖期、不额外加交期天数。横幅不改变数据，只把已有的数据质量限制提到审批前可见的位置。
- 缺交期横幅的“View affected SKUs”可展开全部受影响行，逐行显示商品、供应商和当前建议件数（当前方案快照，不是新增订单）。说明文字明确 Shopfront 供应商记录没有履约交期字段，缺失值保持空白而不是猜测；截至 2026-12-30 对 Shopfront `SUPPLIERS_QUERY` 的核对也只看到名称、状态、账期天数、备注、联系人等字段，没有履约交期，账期天数不能当作交期。缺交期行仍只按复核覆盖期计算，不加交期天数。
- 交期仍由供应商主数据的人工维护值提供；原生采购到货历史可作为后续回填建议，但不能在本轮自动写入供应商记录。缺失值不能通过 Shopfront 字段映射“补齐”，也不能把 0 当成已确认交期。

## 接口与边界

入口：/stock/replenishment；`GET /api/replenishment/plan`（详情同一接口带 `detailProductId`）。`/api/ai/forecast/sales`、`/risks` 是同域其他预测接口，不是本补货建议的数据源。

缺货导致的销量删失不能当零需求；模型会给出 `CENSORED_DEMAND` 标记但长期缺货仍限制置信度。缺少成本/售价/供应商的行在需要下单时 REVIEW；缺交期只作为警告披露，不能据此声称交期准确。历史 qty_available(to_date) 是研究代理，不能冒充独立实盘。模型选择不得看到 holdout；较长历史不自动消除数据质量问题。RFQ 草稿、确认和自动采购分别门禁，默认人工审阅。

模型、prompt/config 和线上开关未由本次盘点确认。每轮变更记录版本，不将当前源码默认值回填到旧测试。统一配额、降级和数据契约见[AI 架构](../architecture.md)。

## 代码与原设计

- [forecast_engine.py](../../../../../forecast-service/app/forecast_engine.py)
- [schemas.py](../../../../../forecast-service/app/schemas.py)
- [ForecastClient.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/forecast/ForecastClient.java)
- [ForecastController.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/forecast/ForecastController.java)
- [README.md](../../../../../scripts/ai-eval/README.md)
- [AI_REPLENISHMENT_DECISION.md](../../../../AI_REPLENISHMENT_DECISION.md)
- [ReplenishmentWorkspaceService.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/replenishment/ReplenishmentWorkspaceService.java)
- [OpenOrderStockQuery.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/replenishment/OpenOrderStockQuery.java)
- [ReplenishmentWorkspaceView.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/replenishment/ReplenishmentWorkspaceView.java)
- [OdooReplenishmentPage.tsx](../../../../../pos-ui/src/components/OdooReplenishmentPage.tsx)（文件名沿用旧名，内容走 Orithos API）
- [ForecastDetailDrawer.tsx](../../../../../pos-ui/src/components/replenishment/ForecastDetailDrawer.tsx)
- [CoverageScenarioPanel.tsx](../../../../../pos-ui/src/components/replenishment/CoverageScenarioPanel.tsx)
- [replenishment-scenario.ts](../../../../../pos-ui/src/lib/replenishment-scenario.ts)

## 异常与兼容

遵守现有响应契约和 Orithos 门店/供应商权限；缺数据、源过期、源不可用分别说明。恢复或重试不能跨店兜底、重复提交或把未知改为零。负库存、缺失交期、缺失成本和预测源新鲜度都有各自的显式标记，不把未知静默转成零或准确值。发布前核对具体改动的 source/runtime SHA；本文不授予业务写入权限。
