# 门店助手、语音与历史：设计与实现

更新日期：2026-12-29；代码基线见[基线](../../../baseline.md)。负责人待指定。

## 系统知识与未知问题兜底（2026-12-29）

原来 `qa`/`unknown` 不进入只读 QueryAgent，`unknown` 在快速分类器下直接返回通用降级文案，任何 provider 异常也都复用“请打开对应的商品、库存、报表或采购页面继续操作”，把“模型不可用”误报成“问题超出范围”。现在拆开三条路径：

- **系统知识直答**：`SystemKnowledge` 登记可回答的主题与源码依据。当前只有 `data_policy_sales_history`（销售数据保留与历史覆盖）。确定性 `DirectAnswerService` 与 `QueryAgentService` 都先查 `SystemKnowledge.answer(question)`，因此保留问题不依赖 provider 或 `AI_QUERY_AGENT_ENABLED`；QueryAgent 的 planner 也能按主题 id 选择 `decision=answer`，但答案文本由系统生成，模型不能写答案或数字。答案引用 `ShopfrontAiSyncService` 的 `INITIAL_SALES_DAYS=90`、`HISTORY_CHUNK_DAYS=90`、`HISTORY_TARGET_START=2010-01-01`（历史回填目标，不代表每个门店当前已覆盖到该日期）以及 `InventoryDailySnapshotService.RETENTION_DAYS=400`（仅每日库存快照），并说明 `sales90d` 是首次同步/就绪覆盖，不是销售数据 90 天过期删除策略。
- **qa/unknown 先经 QueryAgent**：`shouldConsultQueryAgent` 纳入 `qa` 与 `unknown`；planner 返回 `ANSWER` 时直接给出知识答案（`fast_path_id=query_agent_answer`）。planner 对这类问题须优先返回 `not_applicable`，且 `UNAVAILABLE` 不再作为 `qa`/`unknown` 的可见答案：快速路由的 `qa`/`unknown` 回落到既有分类结果与响应模型（带工具）路径，报表/分析类 intent 仍保留 fail-closed 的 planner 提示。
- **诚实的降级文案**：`unknown` 经快速路由后不再直接进入确定性兜底，而是进入响应模型；模型调用异常时由 `providerUnavailableFallback` 明确说明回复服务暂时不可用且未用猜测数据替代。非未知 intent 的确定性兜底也改为说明无法根据已核对数据回答并请求指标/时间/商品，不再冒充范围不足或导航提示。写操作、客户查询等确定性守卫未放宽。

## AI-only 导航与只读报表（2026-12-27）

AI-only 的边界是“只读”，不是“只能看侧边栏列出的页面”。客户端在 [workspace-route-policy.ts](../../../../../pos-ui/src/lib/workspace-route-policy.ts) 维护单一白名单：既有 AI Today、助手、库存/定价建议、连接和设置入口之外，放行 `/reports/ai` 及其只读 AI 报表详情。`/reports/sales`、商品、收银、采购等其他 POS 工作区仍被拦截；API 写保护和权限仍是最终权威，前端白名单只决定导航和显示。

`AppShell` 不再把不在白名单的 AI-only 页面静默重定向到 `/ai`；它在原 URL 上用 [AiOnlyRouteGate.tsx](../../../../../pos-ui/src/components/AiOnlyRouteGate.tsx) 说明该页面需要 Orithos POS、尚未更改任何内容。管理员看到 Review store mode 入口，非管理员看到联系管理员的提示。侧边栏使用同一策略过滤，避免展示点击后才被拦截的入口。完整只读 AI 报表（含助手 “View full report” 链接）可直接打开，URL 和查询参数保留。

需要切换模式时，gate 把当前 pathname+search 作为经 `normalizeAuthReturnPath` 校验的同源 `next` 带到 store-mode；store-mode 与 activate-pos 逐步保留该值。activate-pos 只在用户明确执行切换且成功后返回该路径，没有 next 时仍回 `/dashboard`。从 AI-only preview 切回 POS 模式时也回到该路径，未提供时仍重载 store-mode。不会因为点一个链接而自动切换模式；取消或撤销不会使用 POS 返回路径。`normalizeAuthReturnPath` 继续拒绝外站、协议相对和认证页地址。

## 业务与数据流

身份与门店上下文 → 确定性路由（命中则跳过模型）/未命中规则时 Graph 分类 → 填充业务日期或商品槽位 → Orithos 固定报表模板/只读目录查询 → 回答与卡片。销售额、毛利和客单价复用 `ReportQueryService.nativeOverview`，不让模型计算业务金额。语音先经 Gateway 转写，之后进入文本链路。会话记忆与历史列表/详情按用户和租户过滤。

## 接口与边界

入口：门店 Orithos AI 面板；POST /api/ai/assistant、POST /api/ai/transcribe、GET /api/ai/threads。

无商品标识先澄清，未知商品与零库存区分；相对日期按门店时区解释。AI 关闭、provider 超时、429 和数据不可用要明确降级。模型不决定租户、SQL、数据源或任意 API 路径。历史/用量元数据持久化不属于业务账本写入。

模型、prompt/config 和线上开关未由本次盘点确认。每轮变更记录版本，不将当前源码默认值回填到旧测试。统一配额、降级和数据契约见[AI 架构](../architecture.md)。

销售指标以 Orithos 权威报表为准。客单价按已完成销售额除以销售笔数；零笔销售返回无销售记录，交易数或平均值缺失时标为数据不完整，不得填零。

## 答案来源与日期说明

对结构化销售和库存查询，助手优先展示 API 返回的 `dataSource`、报表期间、时区、数据状态和 `dataAsOf`；`deterministic` / `llm` 只说明查询路由，不作为数据来源。销售报表另外展示用户请求范围、实际返回行日期范围及最新返回销售日。历史详情接口持久化并恢复相同元数据。不得把请求结束日或系统当前时间伪装成最新数据日期。

昨日销售高频路由须同时覆盖中英文口语顺序变体；仅能识别出明确“昨日 + 销售指标”的问法时走固定销售报表模板。商品拆分、同比等额外维度仍交由后续分类/澄清，不能被短路成单日总额回答；伪造路径提示必须拒绝导航。

来源字段缺失时不猜测或从问题文本生成来源。销售行日期取自实际返回表格行，并校验日历日期；接口期间与用户请求范围分开显示。实现与本地证据见[provenance session](../../../../test-sessions/2026-11-04-ai-answer-provenance.md)及[本轮回归](../../../../test-sessions/2026-11-13-ai-assistant-readiness-followup.md)；线上两店验收另行登记。

## 代码与原设计

- [PosAssistantGraphConfig.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/config/PosAssistantGraphConfig.java)
- [ClassifyQueryNode.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/node/ClassifyQueryNode.java)
- [PosAssistantGraphService.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/PosAssistantGraphService.java)
- [AiTranscriptionService.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/AiTranscriptionService.java)
- [AiChatHistoryMapper.java](../../../../../pos-api/src/main/java/com/orithos/modules/ai/chat/AiChatHistoryMapper.java)

## 异常与兼容

遵守现有响应契约和 Orithos 租户/门店权限；缺数据、源过期、源不可用分别说明。恢复或重试不能跨店兜底、重复提交或把未知改为零。发布前核对具体改动的 source/runtime SHA；本文不授予业务写入权限。
