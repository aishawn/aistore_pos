# 销量预测与补货：设计与实现

更新日期：2026-12-31；保护期与可解释性实现见提交 `fc7ea89948d6139a28861250f9d71b4687160ba8`，在途库存修正见 `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f`，覆盖情景与交期缺口提示见 `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`，缺失交期 SKU 明细见 `b6c41a299bcd77113c1538645b0e90875f5e166a`（UI token 对齐 `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`），交期来源与显式确认见 `fece8e24b338e6167830acef2a0d51a0d15d7773`（fixture 修正 `50b9a2098898c68a31d00ecf804d67539bf5c969`），建议量链条与缺交期审批确认见 `d8365861d5c89ab6779eb357345b933de33523d8`（映射供应商回填修正 `aef18e8bd05d6370f88dbb6b6019f77b2020af02`），V2 M1 规范滚动多模型基准见 AI-services 提交 `383abace5ad43b3f07aa7df5e9daeeb133d3ccb5`，真实导出滚动基准见 AI-services 提交 `c3c287f1d7e82849830c1ffc369ce26664942e89`，V2 规范补货策略见 AI-services 提交 `9d0deccb5c89ed97e756ae9225e70abc2516bf8d`，执行准入安全门见 AI-services 提交 `fdb567d8326805c24167561eff3931e65550959a`，有界全目录只读影子上限见 AI-services 提交 `0e30dcbf33841d049abe0650ed292836123c7bdf`，POS 执行边界与只读草稿交接见 AI-services 提交 `c378acc95992f13fe6b08b29ee400be2785485b2`，历史基线见[基线](../../../baseline.md)。负责人待指定。

## 业务与数据流

Orithos 后端按门店/货品读取原生销售、库存、成本、售价、供应商、箱规/MOQ → 在预测服务可用且该商品预测可用时调用 forecast-service；否则显式使用近期加权需求规则 → 计算保护期目标库存并扣除现有与在途 → 人工审核。当前补货工作区接口是 `GET /api/replenishment/plan`。它不读取 Odoo，也不创建采购单；RFQ/采购草稿仍由单独门禁和人工确认控制。

## V2 规范补货内核（AI-services，2026-12-31）

- V2 `retail_platform` 是唯一智能内核；POS `pos-api` 仍拥有账本、草稿、审批、审计与执行门禁。`/v1/replenishment/recommend` 现调用 `CanonicalReplenishmentEngine`，不再调用历史 `ReplenishmentEngine` 原型。
- 目标语义与 POS 一致：保护期 `P = coverageDays + L`，仅显式已确认来源（POS 的 `MANUAL`，V2 接收 `MANUAL` 或 `MANUAL_CONFIRMED`）的供应商条款计入 `L`；缺失/未确认/推导/收货推导交期均按 `L=0` 处理，并在行上输出 `LEAD_TIME_UNKNOWN` 或 `LEAD_TIME_UNCONFIRMED`。目标为保护期 P50 需求加同期 `max(P80−P50,0)`，不作为经校准的 80% 服务水平。
- 负库存不截零，保留在可用量/缺口中并以 `REVIEW_DATA` 阻断；建议行同时给出缺口 `gap`、按箱规/MOQ 取整后的候选量 `candidate`、以及门禁后的最终 `suggested`。供应商/成本门禁只在正需求形成缺口时触发；无缺口库存充足行不会因缺供应商或成本被误判为异常。
- 供应商交期来源进入领域模型、规范化、映射发现与 SQLite 存储；旧 SQLite 库在启动时幂等补列，不改变既有数值。裸历史数字不能证明人工确认，规范化为 `DERIVED`/`UNKNOWN`。V2 的 P80−P50 缓冲仍以 `retail-data.v1` 数据质量和 `SHADOW` 门禁为前置，不自动写 POS 或采购单。
- 执行准入（`retail_platform/onboarding/readiness.py`）：补货 `EXECUTABLE` 不能只看数据质量 `status`；必须同时满足已确认交期覆盖为正、预测已针对请求期认证通过、要求的检查全部通过、库存快照与数据门满足。否则返回 `SHADOW`/`BLOCKED` 并标明 blocker。`orithos_export` 当前不携带交期来源，数字交期只能规范化为 `DERIVED`，因此真实门店在可核验的确认路径接通前保持 `SHADOW`。
- 只读策略影子比较（`POST /v1/retail/replenishment/shadow-compare`）接受可选 `max_skus`（1..50,000），仅用于本次影子请求覆盖 `forecast.max_skus_per_run` 上限，并在报告中返回 `forecastSkuLimit`；默认生产补货计划与 `forecast.max_skus_per_run=2,000` 保持不变。2026-12-31 认证全目录请求显式传入 50,000，两店 `forecastSkippedSkuCount=0`，但结果仍为 `SHADOW_ONLY`、无草稿许可、无业务写入。
- 每日 `retail-shadow` worker 在执行只读导出、同步、补货/定价、回测和最终 readiness 后，追加一次只读策略影子比较，并把紧凑摘要写入自身报告的 `policy_shadow` 字段（不保存逐 SKU 明细，不调用写入接口）。配置为 `SHADOW_POLICY_COMPARE`（默认 true，`0/false/no/off` 禁用）、`SHADOW_POLICY_COVERAGE_DAYS`（1..180，默认 21）、可选 `SHADOW_POLICY_MAX_SKUS`（1..50,000；代码未设时省略，compose 默认 50000，仅作用于该只读影子请求）。比较失败隔离为 `FAILED`/`UNEXPECTED`，不中止当日导出、同步、补货、定价、回测或 readiness；worker 摘要不是运营接受或模型晋升结论。
- M4 只读观察接口：`GET /v1/evaluation/replenishment-outcomes?store_id=...&limit=...`（`retail_platform/evaluation/replenishment_outcomes.py`，报告 `replenishment_recommendation_outcomes_v1`，决策 `OBSERVATIONAL_ONLY`，`productionGate=false`）。平台按租户/门店权限读取持久化建议，仅纳入 `kind=replenishment`、`status=REORDER` 且 `suggested_units` 为正的行，并对每个 `as_of` 之后的 7 天和 28 天窗口汇总已记录销售数量和含 GST 的净销售额。窗口以可用销售覆盖计算 `COMPLETE` / `PARTIAL` / `NOT_STARTED` / `NOT_COVERED` / `NO_DATA` / `UNOBSERVABLE`；缺失日期不补零，`COMPLETE` 只表示销售记录覆盖完整，不代表建议被采纳。接口只读，不计算毛利/因果/节省，不创建草稿、采购单或收据。当前只有最新建议的观察窗尚未开始、旧建议部分覆盖的证据，不能据此评估策略效果。

- 实现版本清单（AI-services `c9c4b39d5d39c332f9e0d21999e19991aa5e5071`，2026-12-31）：`retail_platform/decision_versions.py::build_retail_version_manifest()` 从编译期常量返回确定性排序的 `components`（数据契约、决策元数据 schema、预测引擎、输入指纹算法、补货策略版本）、`segment_models` 和两条边界说明；认证只读 `GET /v1/version-manifest`（外部网关 `/v1/retail/version-manifest`）不读取租户或门店数据。它只登记实现版本，不表示模型质量、校准、激活、晋升或门店 gate；当前无模型制品注册、训练血缘、版本历史或租户 runtime-SHA 证据，线上仍为 SQLite，三店仍 `SHADOW/BLOCKED`，不改变数量、门禁、策略、选模或持久化建议。

- 交期确认待办：`GET /v1/data/lead-time-backlog?store_id=...&limit=...`（`retail_platform/onboarding/lead_time_backlog.py`，报告 `lead_time_backlog_v1`）按租户/门店只读列出 ACTIVE 商品有供应商条款的聚合。只有正值且来源为 `MANUAL`/`MANUAL_CONFIRMED` 的条款记为 `CONFIRMED`，其他正值为 `UNCONFIRMED`，非正值为 `MISSING`；供应商状态相应为 `CONFIRMED`/`PARTIAL`/`UNCONFIRMED`/`MISSING`。排序优先未解决条款、最近 90 个门店销售日已售且未解决的条款、总条款和供应商 id；最近销售按请求门店过滤，供应商条款为租户级。`limit` 默认 50、最大 200，仅截断供应商行，汇总覆盖全量；`suppliersTruncated` 明确截断，供应商行附最多 5 个未解决示例 SKU。接口只读，确认动作仍由 POS 供应商主数据的人工流程完成，不自动回填派生/未知值。

- 持久化后端（2026-12-31，AI-services `0cadd7215a67be985e46de835891562755adaf63`）：`Repository` 支持可选 `database_url`；未设置时保留 SQLite 默认路径，设置 `RETAIL_PLATFORM_DATABASE_URL` 时 API/worker 可使用 PostgreSQL。PostgreSQL 使用同一套租户/门店表结构、应用层范围检查、`schema_meta` 数据迁移与共享连接锁；URL 不保存到实例属性。它是可选迁移步骤，不是生产切换：当前部署仍使用 SQLite，RLS、按租户分库、连接池、备份/恢复演练、SQLite→PostgreSQL 数据迁移/对账与回滚演练均未实现；本地一次性 PostgreSQL 17.11 测试已验证仓储行为和租户/store 隔离。

- 迁移工具（2026-12-31，AI-services `eee4d52aa8c0e68a5553ae2917bbcce69b83106b`）：`retail_platform/store/migrate_sqlite_to_postgres.py` 提供 `migrate_sqlite_to_postgres(...)` 与 CLI，目标是操作者控制的停写窗口：源 SQLite 只读、要求 `user_version=1`，目标先初始化 schema 并拒绝任何非空业务表，源表 `EXCLUSIVE` 锁、列集合一致后单事务复制除 `schema_meta` 外的所有表，校验每表行数及不依赖顺序的 SHA-256 行摘要，失败回滚，成功返回 `COPIED_AND_VERIFIED`；错误文本不含数据库 URL。它不自动选择后端、不停止 worker、不备份、不重试或自动切换/回退；生产切换仍需独立备份、停写、真实数据复制对账、后端选择验证与回滚 runbook。当前部署仍未设置 `RETAIL_PLATFORM_DATABASE_URL`，继续使用 SQLite。 2026-12-31 `440e754` 增加只读源库完整性预检 `preflight_sqlite_migration(source_path)` 和 CLI `--preflight`：`PRAGMA integrity_check`、`user_version=1`、逐表计数，不需要目标 URL，损坏/不可读源库返回脱敏 `MigrationError`；实际复制前同样预检，报告含 `source_integrity_check=ok`。2026-12-31 `e94015b` 增加 `verify_sqlite_to_postgres(source_path, database_url)` 与 CLI `--verify`：独立重读 SQLite 并以 PostgreSQL `REPEATABLE READ READ ONLY` 快照对比表列集合、逐表行数和顺序无关 SHA-256 行摘要，返回 `VERIFIED_MATCH` 或 `VERIFIED_MISMATCH`；不复制/修复/切换，缺表列或连接错误抛脱敏 `MigrationError`，CLI 对差异/错误退出 1。

- 经验证 SQLite 备份（2026-12-31，AI-services `70c09a4858473b37d5fa65e48bc9f718200f126f`）：新增 `backup_sqlite_database(source_path, backup_path)` 与 CLI `--backup-to PATH`（与 `--preflight`/`--verify` 互斥、无需目标 URL）。源库只读并先生成完整性/版本/表列/行数/顺序无关摘要快照；拒绝与源同路径或覆盖已有备份；使用 SQLite backup API 新建文件，随后只读重开并核对与源快照完全一致，返回 `BACKUP_VERIFIED`、`source_integrity_check=ok`、`backup_integrity_check=ok` 和逐表 `digest_match`。失败只删除本次新建的不完整备份并抛脱敏 `MigrationError`。它是操作者停写窗口内的备份原语，不恢复、不替换现有库、不轮换、不上传、不自动切库；真实数据卷备份、恢复/回滚演练与生产切换仍未进行，部署环境未改、仍用 SQLite。

- 经验证 SQLite 恢复（2026-12-31，AI-services `aa189d6`）：新增 `restore_sqlite_backup(backup_path, target_path)` 与 CLI `--restore-to PATH`（与 `--backup-to`/`--preflight`/`--verify` 互斥、无需目标 URL）。备份库只读并先校验完整性/版本/表列/行数/顺序无关摘要，拒绝同路径或任何已存在目标；以独占新建目标通过 SQLite backup API 恢复，随后只读重开要求与源备份快照完全一致，返回 `RESTORE_VERIFIED`、`source_integrity_check=ok`、`target_integrity_check=ok` 与逐表 `digest_match`；失败仅删除本次新建目标并抛脱敏 `MigrationError`。它恢复到新路径，用于停写窗口/演练；不原地恢复、不替换/停止线上数据卷、不轮换、不上传、不自动切库。一次性 PostgreSQL 17.11 测试验证了恢复后数据状态、将恢复副本作为真实迁移源并 `VERIFIED_MATCH`、拒绝已有/同路径与 CLI 退出码；同一环境离线完整 203 passed / 15 skipped。线上环境未改、仍为 SQLite，且未对真实数据卷执行恢复，真实数据/生产切换/回滚演练仍待进行。

## 建议算法（2026-12-30）

- `coverageDays` 是用户选择的复核覆盖 `C`（默认 21 天），不是总保护期。只有来源为人工确认（`lead_time_source=MANUAL`）的交期 `L` 才计入，保护期 `P = C + L`；交期缺失或来源未确认时有效 `L = 0`，该行会带 `LEAD_TIME_MISSING` 及适用的 `LEAD_TIME_UNCONFIRMED` 警告，并明确说明只使用复核覆盖，不会把缺失/推导交期偷偷当“足够”。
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

## 交期来源与人工确认（2026-12-30 后续）

- 供应商表增加 `lead_time_source` 与 `lead_time_updated_at`，通过幂等、只加列的迁移落地；删除启动时的采购日期推导回填和对回填 SQL 的启动执行。迁移本身不写入任何交期值，避免把采购日期或导入时间伪装成实际交期。
- 来源枚举为 `MANUAL` 与 `DERIVED_PO_DUE_DATE`。补货只使用 `MANUAL`；其他来源的数值仅作为原始 `leadTimeSource` 透明展示，有效 `leadTimeDays` 返回 null 并触发缺交期/未确认警告，保护期按 `L=0` 处理。
- 新增供应商时提供非空 `leadTimeDays` 会记录为 `MANUAL`；更新时省略 `leadTimeDays` 保留原值及来源，显式提供非空值则记为 `MANUAL`。供应商编辑页对已有旧/推导值要求勾选确认来源后才把该值作为人工输入发送；Shopfront 没有履约交期字段，账期 `defaultDaysUntilDue` 与自由文本备注不得映射成交期。
- 该契约改变 API 的“有效交期”语义：`leadTimeDays` 只在已确认时返回，排查时需同时查看 `leadTimeSource`。未确认行仍可人工审阅，但不得声称已具备完整交期或按未确认天数自动加库存。后续若有采购到货历史，只能作为只读证据或建议，写入必须由有权限的人明确应用。

## 建议量链条与缺交期审批确认（2026-12-30 后续）

- 计划商品在最终 `suggestedQuantity` 之外返回 `demandShortfallQuantity`、`candidateOrderQuantity` 和 `coverageOnlyTarget`；快照返回 `demandShortfallUnits` / `candidateOrderUnits`。`demandShortfallQuantity = max(target − available, 0)`，在箱规/MOQ 取整前；`candidateOrderQuantity` 是缺口按箱规/MOQ 取整后的候选量，尚未应用行级数据/商业阻断；`suggestedQuantity` 是最终建议量。三者都源自从前一轮保护期/P80 元数据，不改变预测、在途、取整或阻断规则。
- 只要存在结构性需求缺口（`demand > 0`、缺口 > 0、库存非负、非近期需求断档）且有效交期为 null（缺失或未确认），`coverageOnlyTarget=true`；该标记在行级商业门禁之前计算，因此建议量可能随后被成本/售价/供应商门禁降为 0。最终建议量仍以 `suggestedQuantity` 为准；UI 的待确认统计只针对可选中且建议量 > 0 的行。
- 采购草稿审批请求增加 `acknowledgeMissingLeadTime`。审批服务在提交行对应的计划商品存在 `coverageOnlyTarget=true` 时要求该布尔值为 true，否则拒绝（40900）；通过后把确认记录写入 `lead_time_acknowledged`、`lead_time_policy`、`lead_time_acknowledged_at`、`lead_time_acknowledged_lines`、`lead_time_acknowledged_units`，在草稿内部备注写入确认行数/件数，并在审批历史读回 `leadTimeAcknowledgment` 对象。迁移幂等加列、旧行默认 false/0。该确认是审批风险披露，不改变缺口、带交期目标或建议量。
- 采购草稿弹窗对选中且建议量 > 0、未记录人工确认交期的行汇总待确认 SKU/件数，checkbox 未勾选时 Create draft RFQ 禁用，勾选后启用，取消勾选再次禁用；供应商映射刷新使用零售供应商按 id 接口（`aef18e8b`），确保已映射供应商可预选；审批请求随勾选值发送 `acknowledgeMissingLeadTime`。UI 本地门禁按 `needsLeadTimeReview` 统计，服务端独立按 `coverageOnlyTarget` 二次校验；即使 UI 数字/选择变化，缺少确认仍会被后端拒绝。
- 缺口/候选/建议都显示在详情抽屉的行内算式和计划 KPI；缺口/候选/建议量不是新增建议、不是采购承诺，也不改变箱规/MOQ/供应商门禁。只读计划仍不创建采购单。

## 接口与边界

入口：/stock/replenishment；`GET /api/replenishment/plan`（详情同一接口带 `detailProductId`）。`/api/ai/forecast/sales`、`/risks` 是同域其他预测接口，不是本补货建议的数据源。

缺货导致的销量删失不能当零需求；模型会给出 `CENSORED_DEMAND` 标记但长期缺货仍限制置信度。缺少成本/售价/供应商的行在需要下单时 REVIEW；缺交期只作为警告披露，不能据此声称交期准确。历史 qty_available(to_date) 是研究代理，不能冒充独立实盘。模型选择不得看到 holdout；较长历史不自动消除数据质量问题。RFQ 草稿、确认和自动采购分别门禁，默认人工审阅。

## V2 补货决策版本与输入指纹（AI-services，2026-12-31）

- `retail_platform/decision_versions.py::build_replenishment_decision_versions(...)` 为规范补货决策生成 `versions`：把租户/门店范围、`as_of`、覆盖/预测窗口、策略版本（`canonical_v2`）、分群模型、预测/补货配置以及按 `sku_id` 排序的补货输入（去除易变 `now`）组成规范 JSON，并用 SHA-256 得到 `source_version="sha256:<digest>"`。同时输出 `replenishment_decision_versions_v1`、`retail-data.v1`、`retail_platform.forecast_engine/v1` 和输入指纹算法。
- `RetailPlatform.replenishment_plan(...)` 将同一块附加到计划结果（含非持久化计算）与新建议 payload；`replenishment_draft_handoff(...)` 返回已存 payload 的 `versions`。旧建议 payload 没有该字段时不回填，handoff 返回 `null`。该元数据不改变保护期、目标/建议数量、readiness 门禁、策略或选模。
- 这是可重复的审计/重放指纹，不是模型注册表、训练/校准血缘或质量/晋升证据；`model_version` 只标识预测引擎代码线，摘要变化也可能来自输入或配置变化。后续效果对照必须连同版本块读取，不能把历史未版本化建议当作已版本化证据。

## V2 多模型滚动基准（AI-services，2026-12-31）

- `retail_platform/evaluation/model_benchmark.py` 提供 `ForecastModelBenchmark.run(...)` 与报告 `forecast_model_benchmark_v1`；`POST /v1/evaluation/model-benchmark` 通过 `RetailPlatform.benchmark_models(...)` 调用，和现有 backtest 共用滚动设置。它属于 AI-services V2 评估边界，不是 POS `/api/replenishment/plan` 的同步计算路径。
- 基准在共享 SKU 队列、非重叠滚动起点上比较零需求、最后值、MA 7/14/28、WMA 14、指数平滑、周季节朴素、Croston-SBA 与 `production_engine`；所有模型统一删失 holdout 闭店/缺货日，保留其他零需求日。输出窗口/汇总/分群/挑战者视图，以及 WAPE、horizon WAPE、偏差、P50/P80/P90 pinball 和经验覆盖率。
- 报告始终 `productionGate=false`，不晋升模型、不改写生产预测或补货规则；`COMPLETE` 要求每个窗口达到最小 SKU 数且所有模型都有正需求观测。没有真实 Demo/SKR 滚动结果和另行定义的校准/晋升门禁前，不得将离线比较或单一汇总胜出当作线上效果。

## V2 真实导出滚动基准（AI-services，2026-12-31 后续）

- AI-services 提交 `c3c287f1d7e82849830c1ffc369ce26664942e89` 增加 `retail_platform/onboarding/pos_export_history.py` 和 `eval/run_model_benchmark.py`，从只读 `orithos_retail_evaluation_v1` 导出构造规范日历史。适配器只取完成销售、保留负数量行并产出发现、按请求窗口补日历、由库存数量标记售罄日；null 库存数量视为未知，不标记售罄也不当作有货。基准对所有模型统一删失闭店与缺货 holdout 日，保留其他零销售日。
- 报告记录 `evaluationSeriesSha256`、库存覆盖期和删失限制。Demo/SKR 的导出文件哈希不同，但 103/180 天评估序列哈希分别相同，说明是镜像数据的同一序列；两个门店不能算独立重复样本。103 天覆盖对齐（2026-09-19 至 12-30）为主，180 天请求在 2026-09-19 之前没有库存覆盖，不能识别缺货删失。
- 报告仍是 `forecast_model_benchmark_v1`、`REPORT_ONLY`、`productionGate=false`。真实 Demo/SKR 运行仅用于比较 `production_engine` 与零需求、MA、Croston-SBA 等基线，不训练、不提升、不修改生产预测或补货规则，不写业务数据；两店 data-only gate 仍为 `SHADOW`。

## V2 补货策略只读影子比较（AI-services，2026-12-31 后续）

- AI-services 提交 `c1ab20f658d40b6846e96b8c02fbda51a1e64036` 新增 `retail_platform/evaluation/policy_shadow.py`、平台 `shadow_compare_replenishment(...)` 和 `POST /v1/replenishment/shadow-compare`。同一批补货输入与同一策略配置分别运行规范 V2 引擎和历史统计原型，报告为 `replenishment_policy_shadow_v1`、`SHADOW_ONLY`、`productionGate=false`；逐 SKU 给出双方保护期、目标库存、建议数量、草稿许可、状态/问题，以及确定性差异原因（交期来源、负库存阻断、商业/数据门禁、目标与建议数量等）。
- 比较仅用于 M2 门禁和运营审阅：默认省略无差异行，可显式包含全部行；不持久化建议、不创建草稿、不写或发送采购单。POS `pos-api` 仍是账本、草稿、审批、审计和执行门禁的唯一 owner；这份报告不是 POS 页面计算路径，也不改变预测引擎或生产补货规则。
- AI-services 提交 `4416c54152e050a354aadbb8da3c81353a5e27cd` 将 shadow 的 canonical `draftAllowed` 与 readiness 门对齐：`compare_replenishment_policies(..., allow_canonical_draft=...)` 在非 `EXECUTABLE` 时只清空草稿许可，不重写状态、目标、建议量或原因；平台比较使用同一次读取的 readiness 模式。真实 8 窗口只读基准（SCA 966 SKU；Demo/SKR 同源 2,486 SKU）显示 production P80/P90 pinball 总体较好、P50/WAPE 仍差，因此不晋升模型；P50 减法诊断因规范目标等于 `P80*保护天` 而不改变建议量，未采用。所有报告仍为 `REPORT_ONLY`/`productionGate=false`，真实对照需认证入口和运营接受。
- 2026-12-31 认证只读线上核对已通过公网网关 `GET /v1/retail/data/readiness?store_id=main` 和 `POST /v1/retail/replenishment/shadow-compare`（服务令牌、租户头和门店头）完成 SKR/SCA 两店 HTTP 200 调用。两店 readiness 为 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`（唯一 blocker `lead_time_coverage`）；shadow 各比较需求排序前 2,000 个 SKU，canonical `draftAllowed=true` 为 0，SKR/SCA 的 canonical REORDER 为 243/159，建议件数为 4,903/11,563，目标库存为 18,036.6632/11,707.5123。跳过预测 SKU 为 8,130/3,084，库存未覆盖为 0。
- 认证调用的是公网网关 `/v1/retail/...` 路径，不能再用网关根路径的 403 判断入口不可用。报告不含预测效果、缺货率、成本节省或服务水平结论；线上只覆盖前 2,000 个需求排序 SKU，不等于完整目录，仍需运营逐项接受数量/交期/门禁差异并决定是否扩大范围。两店（及 Demo）当前 data-only gate 保持 `SHADOW`，没有供应商写入、交期确认、POS 草稿、采购单或模型晋升。

## V2 只读建议后销售观察（AI-services，2026-12-31）

- AI-services 提交 `5ffb211468250737a12dbf36223b52bc0c08c912` 增加 `retail_platform/evaluation/replenishment_outcomes.py`、仓储建议 `kind` 过滤、平台 `replenishment_outcomes(...)` 与 `GET /v1/evaluation/replenishment-outcomes`。它补的是 M4 的观察输入：把已持久化建议与后续已记录的销售并列，而不是生成采购执行或宣称效果。
- 窗口从建议 `as_of` 的次日开始，7/28 天；销售覆盖不足或尚未开始时不伪造零销售或完整观察。`lead_time_coverage` 等补货门禁、建议草稿许可和业务流程均不因该报告改变；报告不持久化新建议、不调用任何业务写接口。
- 真实线上三店只读核对（SKR/SCA/Demo）均 HTTP 200；最新 5 条建议的窗口仍 `NOT_STARTED`，较旧建议为 `PARTIAL`。没有 `COMPLETE` 窗口、采纳/执行记录、采购收据、毛利或因果证据；查看完整窗口和建立审批/执行/收据链路是后续独立工作。

## V2 POS 采购执行边界与只读草稿交接（AI-services，2026-12-31）

- AI-services 提交 `c378acc95992f13fe6b08b29ee400be2785485b2` 修复 V2 与 ADR-0001 执行归属的矛盾：删除 `PlatformSettings.allow_execution`、compose 的 `RETAIL_PLATFORM_ALLOW_EXECUTION` 和本地创建采购单的实现。`RetailPlatform.execute_recommendation(...)` 在租户/范围检查后始终抛出 `Conflict`（`execution_owner=pos-api`、`handoff` 路径），不创建采购单、不改建议状态/`executed_at`、不写执行审计；POS 继续独占账本、草稿、审批、审计和执行门禁。
- 新增纯读取的 `replenishment_draft_handoff(...)` 与 `GET /v1/recommendations/{recommendation_id}/replenishment-handoff`。只有 `APPROVED` 的 `replenishment` 建议、门店 `replenishment` readiness 为 `EXECUTABLE`、且至少有一行 `REORDER` 且 `draft_allowed=true` 时才返回 `schema_version=replenishment_draft_handoff_v1`；输出含 tenant/store、建议/`as_of`/coverage/horizon、`readiness_mode`、`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false`、`line_count` 与行明细（SKU/供应商、建议件数、成本、箱规、交期来源/确认、预测模型、质量/风险/policy/issues）。合同不持久化草稿、不调用 POS、不发送或写采购单/收据/审计；POS 尚未消费，后续须在批准工作流内由 POS 建草稿并写审计。
- 本地验证：定向 API+E2E 9 passed，完整离线 186 passed，compileall 与 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` 部署 `hi9hmcJ1eD0Riw8RRh55r` 对精确提交标题 Done；外部 `/healthz` HTTP 200 UP。认证只读线上调用 `GET /v1/retail/recommendations` 三店 200（SKR/SCA 最新补货建议 DRAFT，Demo PENDING_APPROVAL）；对现有建议调用新 handoff 路由三店 409（非 404），确认路由存在并因未批准被拒绝；无交接 payload、批准、草稿或业务写入。无租户 runtime-SHA、POS 消费、运营接受、模型晋升、交期确认或预测认证。详见[POS 草稿交接 session](../../../../test-sessions/2026-12-31-retail-platform-pos-draft-handoff.md)。

## V2 POS 只读预览已批准补货交接（POS，2026-12-31）

- POS 提交 `29bec20ab01dfa1d9a248bd0355fab4bd2d66882` 新增 `GET /api/ai/retail/replenishment/handoff/{recommendationId}`（管理员 + `stock.replenishment`），由 `RetailShadowClient` 读取 AI `replenishment_draft_handoff_v1`，`RetailShadowMapper` 严格校验 schema、范围、`readiness_mode=EXECUTABLE`、`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false`、`line_count` 与正数行；`RetailShadowService` 把上游 404/409/审批状态映射为显式 `NOT_FOUND`、`APPROVAL_REQUIRED`、`NOT_EXECUTABLE`、`NO_DRAFTABLE_LINES` 或 `UNAVAILABLE`，并仅在当前 outlet/tenant 内通过 `posLookup` 解析 POS 商品和供应商 id，缺映射时保留空 id 并附告警。
- 该预览只供运营查看和后续原生建草稿流程使用：不审批、不建草稿、不写采购单/库存/供应商、不改变 AI 规则或门禁；原 `POST /replenishment/drafts` 仍为 409 阻断。本地定向 Maven 33 tests 通过，`29bec20a` 部署 Done 且 SKR/SCA/Demo `/api/public/version` 前后端一致；未做认证线上 `READY` 端到端核对、UI、真实审批/草稿/采购或业务写入。三店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`。详见[POS 交接预览 session](../../../../test-sessions/2026-12-31-retail-platform-pos-handoff-preview.md)。

## V2 每日 shadow worker 运行报告注册表（AI-services，2026-12-31）

- `retail_platform/store/repository.py` 增加 `shadow_worker_run` 表（`run_id`、`tenant_id`、`store_id`、`report_version`、`status`、`generated_at`、`received_at`、`report_json` 及范围/时间索引）。`RetailPlatform.record_shadow_worker_run(...)` 由服务凭据绑定租户，要求写角色、门店存在且在范围内、报告版本等于 `shadow_worker_run_v1`、无顶层 `lines`、JSON 可序列化且不超过 512,000 字节；`policy_shadow.status` 为 `OK` 或 `DISABLED` 时记 `OK`，其余记 `PARTIAL`。`list_shadow_worker_runs(...)` 只读按范围返回最新记录，limit 1..200。
- `retail_platform/shadow_worker.py` 在每日 `retail-shadow` 周期内通过 `POST /v1/shadow-worker/runs` 保存紧凑报告，再附加 `worker_report`（`STORED`/`run_id`/`platform_status` 或 `FAILED`）到本轮产物和日志；持久化失败不影响导出、同步、建议、定价、回测或 readiness。保存前报告不含顶层 `lines`；报告本身为只读对照摘要，不改策略输出、不创建建议草稿、不调用采购/库存写接口。HTTP 面为 `POST /v1/shadow-worker/runs` 与只读 `GET /v1/shadow-worker/runs?store_id=&limit=`。
- 本地验证为定向 15 passed、完整离线 191 passed；Dokploy 精确提交部署 Done，外部 `/healthz` UP。认证只读 SKR/SCA/Demo 首轮实际 worker 报告均 `OK`（10,130 / 5,084 / 10,130 比较 SKU；`SHADOW_ONLY`、`SHADOW`、`draft_ready=0`）。该注册表只证明只读 worker 报告可持久化并按租户/门店读回，不是预测认证、运营接受、POS 草稿/采购或业务写入；底层 SQLite 仍是本地/测试与当前服务持久卷，尚未迁移 PostgreSQL。详见[worker 运行报告 session](../../../../test-sessions/2026-12-31-retail-platform-worker-run-registry.md)。

## V1 原生补货回退路径只读演练（POS，2026-12-31）

- 原生入口仍为 POS `ReplenishmentWorkspaceController` 的 `GET /api/replenishment/plan`：按门店时区计算，读取 POS 本地销售/库存/供应商数据，草稿许可由 `PurchaseDraftGate.draftEnabledForHost(host)` 和当前库存快照质量决定；它不调用 V2 `retail_platform` 的建议或 handoff 路由。
- 本次认证只读演练在 SKR/SCA 均得到 `READ_ONLY_PREVIEW` 计划（667 / 644 商品；250 / 383 个 READY SKU），但草稿仍因库存快照或环境配置关闭，且 `forecast.enabled=true`（modelVersion 8）。因此它只能说明 V1 读取路径仍可作为回退面，不构成 AI-services 停用、数据切换/回滚、依赖隔离或业务写入门禁解除的证据；详见[回退只读演练 session](../../../../test-sessions/2026-12-31-pos-v1-replenishment-fallback-drill.md)。

## V2 POS → AI 供应商交期来源透传（POS + AI-services，2026-12-31）

- POS `ShopfrontIntegrationController` 的 native-data 商品导出在每个商品的 `suppliers` JSON 中新增 `lead_time_days` 与 `lead_time_source`，仍来自已有的 outlet-scoped `supplier` join。AI `retail_platform/connectors/orithos_export.py` 将两者映射到原始供应商条款；显式来源原样保留，缺来源的旧行保持兼容，显式 `UNKNOWN`/null 不回退默认或 PO 推导。这是只读边界合同，不修改规范补货策略或交期确认规则；只有正值且 `MANUAL`/`MANUAL_CONFIRMED` 仍然是可执行保护期交期。
- 本地验证为 POS 定向 Maven 95 tests 通过、AI 定向 10 passed、完整离线 193 passed；两侧部署与只读导出检查见[validation](validation.md)。SKR/SCA 只读 native-data 样本已出现 `DERIVED_PO_DUE_DATE` 来源，但仍没有已确认交期；所有门店保持 `SHADOW/BLOCKED`。AI 服务重部署后下一 worker 周期摄取尚未观察，不能把本地 fixture 通过等同于线上 AI 已接收新来源。无供应商编辑、确认、草稿、采购单或业务写入。详见[provenance session](../../../../test-sessions/2026-12-31-retail-platform-lead-time-provenance.md)。

## V2 JSONL 导出回放与本地 SCA 迁移链演练（AI-services，2026-12-31）

- `orithos_export` 的 `_dataset_path` 优先 `.json`、缺失时回退 `.jsonl`；`_load` 对 JSONL 逐行解析对象，`test_connection` 使用同一查找。动机是 PostgreSQL 只读校准导出将大表 `inventory_history` 写为 JSONL，连接器此前只接受 `.json`，真实基线无法经普通路径回放。该回退仅作为本地校准/回放输入，不是第二实时数据源；不改变 schema、策略、模型、门禁或线上服务配置。
- 真实只读 SCA 导出经普通连接器健康检查（5,346 products / 93,636 sales / 124,113 sale_items / 501,808 inventory_history）并同步到本地一次性 SQLite（615,677 行 / 26 表 / 176,730,112 字节）。现有备份、恢复、迁移、校验函数在一次性本地 PostgreSQL 18.7.0（端口 55433）上完成 `BACKUP_VERIFIED`、`RESTORE_VERIFIED`、两次 `COPIED_AND_VERIFIED`、两次 `VERIFIED_MATCH`，0 mismatch，总耗时 208.43s。详见[本地导出回放与迁移链演练 session](../../../../test-sessions/2026-12-31-retail-platform-jsonl-replay-and-rehearsal.md)。
- 这些结果只验证本地真实导出数据在现有工程链路上的可回放和可迁移一致性；不证明生产切库/回滚、线上数据卷备份、RLS/租户隔离、线上后端选择、租户 runtime-SHA、预测或补货认证、运营接受或业务写入。线上仍为 SQLite，三店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`。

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
