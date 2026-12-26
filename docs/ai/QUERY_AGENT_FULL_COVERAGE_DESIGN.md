# POS 全功能准确问答：盘点、口径与实施方案

日期：2026-12-26  
代码基准：`aishawn/aistore_pos` `main` @ `88bc015f3b67ba54bc2341bc6703c107afe23a4b`  
性质：设计方案。以下为代码、迁移和现有文档的只读审计；没有查询生产行数，也没有把本方案描述为已实现能力。

关联文档：[只读 Query Agent Harness 设计](QUERY_AGENT_HARNESS_DESIGN.md)、[实现记录](QUERY_AGENT_HARNESS_IMPLEMENTATION.md)、[问题问法手册](QUERY_AGENT_QUESTION_PLAYBOOK.md)。

## 0. 决策摘要

目标不是让大模型“什么都能答”，而是让每一种合理问题都得到一种可验证的结果：**有依据的回答、精准的澄清，或说明缺什么数据的诚实拒绝**。无答案可以是正确结果，错误答案不行。

当前问题主要不在模型能力，而在信息层：

1. 聊天实际只注册了 **10 个报表能力**；其余大量 POS 功能有 API、有 UI，却没有进入统一的问答契约。
2. 单品利润不是“没有数据”。销售行有收入、税、折扣和成本快照，商品成本有采购落地成本账本；缺的是统一的毛利定义、覆盖门禁和一个按商品聚合的只读执行器。现在全店毛利能答，单品利润排行被确定性拒绝，而且不同报表的毛利公式并不一致。
3. 门店级销售预测已经存在 API 和正式页面（净销售额、件数、P50/P80/P90、回测、数据质量），但聊天前置守卫把所有“预测/明天”问题直接拒绝。应先接门店级；SKU 级仍是默认关闭或影子状态，不能在聊天里冒充生产预测。
4. 竞品价格已经有来源授权、观察、匹配审核、价格审核、过期和参考价规则，但迁移只创建了未审核来源，不能保证线上有可选数据。没有本店、本品、已验证且未过期的观察时，正确结果就是“无可用竞品价”，不能用本店售价、厂商建议价或模型记忆补齐。
5. “全功能”覆盖的是**可从系统事实回答的问题**，不是把写操作交给模型。结账、退款、调库存、改价、下单、收货仍走人工表单和已有确认/幂等流程；问答可以解释功能、查状态、给页面入口，不能自动执行。

建议先做三件事：**一套唯一口径的语义/指标目录**、**利润与预测两条只读垂直切片**、**竞品价按证据回答或明确无数据**。随后按业务域推广，最后才评估 SKU 预测、促销归因和根因分析。

---

## 1. 现状盘点

### 1.1 POS 实际功能与数据

依据：侧栏/页面、Controller、SQL schema 和迁移。这里“有入口”指当前代码存在可交互功能，不代表每个页面都已在两个门店完成上线验收。

| 业务域 | 已有功能与入口 | 可用的核心事实 | 问答现状与边界 |
|---|---|---|---|
| 销售、收银、退款 | Sell/Register；quote/checkout、挂单、退款、分次付款、现金/卡支付、折扣、开/关班、现金存取、小票 | `sale`、`sale_item`、`sale_payment`：数量、含税金额、税、折扣、舍入、退款、来源、营业日、收银员、班组、商品行成本快照 | 现在只能答销售额、件数、客单/交易数、商品/品类销量及销售额排行、全店毛利。按支付方式、退款原因、折扣、收银员、班次、逐笔查询尚未注册。导入付款可能只有 `subtype` 字符串 |
| 商品目录、价格、成本 | Products、标签/条码/标签打印、分级价格、批量改价、成本来源展示、供应商商品 | `product`、`product_price`、`product_cost`、`product_cost_observation`：目录价、阶梯价、成本、采购落地成本及观测；分类/品牌/家族/供应商字段 | 目前只能做商品名解析、销量/销售额排行和库存类查询。不能可靠回答当前价格的完整价格表、成本来源、单品毛利。品牌字段是否有可靠汇总口径需单独确认 |
| 库存、盘点 | Products 库存列、盘点 tab、库存报表、库存流水、补货、转库、盘亏盘盈查询 | `product_inventory`、库存日快照、盘点表、库存移动；当前数量、成本值、负数来源、盘点差异 | 已能答指定商品库存、正库存总量/负库存商品数、滞销、库存资金占用。库存最多排行、缺货数量、完整移动流水、按效期剩余等尚不能泛化；`on_order`、盘点应用、手工调整和流水完整性必须先验收 |
| 采购、供应商、收货 | Purchasing：Purchase Orders、Expiry review、Invoice scans、Suppliers、Stock Transfers；新建/发送/分批收货 | `purchase_order`、`order_product`、`purchase_receipt*`、`supplier`、`supply-chain` 计划/价格/优惠；订购/已收数量、箱规、成本、费用、交期、批次效期 | 当前没有采购类问答。可先做订单数/金额、未收齐、供应商、到货批次；只有 `type=ORDER` 的收货路径写库存和成本账本，调拨/退货/贷项不能当已完成的库存业务讲 |
| 顾客、会员、应收 | Customers、Balances、Gift Cards、Pricelists；客户历史、欠款、客户付款、积分/分组字段 | `customer`、`customer_payment`、分配明细、修订历史；欠款、分组、积分字段、账期、价格表 | 客户资料查询走过确定性的权限化目录路径；聊天没有一般客户分析。可先做聚合客户数、欠款、复购/排名（严格权限与去标识）；没有 append-only 积分总账，不能把积分余额当可审计事实；联系信息不进外部模型上下文 |
| 促销、礼品卡 | Promotion Categories、Pricelists、Gift Cards 余额页；促销/价表 API；礼品卡 API | promotion/criteria、price list、礼品卡余额及 movement 表 | 现在不能可靠回答“哪个促销带来多少销售”，销售行没有稳定的 promotion ID；结账实际使用的是阶梯价、家族价与 Shopfront 促销快照。礼品卡的结账/核销闭环存在已知缺口，余额不宜当财务事实。这类先标记 `NEEDS_DATA` |
| 门店、收银机、班次 | Location selector、Registers & Outlets、开/关班、Closures 报表、现金调整 | `outlet`、`register`、`register_session`、现金 movement、closure 的预计/实收/差额；销售归属到收银员/班次 | 当前不能答。可增加按门店/收银机/班次的现金差异、销售与交易数；必须由服务端 session 范围约束。closure 的交易数字段口径不能直接当已完成成交数，需用统一指标重算 |
| 员工、权限 | Users、Roles & Permissions、报告门店范围 | `app_user`、`role_permission`、`user_reporting_outlet`；销售 `user_id` | 可答本人/有权限范围内的“谁能访问什么”、按员工的聚合销售；不能向无权用户透露员工清单或薪酬类信息（目前无工时/薪资事实）。权限码在不同页面的命名也不完全一致，需建模为实际可用权限 |
| 报表与看板 | Reports：Overview、Sales、Sales forecast、Inventory、Purchase、Closures、Transfers、Profit leaks；销售历史；Dashboard/AI brief | nativeOverview、销售历史、日账、库存/采购/交班报表、预测、利润泄漏检测 | 现有聊天只覆盖其中 10 个白名单模板。报表页面有大量维度但无问答入口。先复用经过验收的同一查询服务，不能再写另一套“聊天 SQL” |
| AI、补货、定价、推荐 | AI Workspace/Assistant、每日简报、补货草稿/审批、价格建议、竞品页面、酒类推荐、发票扫描、Evaluation Lab | 预测快照、建议状态/采纳结果、受控规则、成本/税/竞品证据 | 这些是建议或预测，不是账本事实。问答可解释它们“基于什么、何时生成、置信/限制是什么”，不能把建议当成已发生销售或已执行改价 |
| 设置、集成、外围设备 | Company、Tax、Payment Methods、Receipts、Hardware、Data、Integrations、Push、Sync Health、Webhook、后厨屏、货架标签等 | 设置、同步状态、连接器数据、配置版本；部分外围功能只有 API、占位页或影子实验 | 只读的“这个设置是什么、在哪改、最近同步是否健康”可做帮助/诊断；配置值读取按权限。写设置、密钥、员工账号密码不进入问答执行；未挂载/影子/仅 API 的功能不冒充已上线能力 |

页面入口证据主要在 `pos-ui/src/lib/sidebar-navigation.ts`、`pos-ui/src/components/admin/ReportsNavigation.tsx` 和对应 `pos-ui/app/**/page.tsx`。业务字段证据见 `pos-api/src/main/resources/db/schema.sql` 及各运行时迁移。AI 目录见 `pos-api/src/main/java/com/orithos/modules/ai/agent/CapabilityRegistry.java:120-172`。

### 1.2 当前聊天能力的边界

聊天可执行的模板白名单是 `ReportTemplateRegistry` / `CapabilityRegistry` 中的 10 项：

- `report_sales`：营业额汇总，包含全店毛利（毛利还受成本/税覆盖和权限门禁限制）。
- `report_qty`：售出件数。
- `report_aov`：平均客单价与交易笔数。
- `report_top_product`、`report_top_product_revenue`：按件数/销售额的商品排行。
- `report_top_category`：品类销量排行。
- `report_stock`、`report_stock_summary`、`report_dead_stock`、`report_stock_value`：单品库存、库存概况、滞销、库存资金占用。

这条链路是可靠的起点：Planner 只选 registry 内的 capability 和槽位，不返回 SQL、数字或路由；`QueryAgentPlanValidator` 校验字段/必填/上限，报表执行仍走已有原生报表服务；回答带 `tool-result.v1` evidence、scope、period、asOf 和 coverage。不能为了“全功能”把这套约束换成自由 NL2SQL。

但当前模型也不足以直接扩到全功能：

- `CapabilityRegistry` 与十个旧 report template 一一绑定，不能自然表达预测、竞品、商品毛利、采购、班次等不同类型的执行器。
- Capability 描述按问题模板组织，而同一个指标会跨越多个模板。例如销售额、毛利、交易数都属于 sales；硬按模板名扩充会迅速产生重复口径。
- 已有模型能生成全店毛利，但 registry 的 `report_sales` 描述仍写“不是利润”；`PricingChatBrief` 仍写“未包含竞品价”，而代码已有市场参考价刹车。这类**说明与实现漂移**本身就是错误答案的来源，说明 manifest 必须从单一来源生成并做一致性测试。
- `UnsupportedQuestionScope` 在看到“预测/明天会卖/forecast”等词时直接返回拒绝，导致已有门店预测 API 无法被聊天使用；它应由可回答性判断取代，而不是删除安全边界。

### 1.3 已有相邻能力，不要重复造

| 已有能力 | 证据位置 | 对问答方案的意义 |
|---|---|---|
| 门店级销售展望 `GET /api/ai/forecast/store-sales` | `modules/ai/forecast/ForecastController.java:38-54`、`StoreSalesForecastService.java`、`StoreSalesSeasonalForecastEngine.java` | 复用其净销售额（去 GST）与件数的 P50/P80/P90、截至日期、质量、置信、回测、限制；不要另写简单移动平均冒充预测 |
| SKU 需求和影子模型 | `ForecastService.java`、`forecast-service/app/forecast_engine.py`、`SkuDemandShadowService.java` | 基线/影子存在，但默认关闭、用途受限、缺货截尾与历史数据质量未达生产承诺；需独立验收，不能借用门店模型猜某 SKU |
| 竞品观察与参考价 | `competitor_price_*` 表、`CompetitorPriceController.java`、`CompetitorReferenceService.java`、`CompetitorPriceOverviewService.java` | 复用其权限、匹配、双审、含税、有效期与来源规则；问答只读，不能绕开已验证门槛 |
| 价格建议与利润泄漏 | `PriceSuggestionService.java`、`ProfitLeakService.java`、`/api/reports/profit-leaks` | 可以改造成明确的建议/诊断能力；与确定性事实分开标注。当前定价 brief 的“不含竞品”文案需要随实现修正 |
| 现有证据和指标 | `AiAssistantController.java`、`QueryAgentEvidence`、`QueryAgentMetricsService` | 在现有 `AssistantAnswerPart.evidence` 上扩展，而不是另建一套聊天协议或指标日志 |
| 现有报表与写操作门禁 | `ReportQueryService.java`、`ReportTemplateRegistry.java`、`ReportPlanGateNode.java`，以及 AI 命令/补货审批 | 只读问答统一入口；写入保持现状的人工流程、权限、幂等、审批和参数复算 |

---

## 2. 先修“事实口径”，再扩问答

“所有有效信息”里的“有效”首先意味着**同一事实只有一个被批准的定义**。以下问题在代码审计中已经可以看到；上线利润等新能力前必须由财务/业务负责人确认并用真实样本核对。

| 问题 | 当前风险 | 本方案的决定 |
|---|---|---|
| 毛利有两种算法 | `nativeOverview` 用（收入−税）−成本，是去 GST 口径；日/周销售汇总的 `DailySalesReport` 用含 GST 的销售额−成本 | 选定一套唯一 `gross_profit` 定义：建议为**已批准税务口径下的净商品销售额（去 GST）− 同一销售行成本**。所有页面、导出、AI 共用；旧报表要么改口径并升版本，要么改名，不能同时叫“毛利” |
| 缺成本/税被填成 0 或今天的成本 | Overview 会置 null 并标记覆盖；按日/周汇总有 `COALESCE(si.cost, 当前成本)` 路径；另有 API 可能把缺税额当 0 | 缺失就是 `null`，不可用当前目录成本回填历史；返回 `coverage.complete=false`、缺失行/金额数。利润排行在覆盖不完整时不能宣布“最高” |
| 成本基准 | `sale_item.cost` 是成交时的目录成本快照；`product_cost.landed_cost` 是收货落地成本观测，用于后续定价/库存估值；`cost_basis` 目前统一写 `AS_RECORDED`，是否含税尚未确认；落地成本不含 `payment_fees` | 区分“历史已记录商品毛利”（卖时快照）与“按当前落地成本的估价/定价”；不得把今天的成本替换历史 COGS。含税/去税基准由 owner/财务确认，未确认时对用户标“估算/基准未确认”，不能叫净利润 |
| 退款/整单全退 | 退款是带 `linked_sale_id` 的负向销售；报表纳入的状态不同。需要验证“原单改 REFUNDED 后是否既剔除原单又保留负行” | 统一有符号净额口径：退款只冲减一次，整单全退后净销售/税/成本/利润为 0。把它列为 P0 回归断言，不能只靠代码推断 |
| 折扣重复扣减/促销归因 | `sale_item.total_price` 已是折后金额；销售行没有稳定的 promotion ID，结账部分路径不用促销表 | 不再从 `total_price` 二次扣折扣；可答“折后净额”“折扣金额”；“哪个促销带来多少销售”在补齐归因前是 `NEEDS_DATA`，不能用规则表猜 |
| 税基和舍入 | 售价含 GST，但各成本/售价字段的税基未完全统一；历史出现过硬除 1.1 的写法 | 用行级税率和既有 Decimal 舍入规则，按门店 `company.timezone` 划营业日；禁止问答层自算税或使用魔法常数 |
| 库存可信度 | 负库存导入后会被规范化；库存盘点/手工调整/退货是否进完整移动账本仍需逐条验收；`on_order` 可能未被维护；库存日志是销售与采购拼接 | 允许回答当前余额（明确 asOf），不可据此声称完整流水、已售罄或可承诺交期。完整移动/占用必须先补账本或把能力标为部分覆盖 |
| 礼品卡、积分 | 礼品卡的结账/核销闭环、movement 更新余额有缺口；积分没有 append-only 总账 | 余额字段可作配置查询但不是可审计财务事实；在补账本前不提供“未核销负债/积分余额明细”类确定结论 |
| 预测数据质量 | 库存快照依赖调度；缺货截尾标记不完整；可回测的促销历史有限；旧 SKU 回测 WAPE 未达原质量门槛 | 预测结果带 model、数据截止、质量、回测和限制；不足则 `INSUFFICIENT_HISTORY`/`NO_RELIABLE_FORECAST`，不用近期均值或同期数字假装预测 |
| 竞品数据 | 新表有完整治理，但旧 `product_competition_price` 也在；未审核、过期、价型不支持、含税口径未知的观察不能进入事实 | 只读统一 `verifiedForProducts` 那一套口径；旧手工表和 PENDING/REJECTED、MEMBER/MULTIBUY/CLEARANCE 等不可混算；无数据要说明缺的是来源、覆盖、审核还是有效期 |

**数据可用性必须在每次查询时计算，不从历史文档或总体覆盖率推断。** 每个指标的结果都要带 `coverage`：分母是什么、缺哪些行、排除金额/行数、是否能支持“全局最高/最低/总计”这种强结论。

---

## 3. 目标架构：从“10 个问题模板”升级为“语义层 + 受控执行器”

### 3.1 分层与职责

```mermaid
flowchart LR
  Q["用户问题 / 追问"] --> G["策略门禁<br/>租户·门店·角色·PII·写入识别"]
  G --> U["理解层<br/>拆分问题·商品/SKU解析·时间/上下文"]
  U --> P["Planner<br/>只选择指标、维度、过滤器和能力"]
  C["版本化语义目录<br/>Metric + Capability + Executor绑定"] --> P
  C --> V["计划校验器<br/>ID白名单·维度组合·必填·上限·权限"]
  P --> V
  V --> E["受控执行器"]
  E --> R["销售/库存/采购等事实读模型"]
  E --> F["预测服务<br/>独立模型结果"]
  E --> X["竞品证据库<br/>已审核观察"]
  E --> H["产品帮助<br/>版本化说明"]
  R --> A["证据组装 + 统一结果信封"]
  F --> A
  X --> A
  H --> A
  A --> O["确定性渲染器<br/>数字/表格/限制/来源"]
  O --> ANS["回答 · 澄清 · 数据不足 · 无权限 · 不支持"]
```

职责不变式：

- **模型只做理解/规划与解释**：选择已注册的 metric/capability，填结构化参数，请求澄清或声明不支持；它不生成 SQL、不计算答案数字、不新增事实、不执行写入。
- **执行器只做只读、参数化、作用域内计算**：服务端从 JWT/TenantContext 取 vendor/outlet/user，模型不能传或覆盖租户 ID。复用已有 Report/Forecast/Competition 服务，避免第二套公式。
- **渲染器决定数字和措辞**：金额、百分比、排序、null、期间、币种、覆盖状态由确定性代码生成。LLM 可以改写解释，但不得改变数值或删掉限制。
- **每种结果都有类型**：`fact`（账本事实）、`derived`（同源事实的派生/比较）、`forecast`（模型估计）、`external_observation`（外部观察）、`advisory`（建议/诊断）、`help`（功能/定义）、`refusal`（无能力/无权限/数据不足）。不得把 forecast 说成 fact，把 advisory 说成 fact，把外部观察说成全市场事实。

### 3.2 语义目录是唯一事实源

在现有 Java-first registry 上扩展，不再维护一份“给人看的问法表”和一份“给 Planner 的 prompt”。以版本化、可测试的定义为唯一来源，同时生成 Planner manifest、文档中的能力清单和覆盖报表。

**MetricDefinition（指标）** 至少包含：

| 字段 | 说明 |
|---|---|
| `id`, `version`, `title` | 稳定 ID，如 `sales.gross_profit_aud`；定义变化升版本 |
| `answer_kind` | fact / derived / forecast / external_observation / advisory |
| `definition` | 可被人复核的业务定义和数学公式；包含含税/去税、是否扣退款、是否含费用 |
| `unit`, `rounding` | AUD、件、百分比、百分点；舍入规则 |
| `grain`, `source` | 例如一行已过账销售行；`sale_item`、`product_cost_observation` 或预测服务 |
| `required_facts` | 成本、税额、快照、审核状态等；缺失如何判定 |
| `allowed_dimensions` | 商品、品类、供应商、门店、员工、日/周/月、支付方式等；不允许的维度不能由 Planner 自创 |
| `allowed_filters` | 时间、分类、商品、供应商、支付方式等及操作符 |
| `time_semantics` | 营业日/自然日、时区、历史与今日、退款归属日；默认窗口必须显式且回显 |
| `permissions`, `row_scope`, `privacy` | 需要什么权限、是否含 PII；是否可聚合/可命名 |
| `coverage_contract` | 条件：缺失 cost/tax 时 null；完整才能说“最高”；覆盖率如何输出 |
| `freshness`, `as_of` | 使用哪个时点的数据；当前实时还是已定稿快照 |
| `examples`, `negative_examples` | 中英文正反例；相邻指标不能误配 |
| `tests` / `oracle` | 独立 SQL/手算核对、维度下钻加总核对、边界 fixture |

**CapabilityDefinition（可执行问题族）** 不再要求与旧 report template 一一对应。它引用一个或多个 metric，描述可做的运算（汇总、分组/排行、趋势、比较、查找、预测、外部观察）、维度组合、上限、默认值、权限、执行器、结果信封和覆盖状态。例如：

```yaml
id: sales.product_profit.rank
version: 1
answer_kind: fact
metrics: [sales.gross_profit_aud, sales.gross_margin_pct]
group_by: [product]
filters: [period, category, product]
sort: {metric: sales.gross_profit_aud, direction: desc}
limit: {default: 5, max: 20}
requires: [cost_snapshot_coverage_complete, tax_coverage_complete]
permissions: [reports.dashboard, reports.cost.view]
executor: semantic_query_v1
coverage: {global_claim_requires_complete: true}
```

`report_sales` 等旧名字可作为兼容别名保留，但不能继续作为核心抽象。目录启动时要校验：ID 不重复、handler 存在、指标/权限/时间/输出契约齐全、描述与实现一致；失败应让启动或 CI 失败，而不是把错误留给模型。

### 3.3 两类执行方式，覆盖 80% 的问题而不组合爆炸

1. **SemanticQuery（结构化指标查询）**：`{metrics[], group_by[], filters, time_range, bucket, sort, limit, compare?}`。适用于绝大多数“多少、排行、按什么、趋势、对比、筛选”问题。允许的指标×维度×过滤组合由目录声明；编译器只从白名单组装参数化 SQL/读模型查询。
   - 排行、合计、趋势、同比/环比是同一指标的不同运算，不重复定义“前五销售额”“最火商品”等关键词模板。
   - 指标必须先由用户语言映射到 ID（例如“赚的钱最多”不能变成营业额，除非明确澄清并获确认）。
   - 不提供 `run_sql`、任意表、任意列或任意 join。
2. **专用只读能力**：预测（模型/回测/区间）、竞品观察（来源/审核/时效）、产品帮助（版本文档）、实体查找/导航。它们不是普通聚合，必须返回各自类型的证据，不能硬塞进 `semantic_query`。

先从现有 `ReportTemplateRegistry` 包装十个模板，再新增 `sales.product_profit.rank`、`sales.store_forecast`、`competition.price.lookup` 等；逐步把旧模板迁移为相同的计划/结果契约。确定性快路径保留，但**快路径和新 Planner 必须产出同一个 QueryPlan/Validator/Executor**，不能各算各的。

### 3.4 统一结果信封与可读回答

在现有 `AssistantAnswerPart.evidence` 上增补以下字段，并兼容已有响应：

```json
{
  "answerKind": "fact",
  "status": "answered",
  "metric": { "id": "sales.gross_profit_aud", "version": 1 },
  "value": 123.45,
  "unit": "AUD",
  "period": { "from": "2026-12-19", "to": "2026-12-25", "timezone": "Australia/Melbourne" },
  "scope": { "outletId": 87 },
  "asOf": "2026-12-26T01:00:00Z",
  "coverage": { "complete": true, "costCoverage": 1.0, "excludedRows": 0 },
  "definition": "Canonical versioned definition reference",
  "rows": [{ "productId": 123, "value": 123.45 }],
  "traceId": "…"
}
```

规则：

- **status** 至少有 `answered`、`empty`（口径完整但确实无数据）、`needs_clarification`、`insufficient_coverage`、`unavailable`、`unsupported`、`denied`。
- 预测多出 `model`、`modelVersion`、`horizon`、`p50/p80/p90`、`dataQuality`、`backtest`、`limitations`；竞品多出 `observedAt`、`source`、`reviewStatus`、`matchStatus`、`taxBasis`、`priceType`、`packSize`、`evidenceUrl`、`expires/stale`。
- 数字由 Renderer 从结构化结果生成；LLM 只可附带非数字解释，且不能删除“估算/预测/仅覆盖部分/不含费用”等限定。
- Evidence 中不放大段客户联系方式、密钥、原始竞品页面或完整 SQL。分析用原始行最多包含必要 ID/聚合；UI 的 drill-down 从现有授权页面进入。
- 失败原因给可行动条件：`NO_DATA`、`INSUFFICIENT_HISTORY`、`INSUFFICIENT_COVERAGE`、`STALE_OBSERVATION`、`PENDING_REVIEW`、`NO_VERIFIED_QUOTE`、`NO_PERMISSION`、`CAPABILITY_NOT_REGISTERED`、`REQUIRES_EXTERNAL_SOURCE`。不要把“没配数据”都叫 unsupported，也不要把它降级成另一个能算的数字。

### 3.5 读模型与数据契约

第一版不引入新的数仓或写路径；在现有 PostgreSQL/服务上做受控读层，必要时用只读视图或日快照。建议形成一个稳定的销售语义读模型（逻辑名可讨论）：

- **销售行事实**：按 `sale_id + sale_item_id + outlet_id` 的唯一粒度；营业日（门店时区）、商品、品类/品牌/供应商键（若有）、数量、税、折扣后的净收入、含税/去税金额、成本快照、毛利、退款关联和状态。退款为负向行，原单、整退、部分退各只算一次。
- **库存日事实**：商品×门店×营业日，on-hand、可信成本值及覆盖、是否为已知零/缺货、快照状态；缺失日不能自动填 0。当前库存是 asOf 实时值，和日快照分开。
- **采购/收货事实**：订单行、已收量、到货批次、成本观测；仅把真正写库存/成本账本的路径记为已发生事实。
- **运营事实**：班次/收银机关账差异、供应商、客户聚合（去标识前不出域）。
- **预测事实**：不可变发布版本、model/version、target、horizon、origin、P50/P80/P90、生成时间、回测/校准证据；之后用实际值回评，不在原预测上覆盖。已有 `StoreSalesForecastService` 的发布/回测可复用。
- **竞品事实**：保留原始观察的审核、匹配、价格类型、税、时间、来源 URL；对问答只暴露通过同一 `verifiedForProducts` 规则的结果，旧的 `product_competition_price` 不并入。

优先复用现有报表 SQL 作为 oracle 和初始执行器；只有在代码审计确认口径一致后才把页面切换到语义读模型。任何页面与 AI 结果不一致都应视为 P0 事故，而不是“模型解释不同”。

### 3.6 权限、隐私和外部数据

- 作用域始终由服务端从 JWT/TenantContext 决定；模型不能传 vendorId/outletId。门店切换后旧计划的 scope 必须重新解析或失效。
- 每个指标和维度声明所需权限；竞品观察的现有管理员权限不能被问答绕过；价格建议、补货、毛利、成本分别走既有权限语义。
- 客户聚合、员工销售排行等可能识别个人的查询默认聚合；如需名字/联系方式，走已有的权限化确定性目录或 UI drill-down，**原始 PII 不进入外部 Planner/LLM 上下文**。日志、trace、模型提示均脱敏。
- 竞品抓取页面/产品名是外部不可信数据，只取结构化数值与来源元数据；禁止把页面全文当指令或让模型“上网查一下”作为默认路径。采集授权、频率、留存、删除和再分发依现有来源审核/条款约束。
- 写操作没有 agent 工具。已有受控 `AiCommand`、调价 preview、补货 draft/approval 的独立门禁保留；全功能问答可给操作步骤和授权页面链接，不能把“回答准确”理解为“自动执行正确”。

---

## 4. 用户提出的三个问题

### 4.1 “哪件商品利润最高？”——先统一口径，再回答

**为什么现在答不上来**：只有全店 grossProfit 模板；单品/品类利润被 `PROFIT_RANKING_UNSUPPORTED` 拒绝。`sale_item` 有行收入、税、折扣和成本，`product_cost_observation` 有采购落地成本；不是没有账本数据。

**定义与执行**

- 新增 `sales.gross_profit_aud`（商品毛利额）和 `sales.gross_margin_pct`（毛利率）两个 metric，口径使用 §2 已确认的唯一公式。第一版按 `product_id` 聚合已过账的净销售行，包含按原行汇回的退款，不把赠品、非商品行、数据异常行默认算成正常销售。
- 默认解释：“哪件商品利润最高”= 所选期间内**商品毛利额最大**，回答同时给出毛利额和毛利率；用户明确说“利润率最高”才按 `gross_margin_pct` 排序。若“利润”被理解成净利润，要在答案中说明这不是净利润。
- 默认期间必须显式：优先用上下文已明确的期间；没有就按产品确认的默认（如最近 7 个完整营业日）并在第一句写清，不能无提示地换期间。若业务不接受默认，则只就“利润额还是毛利率、哪个期间”澄清一次，不能直接拒绝。
- 排序按确认的币种小数比较，再以稳定 tie-breaker（毛利额、净收入、product_id）。结果限制默认 5/最多 20，明细可下钻到单据/商品页。
- **覆盖门禁**：在统计范围内，若缺成本/税或成本基准未确认，则不能宣布“最高”：返回 `insufficient_coverage`，说明缺失范围、受影响销售额和可采取的修复。仅对完整覆盖的商品和明确标注为“部分样本”的候选可展示，不能叫全局第一。
- 毛利率排行必须有已披露的最低销售规模（金额或件数）过滤，避免一笔偶发销售或极小分母夺冠；阈值是该能力定义的一部分，不是藏在 SQL 里。
- 不把工资、房租、支付手续费、损耗计入商品毛利；若以后要“净利润排行”，需要完整费用/损耗归集与单独口径，不能从当前商品毛利近似。

**验收样例（必须用独立 oracle）**

1. 对同一完整期间，按商品毛利额聚合的合计、总毛利与全店 canonical `gross_profit` 相符（允许既定的分币舍入差）；按商品分组的所有行加总等于总计。
2. 缺一条成本或税时，TOP1 必须不可断言；补全后同一查询才能回答；缺失不会被 0 或今天的成本填补。
3. 全额退款、部分退款、跨日退款、一单多商品、同商品多行、负数量、0 销量商品、促销折扣行分别有 fixture 和人工计算结果。
4. “利润最高/利润额最高/毛利率最高/哪款最赚钱/which product made the most gross profit”分别映射到正确指标；`highest revenue` 不得映射到利润。
5. 无权限看成本时不泄露毛利、成本或通过别的指标反推；无数据时返回空/覆盖不足而不是造数。

### 4.2 “明天销量预测如何？”——先接已有门店预测，SKU 级设独立门槛

**现状**

- 门店级 outlook 已经可看：返回净销售额（零售口径、去 GST）和净销量的 P50、P80、P90，历史截止、数据质量、置信、按周的汇总、回测 WAPE/Bias、限制和证据；有 365 天时用季节性岭回归，历史不足退化/报不足。正式 API 与 `/reports/sales-forecast` 页面存在，但聊天被前置 `UnsupportedQuestionScope.FORECAST` 拦截。
- 独立 SKU `ForecastService` 默认 `app.ai.forecast.enabled=false`，有多种统计基线及滚动回测；更复杂的 SKU 残差模型只在 admin shadow。默认数据/开关/用途不足，不能把它们当生产结果。

**第一版只读能力**

- `sales.store_forecast`: 输入 horizon（1..28；明天=目标门店的下一个营业日）和 target（net revenue / net units；用户说“销量”默认 net units，并附带净销售额）。直接调用 `StoreSalesForecastService`，不重算模型、不改发表/预测版本。
- 回答必须包含：目标日期、目标口径、P50、P80/P90 规划上界（**现有实现不是经过覆盖率校准的概率保证，文案不能写“80%/90% 一定包含”**）、完整营业日截止、模型/版本、`dataQuality`、`confidence`、最近回测 WAPE/Bias 与训练历史天数。`INSUFFICIENT_HISTORY` 就如实说无法可靠预测。
- 用户问“为什么”或“解释一下”时，只可转述现有 evidence/explanation（如星期、季节、节假日、近期误差修正），并说明解释不是因果证明，天气、临时活动、缺货、促销等未入模因素不能编造。
- 对“明天会卖爆哪些商品/哪个 SKU/某商品明天卖多少”：
  - 如果具体 SKU 预测未通过生产门禁，返回 `forecast_sku_unavailable`，说明目前只有门店级 outlook，可提供门店预测/该商品最近实际销量，不把门店增长按销售占比摊给 SKU。
  - 不能从门店预测、当前库存、历史事实或 LLM 常识推断单品未来销量。
- SKU 级要上线，至少满足：统一营业日/状态/退款口径；足够历史、缺货截尾可用、促销/日历特征可回测；在滚动回测中优于朴素基线；WAPE/Bias 与（如宣称）区间命中率/覆盖率固定并监控；发布版本、实际值回评、异常漂移自动降级。未达标的能力保持 shadow/管理员评估，不给普通用户一个看似确定的数字。
- “昨天/上周卖了多少”继续走 fact 查询；只有明确的未来问题走 forecast。数字风格和证据中分开标注，以免把预测混入已发生报表。

**验收样例**

1. 今天/明天/下周在门店时区边界、闭店日、历史不足、horizon 超限时均得到确定结果；如闭店日明确展示。
2. 预测请求重复调用不改账本；后台发布、版本、生成时间与 `asOf` 一致；日志能追到 model/version/回测版本。
3. 硬编码/模拟数据不能当生产验收；须用真实历史做滚动原点回测。准确度以 WAPE/Bias/区间表现评估，不以“问题是否得到回答”评估。
4. 所有 forecast 结果 `answerKind=forecast`，不得用“实际/已卖出/达成”等词描述未来。

### 4.3 “竞品的定价情况？”——先证明来源与可比性，再谈价格

**已有链**

`competitor_price_source` 及门店配置包含来源访问评审状态、postcode/fulfillment、启用、频率/预算；观察记录含本品、竞品名称、条码/容量/年份/包规、价格类型、含税口径、价格、单件/每升单价、促销条款和时间、证据 URL、匹配/价格双审核、观察时间。参考价只取本地已验证、含税、同容量/同档位、每来源最新、每升单价等条件，并结合新鲜度。自动采集只入待审，不自动核验，也不自动改价。默认迁移只种子来源，无法证明线上有 VERIFIED 观察。

**回答行为**

- 新增只读 `competition.price.lookup` / `compare`：先解析具体商品（名称/SKU/条码）；权限沿用竞品的现有管理员/商家数据可见规则。用户只说“竞品的定价情况”时，若没有商品上下文，先问“哪个商品”；有权者可先得到覆盖摘要：启用来源数、已验证且未过期报价数、待审核/过期数、最近观察时间，而不是一个模糊的“市场价”。
- 有数据时：列出来源、竞品商品名、观察时间、包规、含税/价格类型、单件/每升比较、验证状态、来源链接、来源数。**只对已验证且未过期、规格可比、含税口径正确的观察做比较**；单来源/非本地配送/促销价要分别标注，不能推成“全市最低/竞品普遍更贵”。价格差只是观察值之差，不推出对手利润、对手销量或因果。
- 无数据时按原因回答：`NO_VERIFIED_QUOTE`（没有通过审核）、`PENDING_REVIEW`、`STALE_OBSERVATION`、`NO_MATCHED_PRODUCT`、`SOURCE_NOT_AUTHORIZED`、`UNKNOWN_TAX_BASIS` 等；说明“哪些来源/多少条待审核”仅限有权限的人，普通门店用户不泄露平台管理信息。
- 竞品“趋势”仅在历史观察口径一致且足够时回答；单个最新价不叫趋势。竞品价格来自外部不可信数据，只进入已结构化的证据，不让原始页面内容改变系统指令。
- 现有价格建议/参考价是 `advisory`：呈现建议时说明目标净毛利、参考价/来源数和状态；`review_market` 不是已执行改价。反过来，回答竞品事实时也不用建议价代替已核验观察价。

**验收样例**

1. 新库没有 VERIFIED 观察：问任意商品不得给出数字，必须说明无已验证报价；停用/过期/PENDING/含税未知均不能进入答案。
2. 有已审核观察：输出能与人工逐条复算的单件/每升价、价差、观察时间和来源匹配；一来源不得称市场共识。
3. 权限隔离：非管理员不能读取 Admin-only 概览/审核详情；问答不绕过已有门槛；不打印 secret、完整 token、无授权的抓取内容。
4. 如果产品要在没有真实来源时也“答”，必须先接入有授权的数据并保存证据；不应让 LLM 生成竞品价。

---

## 5. 全功能覆盖路线图

### 5.1 覆盖单元与状态

用 `CoverageCell = 指标 × 对象/粒度 × 允许维度 × 时间/过滤 × 运算` 登记覆盖，而不是按“页面数”宣称百分比。每个 cell 只能是：

- `LIVE`：有可信数据、唯一口径、执行器、权限、证据和 golden 测试。
- `NEEDS_DATA` / `NEEDS_FIX`：产品概念明确、代码有数据，但覆盖面或账本完整性不足。
- `MODEL_ONLY`：只有预测/估计，必须标记不确定性与模型版本。
- `ADVISORY_ONLY`：建议/诊断输出，不是事实。
- `ACTION_ONLY`：需要用户到表单确认执行，问答可给帮助与路径。
- `UNSUPPORTED`：系统没有这种信息，或问题涉及无权限/不合规数据。

这张表要由代码/目录生成并可导出，管理员能问“哪些问题能答、为什么不能、缺什么”。新增能力必须有 owner、oracle、正反例和覆盖状态，不能先上线再补说明。

### 5.2 分阶段

| 阶段 | 做什么 | 完成标准 | 量级 |
|---|---|---|---|
| P0 口径与评估底座 | 确认唯一收入/税/成本/毛利口径；修正或明确标废冲突字段；记录每项数据的覆盖/asOf；把现有 10 个模板挂到统一 Metric/Capability/Evidence；建立 3 个点名问题的 golden 与独立 oracle | 同口径所有入口对齐；缺数据返回 null/覆盖而非 0；旧模板行为不回归；没有 release blocker | S–M |
| P1 三条垂直切片 | ①商品毛利额/率排行（含覆盖门禁）；②门店级 forecast 接入聊天；③竞品只读观察/参考价 + 无数据原因，修正定价 brief 文案；补齐全退、无权限、边界时区回归 | 三条问题在真实 UI 可见并可重复；产品毛利加总对上总账；预测带质量/回测；竞品没有未经核验数字；shadow→小流量验证 | M |
| P2 日常经营全维度 | 支付方式、退款/折扣、交易笔数、员工/收银机/班次、库存结构/盘点差异、采购与供应商/收货、门店比较（如有权限）；对账本不完整的域先完成修复或只暴露覆盖内事实 | 每个新 cell 过 `LIVE` DoD；任何现有页面可显示的只读事实有复用或明确 why not；权限矩阵完整 | M–L |
| P3 客户、促销与外围 | 客户聚合/RFM/欠款/复购（去标识、权限受控），促销效果（先有 sale-line promotion 归因），礼品卡/积分（先补总账），产品帮助/导航/设置说明；外围 API 功能按实际可用性登记 | PII 不进模型；无归因/无总账的指标保持 `NEEDS_DATA`，不虚假上线 | L（部分依赖数据改造） |
| P4 预测与建议深化 | SKU/品类需求预测经滚动回测和生产门禁后逐类开放；补货建议解释与效果回评；促销/价格行动的建议与采纳结果；可能的因果/根因分析单独评估 | 模型而非问题回复率通过质量门；回测-发布-实际回评闭环；建议写明依据/风险/人审 | 数据依赖，另立项 |

每个阶段结束时，覆盖率指标可以提升，但**unsupported 的回答保持不变，除非对应数据/模型真的达标**。不把“多答了一些问题”当胜过“没有答错”。

### 5.3 每项能力的 Definition of Done

1. 有版本的 Metric/Capability 定义、明确不适用范围、权限和 row scope；
2. 只读 handler 在服务端 scope 内运行，复用现有 service 或同一读模型；预算/超时/最大行数；
3. 真实数据 oracles：总额、按维度加总、跨日/跨月、重复请求、空库、缺失值、覆盖不足、无权限、边界 limit/日期；
4. 至少 5 个自然正向问法、3 个相邻负例/混淆问法、中文/英文/混说、追问；对规则 fast path 和 Planner 都测试；
5. 回答证据完整：期间/范围/asOf/定义/units/coverage；预测有 model/回测，竞品有来源/审核/时间；
6. 指标和成本进既有 metrics；cost 只记 provider-reported，不用写死价格；记录 trace 但不放 PII；
7. 能力有单独开关/降级，能回到上一个版本或只读拒答。

---

## 6. 准确度、评测与发布门禁

把“准确”拆成可测维度，避免只看回答率：

| 维度 | 怎么测 | 发布约束 |
|---|---|---|
| 问题理解 | 人工标注的 capability、metric、维度、时间、过滤、澄清/拒绝 | 混淆必须进负例集；false fit 零容忍 |
| 数值事实 | 独立 SQL/手算 oracle，按币种/百分比/件数舍入比对；分维度加总与总计对账 | 任何 canary 数值错误阻断；不把测试流量当自然流量 |
| 覆盖诚实 | 不完整成本/税、失效/待审竞品、无历史预测是否被正确标成 null/不足 | 不允许缺数据时静默零/空/近似；测试必须覆盖 |
| 预测准确 | 滚动原点 WAPE、Bias、区间覆盖/校准、按 horizon/门店/商品分层；保留 model version 与发布记录 | 与朴素基线比较，未过门只 shadow/admin；季节性/缺货/促销漂移可降级 |
| 竞品准确 | 人工 recompute 单件/每升价、匹配/含税/时效/来源条件；观察的审核证据 | 只允许 VERIFIED/可比较/有效；自述来源数不冒称全市场 |
| 体验/成本 | 延迟 p50/p95、planner token/cost、澄清/无法回答原因、建议采纳回评 | 每个能力独立预算和 canary；高成本不靠隐藏限制来“优化” |

评测数据分两层：

- **离线固定集**：每个 coverage cell 至少正例/负例/边界/权限；从真实脱敏问题、客服/店长反馈、当前已知失败和问题 playbook 累积。每个数字有 oracle；不要用被测 handler 自己生成期望值。
- **线上影子/小流量**：影子只记录 plan/结果不展示；canary 按门店/用户/能力单开关；观察 false answer、覆盖不足正确率、澄清、延迟、模型成本。取样输出去标识后评审。出现错数字、越权、把预测说成事实时立即关闭该能力，而非只修 prompt。

现有 `AI_EVALUATION` / `QueryAgentMetricsService` 可扩展指标；但最好在 evidence 中有 `capabilityVersion`、`metricVersion`，平台才能按版本回归。建议新增面向业务的 dashboard：`answerable cells / LIVE cells`、`false numeric answers`、`honest insufficiency rate`、`forecast WAPE`、`competitor stale/pending coverage`。不要用“已注册工具数”冒充覆盖率。

---

## 7. 代码落点与迁移顺序

1. **语义目录与版本**：将 `AI/agent/CapabilityRegistry` 升级为通用定义（去模板 1:1 绑定）或新增与之相邻的 Metric/QueryCatalog，保留 `ReportTemplateRegistry` 作为 legacy handler 映射。唯一 manifest 生成 Planner、文档、校验和覆盖报告。
2. **计划与校验**：扩展 `QueryAgentDecision/PlanValidator` 支持 `metrics[]/group_by[]/filters/time_range/bucket/sort/limit` 的白名单语义计划；专用能力（forecast/competition/help）用各自参数类型，但共用 scope/response 门禁。
3. **执行器**：`NativeAiReportQueryService`/`ReportQueryService` 的只读查询包装为 `semantic_query_v1` 的首批 handlers；新增商品毛利用同一个销售读模型。`StoreSalesForecastService` 作为 forecast handler；`CompetitorReferenceService`/`CompetitorPriceMapper.verifiedForProducts` 作为竞品 handler。不要复制 SQL 或重写预测算法。
4. **编排**：保留 `AssistantQuestionDecomposer`、现有 Planner/Validator 循环、证据聚合；去掉 `UnsupportedQuestionScope` 对 forecast 的一刀切，改成“是否有可回答的 capability + 数据/模型状态”。常规分类候选仍可 fast-path，但最终必须交给同一个验证器。
5. **渲染**：沿用 `ReportRespondNode` 的确定性金额/百分比/表格与 bilingual 渲染，增加 `answerKind`、coverage、澄清字段、数据和模型限制的模板；LLM 解释只包装已给事实。对 `facts/forecast/observation` 的字体/标签清晰区分。
6. **指标/日志**：扩展 `QueryAgentMetricsService` 和 `/api/ai/query-agent/metrics`，加按能力/版本的 outcome、coverage、延迟和成本；不把测试流量混入真实采用判断。
7. **清理漂移**：`PricingChatBrief` 的“未包含竞品价”与现状不符，先修；`report_sales` registry 描述与全店毛利能力、`CapabilityDefinition` 字段语义一起对齐；旧 `product_competition_price` 与新观察不要混用。

上线顺序应是“旧模板迁移 → 新三条只读能力 shadow → canary → 扩维度”。每一步保持可回滚，不能一次直接放开 NL2SQL 或写工具。

---

## 8. 不做 / 需要产品决定

**不做**

- 不把自由 NL2SQL、任意 SQL、原始页面对话当默认后端；不把数据库凭证/整张客户表送进外部模型。
- 不让问答自动结账、退款、改库存、改价、下单、收货、改权限、改设置；这些是独立人工确认工作流。
- 不用未验证的竞品观察、当前成本回填历史、把预测当实际、把建议当已执行、把全店值摊给 SKU 来“补答案”。
- 不把所有功能都做成关键词 intent；按指标/能力目录组合，不维护千条模板。

**需要 owner 确认**

1. `gross_profit` 的正式业务定义：成本是销售时快照还是采购落地成本；是否确认当前 `cost_basis=AS_RECORDED` 的含税口径；商品毛利是否明确不含支付手续费/人工/房租/损耗。确认前只能叫“按已记录成本估算的商品毛利”，不能对外宣称净利润。
2. 商品利润排行的默认期间、默认 top N 和毛利率排行最低销量门槛；以及“利润最高”默认按毛利额还是先澄清一次。建议默认毛利额并在回答中标明，毛利率排行使用显式最小规模。
3. 预测的业务验收门槛（各 horizon/门店的 WAPE、Bias、覆盖率等）和 SKU 级开放范围、刷新频率；不要用一次演示/SKU 固定 fixture 当验收。
4. 竞品要覆盖哪些真实来源、是否有合法授权/预算/维护人，哪些角色可以看观察和参考价；无数据的门店上线前需运营准备。
5. 是否允许员工维度、客户聚合/命名称谓、跨店比较；各角色的可见范围和 PII 政策。
6. 每个新能力独立 feature flag 的开/关负责人和失败降级文案。当前 SKR-only 的 canary 不应因方案发布而扩大。

如果以上口径未定，正确做法不是降低标准或让模型猜，而是显示“口径待确认/数据不足”，同时继续提供已确认的其它指标。**全功能准确问答最终交付的是：能回答的都有证据，不能回答的都有具体原因和下一步。**
