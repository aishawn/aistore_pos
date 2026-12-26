# Query Agent 三店扩充测试与核对（2026-12-26）

## 结论

- 在 **Savvy Cellars Altona (SCA)**、**SKR**、**Orithos Demo (Demo)** 三个真实门店登录会话中，用聊天输入框逐条提交并核对 **137 条/店、合计 411 条**扩充测试。
- 覆盖 25 个测试组，包括销售/销量/客单价、品类与商品排行、退款折扣、支付方式、库存、采购、客户、利润、预测、竞品、帮助、澄清和数据缺口边界。
- 对可量化答案使用**独立的只读 PostgreSQL 账本快照**及只读 Forecast/Shadow/Competitor API 核对收入、退款、折扣、成本/毛利、库存、客户余额、税率等；不是只看接口有没有回 200。
- 扩充测试发现了多类真实错答/错路由，已按小步修复并重新部署；逐条结果与可复放用例见 [测试样例 CSV](query-agent-three-store-qa-2026-12-26/test-cases.csv)、[核对结果 CSV](query-agent-three-store-qa-2026-12-26/test-results.csv) 和 [scorecard JSON](query-agent-three-store-qa-2026-12-26/scorecard.json)。

## 环境与范围

| 门店 | 域名 | vendor / outlet | 测试账号角色 |
|---|---|---|---:|
| SCA — Savvy Cellars Altona | `sca.orithos.com.au` | 152 / 205 | ADMIN |
| SKR | `skr.orithos.com.au` | 55 / 87 | ADMIN |
| Demo — Orithos Demo | `demo.orithos.com.au` | 165 / 218 | ADMIN |

- 业务日：2026-12-26（`Australia/Melbourne`）。
- 全部为只读问答；没有写入价、库存、销售或客户数据。
- 自动化通过 ego-browser 的真实 Chromium 聊天 UI 填写问题、点击发送、逐条清空会话；保存每条的原始 `POST /api/ai/assistant` 响应、UI 文案、intent、fastPathId、evidence、表格行、data status、耗时和运行版本。
- 动态当前值（当日累计、当前库存）会在每次同步时变动；比较的是相近时点的只读账本/接口快照。过去营业日的销售与排行金额稳定，逐项与账本精确到分。

## 覆盖矩阵

| 测试组 | 条数/店 | 典型内容 |
|---|---:|---|
| sales / aov / qty | 14 / 3 / 2 | 营业额、交易笔数、平均客单价、啤酒/葡萄酒销量、英文日期、上周六、明确日期范围、无数据日期 |
| ranking / category | 4 / 5 | 单品销量/销售额 Top N，按数量与金额的品类排行，英文品类问法 |
| profit | 8 | 毛利额/毛利率排行、默认最近 7 完整营业日、啤酒/葡萄酒品类过滤、英文 most profit |
| adjustments / payment / closures | 4 / 1 / 1 | 退款/折扣净额、支付方式拆分、无记录关班 |
| inventory / deadstock / cost | 12 / 3 / 1 | 库存健康、总件数/负库存、具体 SKU 库存、资金占用、缺成本、滞销默认/品类/英文 |
| purchase | 5 | 上周、上月、本月至今，中英文采购记录成本 |
| customer | 8 | 客户总数、欠款汇总/摘要、有欠款客户数，中英文 |
| forecast / readiness / competitor | 6 / 3 / 4 | 明天/后天/未来 3、7 天预测；SKU 影子门禁；竞品澄清、缺失与规格匹配 |
| help / help-config | 2 / 4 | 能力目录、角色可见功能、GST 默认税率与非默认税率 |
| clarify / boundary / comparison / compound | 11 / 28 / 1 / 2 | 缺时间澄清、明确拒绝、写/读边界、安全澄清、复合问题 |

完整原文查询与预期 outcome 在 [test-cases.csv](query-agent-three-store-qa-2026-12-26/test-cases.csv)。同一测试组三店使用相同问法；`stock-exact`、`competitor-exact`、`competitor-en-exact` 使用各店实际在售商品名。

## 实际结果

完整回归共跑了 3 轮，每轮三店 137 条 = 411 条，全部完成、无传输错误。分类模型存在偶发的非确定性，三轮各自命中了不同的单点问题；这也属于扩充测试的发现，不能把某一次全量想当然地描述为无失败：

| 完整轮次 | 运行版本 | 逐条通过 | 未通过项与处理 |
|---|---|---:|---|
| A | `fa0d4c04` | 409 / 411 | SCA `stock-summary` 偶发 `report_plan_rejected`；SKR `sales-missing-period` 偶发 `guided_action`。同问各立即重试 2 次均正确（库存概况 62,810 件；营业额先追问时间）。 |
| B | `eaad4bbc` | 409 / 411 | SCA 与 Demo 的同一个英文问法 `What was our total units moved on 2026-12-24?` 被当 `report_adhoc`（SKR 通过）。修复 `3b4915eb` 加窄的确定性 store-wide total-units 路由；部署后在 `82f35b4d` 三店定向复测通过（1,278 / 1,468 / 636 件，与账本一致）。 |
| C | `82f35b4d`（含 `3b4915eb` 与并发 `807c3b53`） | 409 / 411 | SKR/Demo 各 137/137 全过；SCA 有 2 条模型路由异常：`退款多少？` 一次进 `guided_action`（随后 3 次重试全部先追问时间）；`2026-12-24 葡萄酒卖了多少件？` 模型把类别槽写成更窄的「红酒」，答 33 件而不是全葡萄酒 78 件（随后重试 3 次仍有 2 次为 33，说明不是纯一次性噪声）。已在 `42b07d89` 对 `report_qty` 用问句中的明确类别词覆盖模型同义词；部署后 SCA 同问连测 3 次均为 78 件，SKR=144、Demo=17，与 DB oracle 一致。 |

因此最终可核实的状态是：**411 条/轮均已实际执行；可量化的固定口径和历史金额与独立 oracle 一致；最后一处已确认的错答（`qty-wine` 的 33 vs 78）已修复并在最终部署 `42b07d89` 上三店复测通过**。剩余的是分类模型的偶发路由抖动，不应宣称系统已经具备零非确定性。

各店预期状态分布（137 条/店）：

| outcome | 条数/店 | 含义 |
|---|---:|---|
| answered | 90 | 有数据的事实/预测/帮助答案；其中预测明确标 forecast，不能回答的是明确边界 |
| needs_clarification | 16 | 缺时间、竞品商品不明确、盒/箱不可换算等 |
| unavailable | 8 | 员工归属、礼品卡、积分、促销、SKU 预测、竞品有效报价缺失 |
| unsupported | 17 | 不替代相邻指标的明确拒绝（品类利润、净利润、供应商销售、小时拆分、未收货采购等） |
| not_applicable | 6 | 旧目录/客户数辅助路径或注入防护，不属于 query-agent 报表信封 |

`scorecard.json` 保存了 411 条的实际 intent / fastPathId / outcome / data status / 通过标记 / 错误信息；`test-results.csv` 为可直接筛选版本。原始 answer 与 UI 文本（含客户姓名等未脱敏信息）只留在本机被忽略的 `.local/query-agent-work/multistore/final-*.json`，未写进仓库文档。

## 独立核对方式

`oracle.json` 通过只读 PostgreSQL 事务按线上指标定义重算：

- 销售日报：可报告状态 `COMPLETED/INCOMPLETE/REFUNDED`，营业额（含 GST、退款后）、退款前销售额、退款笔数/金额、折扣、交易数、税额、成本、毛利；按门店 `business_date` 与 `Australia/Melbourne`。
- 销量：`ai_rpt_sale_item` 的数量；啤酒/葡萄酒按真实 `CategoryLexicon` 展开；未换算箱规。
- 排行：`SUM(qty)` 与 `SUM(amount)` 排序；商品毛利额/毛利率用商品销售行的成交成本快照、折扣后含税/去税额；缺失成本的行排除在候选外并披露缺行数量。
- 库存：活跃且跟踪库存 SKU 的正/负/零/缺行与件数；成本覆盖按当前 cost fallback；客户余额按 `current_owing`；税率按 `tax_rate` 当前启用配置。
- 预测：另取 `/api/ai/forecast/store-sales?horizonDays=2/3/7` 的真实 Forecast API，核对目标日期、P50 净额/净量、P80/P90、模型/版本、回测质量与限制。
- SKU 影子：另取 `/api/ai/forecast/sku-shadow/report?limit=200`，SCA/SKR 为 8 次待回评、Demo 为 0 次；均没有可报告 WAPE/Bias，门禁未过。
- 竞品：另取 `/api/competition-prices/overview?topN=40&days=30&includePending=false`。三店当前都无仍在有效期内的已核验竞品报价（SKR 有 97 条 VERIFIED，但最新观察为 2026-12-09，超过新鲜度门槛；SCA/Demo 为 0）。

校验脚本（本地）：`.local/query-agent-work/multistore/oracle_build.py`、`post-api-oracle.mjs`、`verify_final.py`。断言包括：结构字段/期间/状态、三条独立核算的金额或计数、排序和限额、缺失/权限边界、拒绝不泄漏金额、预测日期与 API 一致、客户/税率/帮助文案的边界。

## 发现并修复的真实问题

以下修复均位于 `orithopos-master/pos-api` 并在干净隔离 worktree 中通过后端全量测试；每一项均有新增/更新的聚焦 JUnit 回归。

| # | 扩充测试暴露的问题 | 修复后实测 |
|---|---|---|
| 1 | 明确范围 `2026-12-01 到 2026-12-07` 没有“从/自”时只回答首日（SCA 只给 12-01 AUD 2,378.76） | 整个 7 日区间，SCA AUD 24,147.38 / 691 笔 / 毛利 4,801.21，与账本一致；三店同修 |
| 2 | `上周六` 被 `上周` 抢走，返回 12-14..20 整周（SCA 22,928.32） | 单日 2026-12-19，SCA AUD 4,639.18；英文 `last saturday` 同为单日；支持各周几 |
| 3 | 缺时间时，品类销售额、品类销量、商品销量排行、总销量等悄悄按“今天”回答 | 全部改为明确追问时间段；`qty` 快捷路径日期由可选改为必填；补齐 7 个缺时间回归样例 |
| 4 | 商品毛利排行的品类过滤丢失：SCA“毛利率最高的啤酒”曾把 OTHERS 的 BAG(S) OF ICE 78.0% 当啤酒冠军；普通利润排行也丢啤酒类别 | 在 RANKING_CUE 加入毛利/利润/最赚钱等线索；按啤酒过滤后 SCA 毛利率第一为 VB STUBB 3.5% 55.1%，SKR/Demo 各自与 DB 候选中位数核对；毛利率/利润额默认窗口与完整度披露保留 |
| 5 | `2026-12-24 最赚钱的葡萄酒是哪款？` / `Which wine earned us the most profit last week?` 被当葡萄酒推荐（workflow navigate） | 在 workflow 之前确定性进入商品毛利排行，并保留葡萄酒类别过滤；英文单数 most profit 由默认 Top10 改为 1 行，与用词一致 |
| 6 | 问“哪个品类利润最高”却答出单品毛利排行 LOCK & KEY MERLOT | `unsupported_category_profit`，解释仅支持单品毛利额/率或品类销售额/销量，不换榜 |
| 7 | `按净利润给商品排行` 被当成毛利额排行 | `unsupported_net_profit`，明确毛利不是净利润、净利润费用未归集 |
| 8 | `上周哪个供应商销售额最高` 被替换为商品销售额排行（SCA 给了 C/DRY 330ML） | `unsupported_supplier_ranking`，说明账本无供应商归属，并指到采购订单成本汇总 |
| 9 | `2026-12-24 每小时销售额是多少` 回答全天 AUD 8,413.62 | `unsupported_hourly_breakdown`，不再把日合计当每小时 |
| 10 | `帮我预测下个季度的利润` 返回当天营业额/毛利；英文版先进入销售预测追问 | `unsupported_forecast`，说明只能预测门店净销售额/净销量，不能预测利润/成本/单品；支持的门店预测仍正常 |
| 11 | 客户欠款汇总的多种自然问法被客户目录抢走：返回 77 人名单、澄清“不支持属性筛选”或找不到叫“账面”的客户 | 在目录前确定性路由 `report_customer_owing_summary`；SCA 77 客户/6 个正余额/合计 14,862.83，SKR 21/3/20,056.01，Demo 77/0/0，并保留“账面余额非可收回应收”边界 |
| 12 | 商品名带多个空格（legacy Shopfront），聊天展示会折叠空格；`C/DRY 330ML 现在还有多少库存？`、`PERONI NASTRO AZZURO 330ML 的竞品价？` 返回无商品/无库存 | 商品库存与竞品名称解析改为折叠空白匹配；SCA `C/DRY 330ML` 返回 **0 件**（有记录零库存），SKR 对应 Peroni 返回 **76 件**，Demo `C/DRY 330ML` 返回 **-24,231 件**（负数异常但如实），均非“没找到”；竞品能解析到商品后再按已验证新鲜度给 unavailable |
| 13 | `Peroni 现在还有多少库存？` 的 query 槽把尾部“现在”当商品名 | `cleanStockQuery` 去除尾部中文时间词；SKR 正确返回 Peroni 货号/库存而非无结果 |
| 14 | 英文 payment mix 问法被当非法自定义查询；`现金和刷卡各收了多少` 缺时间被当 report_adhoc | 支持 `payment mix/breakdown` 和现金+刷卡短语：带日期进 `report_payment_mix`（列支付方式金额/占比/未对账差），缺时间进入时间澄清 |
| 15 | 自定义“库存资金占用前五/前三个”有时普通拒绝、有时详细提示固定前8，不一致 | 三个门店统一 `query_agent_unsupported` 并给出固定前8的可操作改问；固定问法仍返回完整 8 行 |
| 16 | `一共开了多少张单/小票` 没有确定性路由，一次 Demo 分类服务瞬断直接降级，未得到可回答的客单/交易数 | 补入 TICKET_COUNT 同义词与回归；三个门店该问法直接 `report_aov`（148 笔/客单 56.85 等按店） |
| 17 | 缺时间但只问总销量/营业额/平均客单/商品销售额时，部分旧路径默认今天 | 总销量 fast-path 必须有日期/期间；report fallback 的周期必需项以“用户问句”而非模型捏造的 from/to 为准；统一追问时间段 |

对应实现主要在 `ReportPeriodResolver`、`ReportAdhocRouter`、`ReportQuestionSlots`、`ClassifyQueryNode`、`UnsupportedQuestionScope`、`DirectAnswerService`、`AssistantFastPathRouter`、`ReportTemplateRegistry`、`NativeAiReportQueryService`。新增的聚焦测试方法覆盖上述每一类（期间解析、排序/类别线索、范围守卫、问答输出边界、产品搜索空白规范化等）。

## 最终补修与剩余观察

- `3b4915eb` 为英文 `total units moved/sold` 增加确定性 `report_qty` 路由（窄条件：明确的 store-wide `total ... units moved/sold` 且有时间），回归测试在干净 worktree 中通过。完整回归 A/B 中该问法在 SCA/Demo 偶发走后端语义模型的 `report_adhoc`；在 `82f35b4d` 上定向复测通过，最终 `42b07d89` 上三店也均通过（1,278 / 1,468 / 636 件）。
- `42b07d89` 修复 `report_qty` 的明确中文品类被模型收窄的问题：`ReportQuestionSlots.explicitCategoryHint` 不依赖 ranking cue，`FillReportSlotsNode` 对明确写出的「葡萄酒/啤酒」等规范词覆盖模型 `红酒` 等同义猜测。部署后 SCA `葡萄酒卖了多少件` 三次均 78 件（SKR 144、Demo 17），并回归了啤酒、英文 wine 与无品类商品查询。干净 worktree 在最终树上的全量为 **336 suites / 2,047 tests / 0 failures / 0 errors / 4 skipped**。
- 最终 `42b07d89` 上还做了 7 个受影响/易抖动问法 × 3 店 = 21 条定向复测，全部通过：英文 total units（SCA/Demo）、`Total number of units sold yesterday`（SKR 正确 no_data）、中文总销量、葡萄酒销量、库存总件数/负库存、无周期营业额澄清、开多少张单。原始结果 `postfix-retest.json`。
- 仍观察到少量**模型路由瞬态**，不是数值错答：
  - `目前库存总件数和负库存商品数？` 在 SCA 的一次完整跑里落到 `report_plan_rejected`；同问立即重试两次均正确返回 `report_stock_summary`（62,810 件、1,316 个正库存 SKU、0 负库存、5,073 有效商品）。尝试加入通用 deterministic allowlist 会拦截既有 `负库存/无库存` 专用边界并被现有测试捕获，已回退，没有以破坏旧边界换取“通过率”。
  - `退款多少？` 在 SCA 一次完整跑里落入 `guided_action`；同一问句随后 3 次定向重试全部正确先追问时间段。`营业额多少？` 在 SKR 一次完整跑里也误入 `guided_action`，同问两次重试均正确。
  - 这些入口依赖语义路由模型，偶发后者分类抖动；回答数据层未发生错误。是否进一步把每种口语变体改成确定性规则需在监控中观察，不应盲目放宽 general allowlist。
- 当前线上竞品新鲜报价为空（见上），因此**正向竞品报价**本轮没有 live 正样本；已测到的是：明确商品可解析、过期报价被拒、缺失/多匹配被澄清。正向路径由 `DirectAnswerServiceTest.competitorQuoteRequiresVerifiedObservationAndShowsItsProvenance` 等单测覆盖。
- 当前期间三店都无 `register_closure` 记录，所以关班只验证了 `no_data`；Demo 无已收货采购单，采购仅 SCA/SKR 验证了正数，Demo 验证了 `no_data`。这是业务数据事实，不是接口失败。
- 只使用三个店的管理员登录账号做了 live 测试；非管理员/成本/客户/竞品权限拒绝以已有单测和 handler 合同为准，未用未知账号或写入造多角色。
- `help-en` 能力目录的英文标题/ID/分区为英文，部分条目说明仍复用中文注册文案；功能正确但本地化不完整，作为文案改进项记录，不计为口径错误。

## 代码与回归

- 最终代码提交（主干，部署后运行时版本）：`42b07d89f9c27736056df510cdfc34e103d343f3`；其父链包含本任务的 `3b4915eb`、docs `82f35b4d`，以及他人并发的 `807c3b53`（assistant preview）和 `820bbd19`（Shopfront progress reading）。
- 最终干净 worktree 全量后端：**336 个 surefire 测试套件文件 / 2,047 tests / 0 failures / 0 errors / 4 skipped**（`mvn -q test`，无本机未跟踪文件干扰）。`42b07d89` 部署后的 `version` 三店均为该 SHA，定向复测 21/21 通过。
- GitHub Actions `Backend Java 21 Verify` 在 `3b4915eb` 成功；最终 `42b07d89` 的验证以本地同树全量测试 + 部署后真实 UI 定向复测为准。此前 `Offline Test Gates` 的 UI 子任务有 3 个与本任务无关的 E2E 失败（assistant voice 偏好持久化、Company Settings、登录无障碍/Linkly），未宣称通过；本次未修改 pos-ui。
- 不新建本地构建；未直接写数据库业务表，所有 oracle 连接为只读事务。

## 本机证据索引（未提交，避免包含原始客户文本）

- 逐条原始响应：`.local/query-agent-work/multistore/final-sca.json`、`final-skr.json`、`final-demo.json`
- 完整 run 日志：`final-all-eaad4bbc.log`、`final-all-82f35b4d.log`；三轮存档 `final-fa0d4c04-*.json`、`final-eaad4bbc-*.json`、`final-*.json`
- 重跑瞬态证据：`retry-two-final.json`（SCA stock-summary、SKR sales-missing）、`retry-sca-final.json`（SCA refund-no-period、qty-wine，最终42修复后三次均 78）
- 最终定向复测：`postfix-retest.json`（最终 42b07d89 运行时，21/21）
- 账本/接口 oracle：`oracle.json`、`post-api-oracle.json`、`oracle_build.py`、`post-api-oracle.mjs`
- 校验与评分：`verify_final.py`、`final-scorecard.json`、`final-scorecard.csv`
- 用例/驱动：`final-cases.mjs`、`variant-cases.mjs`、`runner-lib.mjs`、`final-runner.mjs`
