# AI 助手开放式问答质量整改（2026-12-30）

日期：2026-12-30（Asia/Shanghai）

范围：Orithos POS AI 助手（网站 `surface=assistant` 与
Orithos Assistant 浏览器插件 `surface=browser_extension`）。两者复用同一条后端问答链路：
`POST /api/ai/assistant` → `AiAssistantController` → 问答图谱与工具层，因此 网站修复 = 插件修复。

本报告记录：问题复盘、当前问答架构、本轮根因与修复、测试用例与结果、剩余能力边界。

---

## 1. 问题复盘

用户提供的线上截图显示开放式、多轮追问的真实使用：

| 截图问题 | 当时表现 |
| --- | --- |
| 昨天销量如何？ | 正常返回结构化的 Sales snapshot 卡片 |
| 销售数据存了多久的？2 年？ | 返回系统知识（无保存上限），但出现生硬兜底文案 |
| 没听懂，说大白话 | 「Orithos 现在无法完成这个请求，请稍后重试。」（RESPONSE 链路失败） |
| 1330 是什么商品？/ 5084 和 1330 的区别 | 只返回占位文案「Search product」 |
| 最近的采购单 / 最近采购了什么商品，目前状态 | 「正在打开对应页面」或「Entity lookup」，没有直接回答 |
| 最近需要补多少种商品的货 | 结构化数据表，但文本与表格口径不一致 |
| 哪个客户喜欢在我们家买商品 | 只显示「Showing customers for …」的后台查询 |
| 最近需要补多少种商品的货？ | 出现「当前有正库存 67035 件…5084 个商品中有 0 个负库存」与「负库存属于数据异常」前后矛盾 |

结论：**不是模型不够强，而是模型被一连串确定性路由缺陷、权限限制、占位返回、
参数契约问题挡在了真正的问答链路之外**。同一个模型在链路修通后能正确回答开放式追问。

---

## 2. 当前问答架构（生产）

```
Browser / Chrome Extension  (POST /api/ai/assistant, surface=assistant|browser_extension)
        │
        ▼
AiAssistantController ── ask(...) ──▶ PosAssistantGraphService (LangGraph 风格问答图谱)
        │
        ▼
ClassifyQueryNode  (确定性优先，LLM 兜底)
        ├─ ① AssistantFastPathRouter：问候/能力/直答等确定性快路径
        ├─ ② DirectAnswerService：需要权威数据的确定性直答
        │      · 商品身份/条码/SKU 核对（新）
        │      · 库存、采购单、采购商品清单（新）
        │      · 客户洞察（仅当关联度足够，否则如实拒答）
        │      · 报表定义/时间口径/系统知识
        ├─ ③ FastIntentRouter：LLM 语义意图分类（search_product/report_* 等）
        ├─ ④ QueryAgentService（OpenRouter planner → 原生报表 SQL → 摘要）
        │      · 只读查询出站：orithos_o{outlet}.ai_rpt_* 视图，按门店隔离
        │      · 每门店独立只读连接池 AiReportDataSourceRegistry，DB 角色 orithos_ai_ro_o{outlet}
        │      · 时间范围/能力校验失败时返回 query_agent_clarify / query_agent_unsupported
        └─ ⑤ 旧版 RESPOND 兜底 → GenerateResponseNode
                │
                ├─ system prompt = DB 配置的 respond_system（AI 设置）+ 代码追加的货币口径
                ├─ PosAssistantTools：lookupProduct / searchProducts / 报表工具等
                ├─ RemoteAiGateway.completeWithTools → Spring AI ChatClient
                │      primary=qwen-plus，失败回退 qwen-flash，maxRetries=1
                └─ 统一工具结果 → 模型生成最终自然语言答案
        │
        ▼
AiGateway (Orithos AI Services, FastAPI: /v1/chat/completions 代理到上游模型)
        │
        ▼
模型供应商（Qwen / OpenRouter）

数据层（Orithos 原生，只读）：
  public.ai_rpt_product（商品主数据）
  public.purchase_order / order_product / supplier（通过新建的租户 AI 视图只读暴露）
  ai_rpt_purchase_order / ai_rpt_purchase_order_item  ← 本轮新增，自动建在 orithos_o{outlet}
```

关键设计约束（不能绕过）：

- AI 数据访问必须租户隔离：per-outlet 只读账号只能读 `ai_rpt_*` 视图，不能读基础表。
- 金额/毛利/销量口径以原生报表为准；时间口径使用门店时区 `Australia/Melbourne`。
- 敏感数据不足时如实拒答，不编造（如客户身份关联不足、供应商不完整）。

---

## 3. 本轮根因与修复

| # | 现象 | 根因 | 修复 | 提交 |
| --- | --- | --- | --- | --- |
| 1 | 模型回答「AI 回复服务暂时不可用」 | Spring AI 的 `CallResponseSpec` 只能被消费一次：`response.content()` 后再 `response.chatResponse()` 会抛 `IllegalStateException: No CallAdvisors available to execute`，工具链路全部失败降级 | 只取一次 `ChatResponse`，文本与 usage 都从同一个对象派生 | `6025bbe1` |
| 2 | 「最近有下采购单吗 / 最近采购了什么」只打开页面或占位提示 | 门店只读 AI 账号没有 base 表权限；`recentPurchaseOrders` SQL 抛异常被吞成 `native_report_unavailable` | 新增租户视图 `ai_rpt_purchase_order`、`ai_rpt_purchase_order_item` 并授权只读；原生报表改读视图；订单数用 `COUNT(DISTINCT po.id)`；确定性直答返回订单数/最近商品/状态/库存 | `27846340`、`ac13f62f` |
| 3 | 「1330 是什么商品？」只回「Search product」 | 商品身份问题走了 LLM 快速意图 `search_product`，该分支只回模型摘要占位文案 | 新增 `ProductEntityQuestion` + `DirectAnswerService` 目录直答（SKU/条码精确匹配，A$ 售价、库存、条码、在售状态），并把 `lookupProduct` 登记为工具；QueryAgentService 加护栏 | `27846340`、`687c169c` |
| 4 | 排名追问「它还有多少库存？」变成澄清问题 | `withProductFocus` 要求上一步表格恰好 1 行才写入 `focus_product_*`；排行榜 10 行导致后续「它」没有指代对象 | 非空即可聚焦：取排名第一行作为后续指代焦点（id/名称/销量），并在测试中固化 | `687c169c` |
| 5 | 部署后后端启动崩溃（迁移失败） | 新增的 AI 视图引用了 `purchase_order` 精度列，`PurchaseOrderSourcePrecisionSchemaMigrator` 的 `ALTER COLUMN` 被依赖视图阻塞 | 列已是 `numeric(20,8)` 时跳过 ALTER；首次路径先删 AI 视图再迁移，AI 层懒加载自动重建视图 | `06745412` |
| 6 | 「5084 和 1330 的区别」金额写成 `$4.99`/`¥` | 响应模型 system prompt 没有强约束货币口径 | `GenerateResponseNode` 追加 `RESPONSE_CURRENCY_POLICY`：一律 `A$`，不得写裸 `$`/`¥`/`USD`，价格按工具结果原样引用 | `74cc8453` |
| 7 | 「最近哪个商品卖得最好？」被模型猜成「今天」 | OpenRouter planner prompt 规则未覆盖「最近/近期/recently」这类模糊时间 | planner 规则补充：未给明确天数/日期的「最近/近期」视为缺失 time 参数，必须先澄清时间范围，不能默认今天/昨天/7 天 | `74cc8453` |
| 8 | 规则补充后「最近」仍偶发被模型填成当天并直接出报表（planner 输出不稳定） | `QueryAgentPlanValidator.mentionsPeriod` 只要 `from/to` 非空或问题含「最近」就判为有周期，确定性护栏没有生效 | 新增确定性 `vagueRecentPeriod` 护栏：`requiresPeriod` 能力在无明确周期的「最近/近期/recently」问法下先澄清时间；含天数/日期（如「最近 7 天」「最近一个月」）仍按正常计划执行 | `daf307c0`（远程 `2c5fbb33`） |
| 9 | S7「哪个客户喜欢在我们家买商品」与 S12「谁买得最多」的覆盖率数字不一致（164,472/392 vs 163,559/276） | 客户洞察拒答走 `ai_rpt_customer_sale` 视图（含未完成/退款状态），客户目录走 `CustomerDirectoryReader.linkage` | 客户洞察统一复用 `CustomerDirectoryService.coverage`（`CustomerDirectoryReader.linkage`），回退仅限异常/为空 | `7ffc17d5`（远程 `1511537a`） |

附带加固：`0d75c31e` 把 AI 工具往返测试改为容器构建可自包含。

---

## 4. 测试设计与结果

### 4.1 测试脚本

`.local/ai-open-probe/probe.mjs`：真实登录线上站点 → 以固定 `threadId` 逐轮 POST
`/api/ai/assistant`（`surface=assistant|browser_extension`）→ 打印每轮 `ms/intent/fastPathId/source/llmFallback/answer`
并写出原始 JSON 到 `.local/ai-open-probe/out/`。场景文件：`scenarios-after-fix.json`（12 个场景）、`scenarios-s2-s9.json`。

### 4.2 场景与结果（最终验证版本 `ccfa5306`）

最终验证版本：SKR 与 Demo 的 frontend/backend 均为 `ccfa5306`（2026-12-29T20:18:02Z 构建；首次完整验证在 `1511537a`）。
SKR 12 个场景全部通过（原始输出 `.local/ai-open-probe/out/full-skr-assistant-ccfa5306.txt`）：

| 场景 | 问法 | 实际结果 |
| --- | --- | --- |
| S1 | 昨天销量如何？→ 销售数据存了多久的？2 年？→ 没听懂，说大白话 | t1 1.0s 确定性销售额/毛利；t2 0.6s 系统知识：无 2 年保存上限、目标回溯 2010-01-01、90 天只是就绪覆盖门槛；t3 10.1s 模型用大白话解释（LLM） |
| S2 | 1330 是什么商品？ | 0.8s `product_identity` 确定性直答：MARS MALTESERS PCH 140GM、GROCERIES、在售、A$6.99、库存 12、条码 9300682047500 |
| S3 | 5084 和 1330 的区别 | 8.3s 模型对比两商品（类别、用途、售价 A$4.99/A$6.99、库存 0/12、条码），金额均为 A$ |
| S4 | 最近有下采购单吗？ | 0.7s 确定性直答：2026-12-01 至 2026-12-30 内 62 条未取消采购单，最近下单 2026-12-28，列出最近几笔 |
| S5 | 最近采购了什么商品，目前商品的状态 | 0.8s 确定性直答：62 条采购单、730 种商品；列出最近采购商品、在售状态、最近采购日期与在手数量 |
| S6 | 最近需要补多少种商品的货？ | 16.3s 打开 `/stock/replenishment`，给出 157 个商品建议补货，文本与数据口径一致 |
| S7 | 哪个客户喜欢在我们家买商品？ | 0.7s 确定性如实拒答：163,559 笔已完成销售中仅 276 笔（0.2%）关联客户账户，不给偏好/排名结论 |
| S8 | 最近需要补多少种商品的货？ | 1.4s 同 S6，157 个商品 |
| S9 | 最近哪个商品卖得最好？→ 那昨天呢？→ 它还有多少库存？ | t1 2.1s 确定性澄清「要查哪个时间段？」（`query_agent_clarify`）；t2 1.6s `query_agent` 报表（2026-12-29 前 10 名，STONE&WOOD PACIFIC ALE 330ML 192 件/AUD 719.92 第一）；t3 0.7s 确定性库存 18 件 |
| S10 | 昨天销量如何？→ 没听懂，说大白话 | 1.0s 报表 → 4.9s 模型用大白话解释 A$3982.76 / 毛利 A$922.38 |
| S11 | 昨天卖了多少钱？毛利多少？卖得最多的是什么商品？ | 0.9s 复合拆 3 问逐答（销售额/毛利/排行）；已知限制：part2 沿用整份销售报表 |
| S12 | 谁买得最多？→ 为什么？→ 可以做什么？ | t1 0.7s 客户目录（11 位客户，276/163,559 关联）；t2 0.7s 确定性 `customer_coverage_follow_up` 用同一覆盖率解释原因；t3 0.6s 确定性 `capability_directory` 权限感知能力清单 |

#### 4.2.1 Demo 站（同一版本 `ccfa5306`，12 场景全部通过）

原始输出 `.local/ai-open-probe/out/full-demo-assistant-ccfa5306.txt`。Demo 数据与 SKR 不同，断言按「口径一致 + 不编造」判断：

- S1：t1 0.7s 营业额 AUD 3057.33 / 毛利 AUD 601.66；t2 0.6s 系统知识；t3 11.8s 模型大白话。
- S2 / S3：Demo 商品目录没有 1330 / 5084；S2 0.6s `product_identity` 直答「商品目录中没有找到与“1330”匹配的商品」，S3 5.7s 模型提示核对编号，均未编造商品。
- S4 / S5：0.6s 确定性直答 —— Demo 无采购单（累计 0 条），无采购记录。
- S6 / S8：3.8s / 0.9s，建议补货 554 个商品（两问一致）。
- S7：0.6s 如实拒答：66,565 笔已完成销售中 18 笔关联客户（0.0%）；S12 t1 客户目录同样口径（6 位客户，18/66,565）。
- S9：t1 2.1s 确定性澄清「要查哪个时间段？」；t2 0.8s 确定性昨日第 1 名 C/DRY CAN 375ML（94 件 / AUD 255.94）；t3 0.6s 确定性库存 -22734 件并标注「负库存属于数据异常」。
- S10：0.7s 报表 → 4.7s 大白话（AUD 3057.33 / 毛利 AUD 601.66）。
- S11：0.8s 复合拆 3 问逐答。
- S12：t1 0.6s 客户目录 → t2 0.6s 确定性覆盖率解释 → t3 0.6s 确定性能力清单。

### 4.3 插件与网站同链路验证

`surface=browser_extension` 在最终版本 `ccfa5306` 复跑 S2/S3/S9/S12（`.local/ai-open-probe/out/ext-s9-s12-skr-ccfa5306.txt`）：
S2 0.6s `product_identity`；S3 7.6s 模型对比 A$；S9 t1 3.0s 澄清 → t2 1.6s 排名 → t3 0.7s 库存 18；
S12 t1 0.7s 客户目录 → t2 0.6s `customer_coverage_follow_up` → t3 0.6s `capability_directory`。
与网站结果一致（同一 `POST /api/ai/assistant` 后端路径，仅前端展示不同）。

### 4.4 单元/聚焦测试

- `RemoteAiGatewayToolTest`（工具响应只读一次）
- `ProductEntityQuestionTest`、`DirectAnswerServiceTest`、`PosAssistantGraphServiceProductFocusTest`
- `GenerateResponseNodeTest`（货币口径进 system prompt）
- `OpenRouterQueryAgentPlannerTest`
- `QueryAgentServiceTest`（新增：模糊「最近」澄清、已有明确周期时不误伤）
- `QueryAgentPlanValidatorTest`、`CustomerDirectoryServiceTest`
- `ClassifyQueryNodeTest`（新增：快路径模糊「最近」先澄清；S12「为什么 / 可以做什么」直答）
- `ClassifyQueryNodeFastRouterTest`（新增：LLM 选 `report_top_product` + 「最近」仍先澄清）
- `CapabilityDirectoryServiceTest`（新增：裸「可以做什么 / 有什么功能」命中权限感知清单）
- 相关回归：`FollowUpSupportTest`、`FillReportSlotsNodeTest`、`ReportPlanGateNodeTest`

---

## 5. 剩余能力边界（本轮未改变）

- **Demo 站线上验证已完成**：2026-12-30 使用有效管理员凭据对 Demo 复跑 12 场景全部通过（见 4.2.1）；`.local/demo-uat.env` 中的旧凭据会返回 40101，仅影响本地探针默认读取（验证时用环境变量覆盖，未修改任何账号）。
- **客户洞察/客户偏好**：客户与订单关联覆盖低（SKR 0.2% / Demo 0.0%），保持如实拒答；「为什么」现在用同口径覆盖率确定性解释。
- **供应商/员工/商品毛利排名、复杂聚合**：Query Agent 暂不支持，返回 `query_agent_unsupported`（fail-closed）。
- **复合问句**：多问句可拆解，但部分子问题（如「毛利多少」）可能重复整套销售报表，后续可细化 slot 拆解。
- **模糊时间与指代**：无明确时长的「最近/近期/recently」由确定性护栏先澄清；「它」等指代依赖 `focus_product_*`，已验证排名首行可被后续库存追问复用。
- **延迟**：确定性路径约 0.6–2.1 s（补货建议约 0.9–16.3 s，取决于预测计算）；需要模型生成/工具往返的链路约 4–12 s。

## 6. 变更清单

代码提交（main）：`6025bbe1`、`27846340`、`0d75c31e`、`ac13f62f`、`687c169c`、`06745412`、`74cc8453`、`daf307c0`、`7ffc17d5`、`96ec47cf`；
线上最终验证版本：远程主分支 `ccfa5306`（frontend/backend 均为 `ccfa5306`，2026-12-29T20:18:02Z 构建）；另 `2c5fbb33` 为 `daf307c0` 的远程重放提交。文档/本地提交经 GitHub API 重放为同树不同 SHA，属正常现象。

关键文件：

- `pos-api/src/main/java/com/orithos/modules/ai/gateway/RemoteAiGateway.java`
- `pos-api/src/main/java/com/orithos/modules/ai/answer/DirectAnswerService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/agent/ProductEntityQuestion.java`
- `pos-api/src/main/java/com/orithos/modules/ai/agent/OpenRouterQueryAgentPlanner.java`
- `pos-api/src/main/java/com/orithos/modules/ai/report/NativeAiReportQueryService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/report/AiReportTenantProvisioner.java`（视图 DDL/授权）
- `pos-api/src/main/java/com/orithos/modules/ai/PosAssistantTools.java`
- `pos-api/src/main/java/com/orithos/modules/ai/PosAssistantGraphService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/GenerateResponseNode.java`
- `pos-api/src/main/java/com/orithos/modules/ai/agent/QueryAgentService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/agent/QueryAgentPlanValidator.java`
- `pos-api/src/main/java/com/orithos/modules/ai/CustomerDirectoryService.java`
- `pos-api/src/main/java/com/orithos/modules/ai/ClassifyQueryNode.java`
- 对应测试文件与迁移器 `PurchaseOrderSourcePrecisionSchemaMigrator`

---

## 7. 扩展开放式问答测试（不同问法，第二轮）

为验证不止用户原始 12 个问题能通过，另建 36 个场景 / 83 轮的多轮开放式问法（`scenarios-expanded.json`，中英混合：换说法、指代追问、模糊时间、纠正、格式要求、写操作/注入拒绝、预测解释、客户欠款、滞销、支付方式等），在 SKR 与 Demo 两站、同一助手接口 `/api/ai/assistant` 上复跑。原始输出：`out/expanded-{skr,demo}-assistant-<版本>.txt` 与 `out/probe-*-assistant-*.json`。

### 7.1 扩展轮修复

- `c9c5620c`（远程 `d7533b05`，SKR+Demo 已上线验证）：`退款了几笔` 继承上一轮报表期间并确定性走 `followup_sales_adjustments`（不再变成今日平均客单价）；英文 `Why can't you rank them?` 走 `customer_coverage_follow_up` 确定性覆盖口径解释，与目录回答同口径（SKR 277/163,565、Demo 18/66,565）；planner 提示新增纯格式追问规则（本轮未稳定生效，见 7.2）。
- `df1a9e30`（远程 `1273e211`，SKR+Demo 已上线验证：两站 `？？？` 均返回 `intent=qa / fast_path_id=empty_question_clarification`，HTTP 200 code 0，SKR 1451 ms / Demo 747 ms）：`？？？` 等纯标点/纯符号问题此前在 `AssistantFastPathRouter` 死库存正则全空组上触发 `Map.of("days", null)` NPE（接口 `code=50210`，后端日志 NPE / 75 ms）；现先确定性澄清（`empty_question_clarification`）并加空组守卫，不调用模型。
- 之前已上线的商品身份/价格/库存快路径在扩展问法中继续有效：SKR `What is product 1330?` → `product_identity`（含售价 A$6.99、库存 12、条码 9300682047500），`How much stock does it have?` → `followup_product_metric`（12 件）；Demo 商品目录中不存在 `1330`，返回目录查无此商品属真实数据差异。

### 7.2 扩展测试线上结果（SKR / Demo，`d7533b05`）

- 83 轮中非 `code=0` 的行：SKR 2 行（`ZH-05 t2` 60.9 s HTTP 502、`ZH-27 t1` `code=50210` NPE）；Demo 1 行（`ZH-27 t1` `code=50210`）。其余 HTTP 200 / code 0。
- 本轮修复点两站验证通过：`退款了几笔`（SKR 3236 ms / Demo 761 ms，`intent=report_sales_adjustments`、`fast_path_id=followup_sales_adjustments`，继承 2026-12-29 期间）、`Why can't you rank them?`（SKR 975 ms / Demo 873 ms，`fast_path_id=customer_coverage_follow_up`）。
- 扩展问法中稳定通过的代表：英文销售链（EN-01）、英文商品身份+库存（EN-04 t1/t2）、模糊 `recently` 先澄清再答 `Yesterday`、销量/收入排行区分、补货工作流（SKR 157 / Demo 554 个需补货，含负库存口径说明）、`预测明天能卖多少件`（门店级 P50/P80/P90 与回测 WAPE）、`昨天退款有多少`、`那昨天刷卡占多少`（SKR）、`本周/上周/本月/今天`、`滞销商品`、SKR `客户账户余额`（21 位客户、3 位正余额合计 AUD 20,687.77）、权限能力清单、写操作引导与提示注入拒绝、复合问句拆分（SKR）。
- 代表性保留问题（未在本轮修复，如实记录）：
  - **格式/表达方式追问**：`把上面的结果做成表格`、`不要报表，用一句话说`、`换成英文说` 在 SKR 仍落到 `query_agent_clarify`（问时间段）；Demo 同类问法亦为澄清；planner 规则 11 未被稳定遵守，需后续基于上一轮答案做确定性改写（不重新查询）。
  - **对象级指标追问**：SKR `What's its price?` 仍为 `entity_action` 通用提示；`5084还有库存吗` 为「没有找到匹配库存」；`它比5084贵多少` 为「暂不支持这种自定义查询」（fail-closed）。
  - **时间追问**：`最近一周销售` → `上周呢` 两站都回到 `query_agent_clarify`（未把「上周」解析为 12-21~12-27）。
  - **数据新鲜度**：`昨天的数据什么时候更新的`、`这些数字准吗` 由 LLM 回答；SKR 出现「每天凌晨 2:00 自动更新」等无系统提示依据的说法，Demo 该轮在分类服务降级时走 `classify_provider_degraded`。需后续补确定性「以回答内数据截至时间为准」口径。
  - **两站语义路由差异**：Demo `那昨天刷卡占多少`、`上周支付方式` 落到 `report_adhoc` 不支持（SKR 由查询代理走 `report_payment_mix`）；Demo 客户欠款被 `unverified_customer_lookup` 拒答（SKR 查询代理可答）；Demo `How many are there?` 被 LLM 答成目录 5,073 个可售商品（上下文指代丢失）；Demo `为什么` 在滞销场景被 LLM 反问澄清而非受控拒答。
  - **路由稳定性与延迟**：同一问法在 SKR/Demo 或不同运行间可能落到 `query_agent`、`report_adhoc`、`fast_intent_router` 或澄清；确定性路径 0.6–2 s，补货 13–19 s，模型/工具链路 4–13 s，个别上游慢响应 30–60 s（SKR `那红酒呢` 60.9 s HTTP 502；Demo 同问为 38.6 s 的 sommelier 推荐，路由不同）。

### 7.3 结论

扩展轮显示：凡进入确定性快路径（商品身份/库存/价格、采购单、报表模板、覆盖口径、权限能力、澄清护栏）的开放式问法都能稳定正确作答；主要缺口在**模型语义路由的稳定性**、**需要基于上一轮答案改写格式或解析对象/时间的追问**，以及**未经系统知识兜底的系统行为类问题**。这些列为下一轮改进项，不属于本轮已修复范围。

## 8. 第三轮：格式改写、对象追问、澄清续答与数据口径（同日）

### 8.1 本轮修复（提交与线上）

- `c5424ddb`（远程 `500e5874`）：新增四条确定性链路并持久化回答 provenance：
  - `answer_rewrite`：识别「把上面的结果做成表格」「不要报表，用一句话说」「换成英文说」等纯格式/语言/长度改写，基于上一轮 `ctx_answer`（`AnswerRewriteSupport`）由 RESPOND 改写，不再重跑报表或追问时段；无上轮答案时返回 `answer_rewrite_unavailable` 并诚实说明。
  - `product_price_follow_up` / `product_stock_follow_up` / `product_price_comparison`（`ProductFollowUpAnswer`）：解析「它 / its / 5084 / 1330」等指代到上一轮 `focus_product_id/name` 或按数字编号/名称查目录，输出含 GST 售价、差额、库存，中英文同链路；对不存在的商品明确「目录中没有找到」，不编造价格/库存。
  - `data_freshness`（`DataFreshnessAnswer`）：按上一轮持久化的 `ctx_data_as_of` 与门店时区（Australia/Melbourne）回答「数据截至 …」；无记录时明确不编造固定自动更新时刻。
  - 澄清后纯期间续答 `period_follow_up`，以及 `PosAssistantGraphService.withDataProvenance` 写入 `ctx_answer/ctx_data_as_of/ctx_data_source/ctx_data_status/ctx_period_from/ctx_period_to/ctx_time_zone`（每次回答前清理过期 `ctx_*`）。
- `80e06fbd`（远程 `49281336`）：补充清理 stale provenance、收紧商品追问边界，并修正对象追问与通用守卫的先后顺序冲突。
- `50e81cc7`（远程 `2b6768bf`）：数据保留类问题（如「销售数据存了多久」）确定走系统知识问答，不再落入 60 秒超时/502。
- `b978425b`（远程 `f7de83e6`）：把 `data_freshness` 与商品价格对比的判定前移到通用比较/不支持守卫之前，使「它比5084贵多少」「What's its price?」「比它便宜吗」等不再被通用守卫抢走。
- `a8813136`（远程 `e69af4e8`）：query-agent 的 CLARIFY 结果保留请求澄清的报表 capability（`outcome.intent()` 带回如 `report_top_product` 的意图），单数排行问法（是哪个/是啥/卖得最多）补 `limit=1`；修复「最近一周营业额 → 最近销量最好的商品（澄清时段）→ 最近7天呢」被续答成 `report_sales` 的错位。
- `45d338c6`（远程 `0f79d363`，当前部署）：排行类追问（「最好卖的是啥」「卖得最多的是哪个」「那销量最好的商品是哪个」「哪个商品卖得最好」）未重复提及时继承上一轮已解析的 `from/to`，`最好卖` 纳入销量排行识别；期间守卫改用已继承 slots 判定，不再把 Demo 的排行追问误判为缺时段。
- 同期另有其它会话的 `0f3b2948`、`1a2b4531`（Chrome 扩展 0.5.10 与网站回答对齐），不属本轮后端改动，但同批构建进了线上。

### 8.2 线上验证（`0f79d363`，SKR 与 Demo，同一 `/api/ai/assistant`）

- 探针：`scenarios-v3.json` 56 场景 / 138 轮，中英混合连续追问（格式改写、代词对象、编号商品、跨店、跨轮澄清、数据新鲜度、数据保留、排行继承、写操作/注入拒绝、权限目录、预测、支付方式等）；原始输出 `out/probe-skr-assistant-1798609348007.json`、`out/probe-demo-assistant-1798609329893.json`，摘要 `out/v3-skr-summary-0f79d363.txt`、`out/v3-demo-summary-0f79d363.txt`。
- 两站 138/138 轮 HTTP 200、`code=0`，无 error；SKR 平均 1816 ms（最大 25.9 s，红酒推荐 `ZH-05 t2`），Demo 平均 1668 ms（最大 20.0 s）。
- 四个方向两站实测：
  - 格式改写：`ZH-16` 两站「把上面的结果做成表格」→`answer_rewrite` 输出 Markdown 表格，「不要报表，用一句话说」→一句改写；`ZH-15 t3`、`V-20 t3`「换成英文说」→英文改写；`V-09 t2` 英文改写后 `t3` 追问新鲜度仍能取到数据截至时间。均不再问时段或重查。
  - 对象级追问：SKR「1330是什么商品」→`product_identity`（售价 A$6.99、库存 12、条码 9300682047500）；「它比5084贵多少」→`product_price_comparison`（#1330 A$6.99 vs #5084 A$4.99，贵 A$2.00，并附两者库存）；「5084还有库存吗」→`product_stock_follow_up`（0 件）；英文 `What's its price?`、`How much stock does it have?` 同链路通过。Demo 目录中不存在 1330/5084，两站均返回明确「目录中没有找到」中英文提示，不编造数据。
  - 期间与澄清续答：`ZH-09` 两站「最近一周的营业额」→`report_sales` 12-24~12-30，「最近销量最好的商品」→`query_agent_clarify` 问时段，「最近7天呢」→`report_top_product` 12-24~12-30；`ZH-28 t2`、`ZH-01 t3`、`ZH-07 t2`、`V-19 t2`、`EN-01 t3` 等排行追问均继承上一轮期间直接出榜；`V-10/11/14` 两站澄清→「最近一周/上个月/那昨天呢/Last 7 days」→对应排行与期间均正确。Demo 标记行由 `e69af4e8` 的 22 降至 16，减少的 6 行即本轮修复的排行/指代追问（`ZH-01 t3/t4`、`ZH-07 t2`、`ZH-28 t2`、`V-19 t2/t3`）。
  - 数据新鲜度：`ZH-17` 两站「昨天的数据什么时候更新的」「这些数字准吗」→`data_freshness`，无持久化记录时明确说明不能确认、不会编造固定自动更新时间；`V-09 t3` SKR/Demo 均给出「数据截至 <门店时区时间>」并列出报表期间与来源。
- 保留项（有意行为或真实数据限制，不是本轮漏修）：
  - `EN-03 t2 How many are there?`（SKR 澄清、Demo 由 LLM 答 554）等依赖指代的泛问；`V-19 t1`「根据最近一周的销量给我一些采购建议」两站 fail-closed（SKR 提示可用营业额问法打开补货建议，Demo `report_adhoc` 提示暂不支持）——采购建议工作流目前按营业额口径设计，未放开销量口径。
  - 销售成本数据不完整时，营业额/利润类回答仍如实给出「毛利暂不可用」；「库存值多少钱」同时给出已知成本小计与未计价商品数量（完整库存金额暂不可用），属数据完整性约束而非编造。
  - Demo 因目录无 1330/5084，其后的代词问法落 `product_reference_clarification`（无对象可指代）或「未找到商品」，属诚实行为；SKR 同场景全部通过。

### 8.3 自动化测试

- 本轮新增/扩展：`AnswerRewriteSupportTest`、`ProductFollowUpAnswerTest`、`DataFreshnessAnswerTest`、`PosAssistantGraphServiceAnswerProvenanceTest`、`GenerateResponseNodeTest`、`ClassifyQueryNodeTest`、`ClassifyQueryNodeQueryAgentTest`（排行追问继承期间）、`QueryAgentServiceTest`（单数问法与澄清 capability）、`ReportAdhocRouterTest`（最好卖）。
- 最终聚焦命令 `mvn -o -Dtest=ClassifyQueryNodeQueryAgentTest,ReportAdhocRouterTest,QueryAgentServiceTest,ClassifyQueryNodeTest,FollowUpSupportTest test`：146 项测试全部通过（ClassifyQueryNodeQueryAgentTest 17、ClassifyQueryNodeTest 58、FollowUpSupportTest 15、QueryAgentServiceTest 28、ReportAdhocRouterTest 28），0 失败 0 错误，`BUILD SUCCESS`。
