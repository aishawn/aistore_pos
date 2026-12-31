# AI 定价建议引擎（margin-review-v6，含 Phase 1 策略层）

本文描述 Orithos POS 当前「AI 定价建议」的服务器端口径、安全门禁和验证方式。所有页面、助手摘要、决策预览和影子快照共用同一套查询与策略；浏览器只负责渲染，不再自行计算建议价。

## 目标与边界

- 目标：在保持售价含 GST、净毛利口径准确的前提下，向店主提出**可执行、可追溯、可审核**的加价建议；Phase 1 在显式开启策略开关后，额外对慢销/清库商品提出受控降价建议。
- `PRICING_STRATEGY_ENABLED` 默认 `false`；关闭时只走原有的毛利率加价路径。所有建议始终由人工确认，不自动写价。
- AI 关闭时不影响页面只读展示；`AI_ENABLED=false` 的生产约束不变。
- 负库存、成本缺失、税率缺失或固定面额/EPAY 商品一律不产生可执行建议。

## 计算口径

- 售价为 GST 含税价；净售价 = 含税售价 − GST，`GstMath` 按 10% 计算 GST（含税价 / 11 的等价口径）。
- 净毛利 =（净售价 − 单位成本）/ 净售价。
- 当净毛利低于目标毛利率且售价为正时，候选目标价按「成本 / (1 − 目标毛利率)」反推含 GST 货架价，再计算建议净毛利、GST 和净额。
- 销售窗口：店铺时区下截至今天的 28 个营业日，只统计 `COMPLETED`、无退款原因、非关联销售、总额非负的净销量。
- 成本优先级：`product_cost.landed_cost` → `average_cost` → `cost` → 旧的 `product.cost`（带保护条件）；`cost_percentage` 不支持。
- 展示字段：建议价、建议净毛利、当前/建议净额与 GST、成本来源、成本基准、观察时间、样本数、市场参考状态。

## 安全门禁（按顺序）

1. **缺少有效货架价** → `unsaleable`。
2. **固定面额 / EPAY 商品** → `fixed_price`，不按毛利调价。
3. **负库存** → `review_stock`（`NEGATIVE_STOCK`）；本轮保持现有负库存口径，不做任何自动处理。
4. **成本缺失 / 成本百分比** → `missing_cost`。
5. **税率缺失或无法安全计算** → `review_tax`。
6. **人工锁价**：商品在门店存在生效中的 `product_price_lock` → `review_locked` + `MANUAL_PRICE_LOCK`。保留候选目标价 `marginCandidatePrice`，可执行建议价/净额/GST 置空；锁到期或被解除后自动恢复评估。人工直接改价不被该锁阻止。
7. **成本来源与新鲜度门禁**（仅对 `product_cost.landed_cost` 生效）：
   - 来源不是 `product_cost.landed_cost` → `review_cost` + `COST_SOURCE_UNVERIFIED`；
   - `cost_basis` 不是 `AS_RECORDED` / `EXCLUDES_GST` → `COST_BASIS_UNVERIFIED`；
   - `observed_at` 缺失或无效 → `COST_OBSERVED_AT_MISSING` / `COST_OBSERVED_AT_INVALID`；
   - 观察时间超过 `app.pricing.max-cost-age-days`（默认 90 天）→ `COST_STALE`；
   - 样本数小于等于 0 或缺失 → `COST_PROVENANCE_INCOMPLETE`。
   - 以上任一情况均为 `review_cost`：保留 `marginCandidatePrice` 供人工查看，但可执行建议价、建议净额、建议 GST 全部置空。
8. **促销锁依赖**：读取 `shopfront_promotion_snapshot` 与商品门店映射，检查所有当前生效的促销（含多商品、express、mix-criteria、客户组、显式排除项）。命中有效促销 → `review_promotion` + `PROMOTION_ACTIVE`；促销快照缺失、过期（默认超过 24 小时）、格式错误或查询异常 → `review_promotion` + `PROMOTION_STATUS_UNAVAILABLE`（失败闭合）。保留候选目标价，可执行建议价置空。
9. **调价冷却期**：最近一次真实默认价变更发生在 `app.pricing.cooldown-days`（默认 14 天）内 → `review_cooldown` + `PRICE_CHANGE_COOLDOWN`。返回 `cooldownUntil` 截止时间；候选价保留，可执行建议价置空。同价写入不重置冷却计时。
10. **单次涨幅上限**：候选价较当前售价涨幅超过 `app.pricing.max-raise-pct`（默认 0.20）→ `review_cost` + `RAISE_EXCEEDS_MAX_STEP`。
11. **市场证据门禁**：
   - 缺少新鲜、已验证的本地市场参考（状态非 `OK`、来源数不足 2 或参考价无效）→ `review_market` + `MARKET_REFERENCE_UNAVAILABLE` / `STALE` / `INSUFFICIENT` / `UNVERIFIED`；
   - 候选价或当前价相对市场参考高出 15% 以上 → `review_market` + `ABOVE_VERIFIED_MARKET`。
   - 市场数据异常按不可用处理（失败闭合），不因取数异常而放行加价。
12. 全部通过且净毛利低于目标 → `raise`；已达到/超过目标 → `ok`。

## 策略层：受控降价与清库（Phase 1）

- 仅当基础评估结果为 `ok`（已达标，没有可执行加价）且 `PRICING_STRATEGY_ENABLED=true` 时，才调用 `PricingStrategyEngine`。`raise` 路径完全保留原门禁。策略返回 `lower` 或 `clearance` 时才替换建议价与原因；否则保持 `ok`。
- 角色判定：`avgDaily = soldUnits / salesWindowDays`，`stockCoverDays = onHand / avgDaily`（零销量且有库存按无穷大处理）。先应用 `category-roles`（支持 `category`、`vendor:category`、`vendor:outlet:category`）；否则 `avgDaily < slowMovingDailyUnits` 且覆盖天数达到 `clearanceStockCoverDays` → `clearance`，低于 `slowMovingDailyUnits` → `long_tail`，`avgDaily >= trafficDailyUnits` → `traffic`，其余 → `core`。
- 默认角色政策：`traffic`（可受控降价 10%）、`core`（15%）、`premium`（12%）、`long_tail`（可清库，最大降幅 20%）、`clearance`（可清库，最大降幅 25%）。`role-strategies` 可按 `role`、`vendor:role`、`vendor:outlet:role` 覆盖，最具体匹配生效。
- `lower`（受控降价）：角色必须允许 `controlledLower`，销量低于 `slowMovingDailyUnits` 且库存覆盖达到 `slowMovingStockCoverDays`，并且存在**已验证**的市场参考（状态 `OK`、来源数 ≥ 2、参考价 > 0）。市场参考价必须比当前价低超过 `minimum-price-change` 才触发。目标价为 `max(含 GST 最低毛利底价, max(单次最大降幅后的价格, 市场参考价))`；即市场参考价过低时不会低于毛利底价，也不会超过单次降幅。原因码：`STRATEGY_SLOW_MOVING`、`MARKET_REFERENCE_LOWER`。
- `clearance`（清库）：角色政策允许 `clearance`，且商品属于 `clearance` 角色，或库存覆盖 ≥ `clearanceStockCoverDays` 且销售窗口内销量 ≤ `clearanceMaxSoldUnits`；不要求市场参考。目标价同样受最低毛利底价和单次最大降幅约束。原因码：`STRATEGY_CLEARANCE`、`DEAD_OR_EXCESS_STOCK`。
- 毛利底价按成本与税率反推：`cost / (1 - minimumMarginFloor) * (1 + taxPercent / 100)`；建议价按 `roundingStep` 向下取整，若取整后低于底价则向上取整到步长；仍低于底价、低到当前价内不足 `minimum-price-change` 或净毛利低于底价时，不产生建议，保持 `ok`。
- 双向安全：基础评估的固定面额/EPAY、负库存、成本缺失/不可执行、税率缺失、成本来源与新鲜度门禁、人工锁价、活动促销、促销查询失败、调价冷却，以及 `onHand <= 0`，对降价/清库同样生效。降价/清库候选命中这些门禁时不会生成可执行建议（保持 `ok`）；加价路径仍按上面的 `review_*` 状态展示。人工锁价只限制 AI 建议，不阻止人工在台账中直接改价。
- 建议价、建议净额、建议 GST 仍由服务端计算；写价前 `ProductController` 会按同一服务重新评估并校验 `suggestionId`、状态（`raise`/`lower`/`clearance`）和保存后回读。

## 数据库层调价历史

- 迁移文件：`pos-api/src/main/resources/db/migration_price_change_cooldown.sql`，由 `CompetitorPriceSchemaMigrator` 在业务数据源启动时执行，使用事务级 advisory lock、`IF NOT EXISTS` 和 `CREATE OR REPLACE`，可重复执行。
- 表 `product_price_change`：记录 `product_price` 的真实变更（`vendor_id`、`outlet_id`、`product_id`、`price_point_id`、`old_price`、`new_price`、`changed_at`）。
- 触发器 `trg_product_price_change`：`AFTER INSERT OR UPDATE OF price OR DELETE ON product_price`。更新价格仅在新旧价格不同时记录；删除记为 `old_price`；首次插入记为 `new_price`。
- 在数据库层记录可覆盖单条编辑、批量编辑、导入和脚本等所有写入路径，不依赖调用方自行打时间戳。
- 冷却查询按商品/门店取最近一条 `old_price IS NOT NULL` 的真实变更（包括删除价格点），任一价格点改价都会暂停当前建议；首次插入价格点（`old_price IS NULL`）不触发冷却。

## 人工锁价与促销锁

- 人工锁价迁移：`pos-api/src/main/resources/db/migration_price_lock.sql`，创建 `product_price_lock`（主键 `product_id, outlet_id`，含 `locked`、`reason`、`locked_by`、`locked_at`、`locked_until`），由 `CompetitorPriceSchemaMigrator` 启动时执行，幂等且使用独立事务 advisory lock。
- 接口（需要 `ai.price_suggestions` 权限，商品/门店按当前登录 vendor/outlet 校验）：
  - `GET /api/products/{productId}/price-lock` 查询当前锁；
  - `PUT /api/products/{productId}/price-lock`，body：`{"locked": true, "reason": "Wait for supplier meeting", "lockedUntil": "2027-01-05T00:00:00Z"}`（`locked=false` 表示解除；`lockedUntil` 可选，必须晚于当前时间，不传表示直到手动解除）；
  - `DELETE /api/products/{productId}/price-lock` 解除锁。
- 锁只暂停 AI/自动建议价，不阻止人工在商品台账中直接改价。商品定价建议详情页提供「Automatic price increases」锁价控件，可填写原因、选择到期时间（7/30/90 天或不过期）、解除或清除已过期锁。
- 促销锁读取最新 Shopfront 促销快照和商品映射；促销快照由 Shopfront 同步任务维护。没有商品映射时不视为“有促销”；存在映射但快照缺失、过期或异常时失败闭合，所有待加价商品进入 `review_promotion`。

## 队列健康指标

- `GET /api/products/price-suggestions/metrics?marginTarget=...&q=...` 返回当前门店、当前搜索条件下的整队列统计，不受列表分页限制；与建议列表复用同一套查询和策略评估，分批计算以避免单次市场/促销查询过大。
- 响应包含 `total`、`actionable`、`onTarget`、`needsReview`、`excluded`、`byStatus`、`reviewReasons`，以及 `costEvidenceReviews`、`cooldownHits`、`lockHits`、`promotionReviews`、`maxStepReviews`、`marketEvaluated`、`marketVerified`、`marketCoveragePct`、`generatedAt`、`engineVersion`。
- `actionable` 统计 `raise`、`lower`、`clearance`；`onTarget` 只统计 `ok`。`byStatus` / `reviewReasons` 同时反映新状态。
- 市场覆盖率只统计实际到达市场门禁的行（`raise`、`lower` 或 `review_market`）；`marketVerified` 要求市场参考状态为 `OK`、来源数不少于 2 且参考单价大于 0。没有任何行到达市场门禁时 `marketCoveragePct` 为 `null`，前端显示 `—`。
- 定价建议页顶部「Queue health」面板与列表并行加载；指标接口失败只在该面板提示并可单独重试，不阻塞建议列表。

## 配置

`application.yml` 中 `app.pricing`：

| 环境变量 | 默认值 | 含义 |
| --- | --- | --- |
| `PRICING_MAX_RAISE_PCT` | `0.20` | 单次建议加价上限（0 到 5 之间） |
| `PRICING_MAX_COST_AGE_DAYS` | `90` | landed cost 观察时间最大允许天数（1–3650） |
| `PRICING_COOLDOWN_DAYS` | `14` | 默认价变更后的冷却天数（0–365，0 关闭冷却） |
| `PRICING_PROMOTION_SNAPSHOT_MAX_AGE_HOURS` | `24` | 促销快照最大允许年龄小时数（1–720），超龄视为不可用并暂停加价 |
| `PRICING_STRATEGY_ENABLED` | `false` | Phase 1 双向策略总开关；关闭时不产生 `lower`/`clearance` |
| `PRICING_MINIMUM_MARGIN_FLOOR` | `0.12` | 降价/清库不得跌破的最低净毛利率（0 到 1 之间） |
| `PRICING_MAX_LOWER_PCT` | `0.15` | 默认单次最大降价比例（0 到 1 之间；角色政策可覆盖） |
| `PRICING_SLOW_MOVING_DAILY_UNITS` | `0.25` | 慢销判定：销售窗口内日均销量阈值 |
| `PRICING_SLOW_MOVING_STOCK_COVER_DAYS` | `60` | 慢销判定：库存覆盖天数下限 |
| `PRICING_CLEARANCE_STOCK_COVER_DAYS` | `120` | 清库判定：库存覆盖天数下限，也用于默认角色分类 |
| `PRICING_CLEARANCE_MAX_SOLD_UNITS` | `1` | 清库判定：28 天最大销量 |
| `PRICING_MINIMUM_PRICE_CHANGE` | `0.10` | 触发及执行一次降价所需的最小含税价差（澳元） |
| `PRICING_ROUNDING_STEP` | `0.05` | 建议价取整步长（0 表示只取整到分） |
| `PRICING_SALES_WINDOW_DAYS` | `28` | 日均销量与库存覆盖的销售窗口天数 |
| `PRICING_TRAFFIC_DAILY_UNITS` | `0.5` | 默认归类为 `traffic` 的日均销量阈值 |

`category-roles` 与 `role-strategies` 是嵌套 Map，需在 YAML 的 `app.pricing` 下配置（见 `application.yml` 注释示例）；没有环境变量扁平映射。

## 可追溯性

- `PriceSuggestionIdentity` 的 `inputsHash` 包含商品、当前价、成本、观察时间、目标毛利、市场上下文和 `cooldownUntil` 等输入；`suggestionId` 由输入哈希派生。
- 调价记录 `price_suggestion_interaction` / `price_suggestion_outcome` 继续记录服务端校验后的建议与实际写入回读；写价前由 `ProductController` 重新校验建议 ID、状态白名单与保存后的回读。
- 成本证据不完整、市场参考不可用或处于冷却期时，建议不可执行，前端展示对应原因与冷却截止时间。

## 验证

- 单元/接口测试：`cd pos-api && mvn -B test`（至少覆盖 `PricingStrategyEngineTest`、`PriceSuggestionServiceTest`、`PriceSuggestionMetricsTest`、`PriceSuggestionPolicyTest`、`ProductPriceLockControllerTest`、`ShopfrontProductOfferPromotionGuardTest`、`ProductControllerPriceReviewTest`、`NativePriceSuggestionServiceTest`、`PriceSuggestionOutcomeServiceTest`、`AiDecisionServiceTest`、`AiDecisionShadowSchedulerTest`、`CompetitorPriceSchemaMigratorTest`）。
- 前端：`cd pos-ui && npx eslint src/lib/price-suggestions-native.ts src/lib/price-policy.ts src/components/OdooPriceSuggestionsPage.tsx && npx tsc --noEmit`，以及 `npx tsx --test src/lib/price-suggestions-native.test.ts`。
- PostgreSQL 真实契约（需要**一次性测试库**，绝不能指向生产库）：先加载 `db/schema.sql`，再设置 `ORITHOS_PG_TEST_URL`（可选 `ORITHOS_PG_TEST_USER` / `ORITHOS_PG_TEST_PASSWORD`），执行 `mvn -Dtest=PriceSuggestionPostgresTest test`。测试会自行应用 `migration_product_cost_landed.sql`、`migration_price_change_cooldown.sql` 与 `migration_price_lock.sql`，并验证成本门禁、28 天窗口、负库存、市场异常、冷却与人工锁行为。本机没有可用 PostgreSQL 时该测试会被条件跳过，不能把「跳过」当作契约已通过。

## 已知限制

- 调价历史从迁移上线后开始记录，无法回填上线前的价格变更；因此上线前的旧改价不会触发冷却期。
- 冷却暂停对商品默认最低数量档位的建议；任一价格点的真实变更或删除都会触发该商品的冷却，首次插入不触发。
- 成本来源/新鲜度门禁目前只作用于 `product_cost.landed_cost`；其余成本来源按「非可执行」处理（`COST_SOURCE_UNVERIFIED`），不直接给出加价建议。
- Phase 1 的降价/清库由确定性规则、销量和库存天数驱动，不是需求预测或价格弹性模型；默认关闭，需按门店/角色逐步放量并观察 outcome。
- 市场参考只取当前档位（默认单件档）的本地市场参考；清库可不依赖市场参考，但严格受毛利底价和单次降幅约束。策略尚未实现自动改价、竞品自动跟价或机器学习优化。
- 促销锁基于 24 小时内的快照（可配置），不会实时查询 Shopfront。
- 统一写入门禁的扩展（所有价格写入接口都强制校验建议状态/幂等/审计）与 PostgreSQL 契约的自动 CI 执行仍是后续工作。
