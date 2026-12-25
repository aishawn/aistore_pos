# Telegram Mini App AI：测试扩充、实测与修复

依据：`docs/Orithos+POS+·+Telegram+小程序+测试交付说明文档.pdf`（2026-12-25），
重点参考 §5.4 AI-01–AI-26、§4 S-06、§6 数据状态说明和 §7.2 AI 端点。

这份记录把原交付文档的 AI 验收点扩成两类证据：

1. **可重复执行的接口合同测试**：新增 29 个场景、107 个断言，覆盖登录后首页数据、
   日报、AI 问答、多轮上下文、历史恢复、报告快照、能力卡、语音转写和错误边界。
2. **人工/Telegram 内专用检查**：对仍必须由真实 Telegram 客户端或前端交互确认的
   项单独列出，不用接口结果冒充 UI 已验收。

## 1. 新增的自动测试入口

`scripts/ai-eval/evaluate-telegram-mini-app-ai.mjs`

- 目标默认 `https://tgapp.orithos.com.au`，可传 `--base=`。
- 凭据只从 `ORITHOS_TG_USERNAME` / `ORITHOS_TG_PASSWORD`（或 `--env-file`）读取；
  脚本、报告和日志均不写入密码、Bearer token 或 Cookie。
- 业务请求全部只读；`POST /api/ai/assistant` 是正常问答。仅两个语音用例会上传
  仓库自带的合成 WAV（中文、英文），并验证空文件和错误 MIME 的受控错误。
- 输出 `report.json`：每个 id 的 checks、耗时、目标、运行时 SHA 和汇总。
- 任何断言失败退出码非 0；语音 provider 配额耗尽属于 SKIP，不算通过，也不冒充失败。

```powershell
# 在本地忽略的 --env-file 或当前进程环境中设置变量，不要把密码提交到仓库
$env:ORITHOS_TG_BASE_URL = "https://tgapp.orithos.com.au"
$env:ORITHOS_TG_USERNAME = "<tg test account>"
$env:ORITHOS_TG_PASSWORD = "<password>"
node scripts/ai-eval/evaluate-telegram-mini-app-ai.mjs `
  --output-dir=.local/ai-telegram-ai/run
```

## 2. 测试用例清单（29 个自动场景）

| 新用例 ID | 原文档对应 | 扩充的验证 |
| --- | --- | --- |
| TG-AI-AUTH-01 | AI-03/15、ERR | 未登录访问 config、threads、POST assistant 均返回 40100；不得到数据或执行问答 |
| TG-AI-CFG-01 | AI-02/21/22 | 客户端配置契约：enabled、assistantAvailable、transcription/label/invoice 能力、触发词、ASR 模型元数据 |
| TG-AI-METRICS-01 | AI-02/17 | `/metrics?hours=24` 结构、请求数=allowed+rejected、P50≤P95、各 byPath 合计一致 |
| TG-AI-BRIEF-01 | AI-02/12 | Daily brief 的 id、businessDate、Melbourne 时区、dataAsOf、dataQuality、modelStatus、双语摘要 |
| TG-AI-BRIEF-02 | AI-12/13 | 逐卡检查唯一 id、type/priority/productId、双语标题摘要、evidence、requiresReview、只读 detailsHref |
| TG-AI-THREADS-INITIAL | AI-15 | 历史列表是数组，id/sessionKey/title/createdAt/updatedAt 齐全 |
| TG-AI-REPLENISH-01 | AI-10/24 | 补货简报来源/范围/期间、库存覆盖、items/actionable/gap 计数互洽、top 3 排序/类型/数量字段 |
| TG-AI-OPPS-01 | AI-10/24 | 机会简报的销售额/交易数匹配 native ledger；嵌套 replenishment 与补货端点一致 |
| TG-AI-ASSIST-03 | AI-03 | 严格使用 TG payload（surface、responseLanguage、responseLength）；确定性报表、会话 id、期间、时区、表结构、writeRequests=[]、非空 reportId |
| TG-AI-ASSIST-03-NATIVE | AI-03/25 | Today’s sales 的 grossSales/grossProfit/transactions 与 native overview 同值 |
| TG-AI-19 | AI-19 | 中文问题、auto 设置返回中文（不泄漏英文模板），数值与英文答复一致 |
| TG-AI-PREF-18 | AI-17/18 | responseLanguage 三种值和 responseLength 三种值均有代表组合，可提交并返回带快照的真实报表 |
| TG-AI-VALID-01 | AI-18/20 | 空问题、4001 字、非法语言、非法长度、33 字 surface、129 字 threadId 均为 400 + 40001，无 500 |
| TG-AI-CONT-04 | AI-04 | 今天销售 → “What about yesterday?” → “And the average ticket?” 连续使用同一 threadId；第三问仍为昨天，走 followup_metric，三份快照 id 不同且与 ledger 同值 |
| TG-AI-HIST-15 | AI-15 | 新会话出现在 `/api/ai/threads`，含标题和创建/更新时间 |
| TG-AI-HIST-16 | AI-16 | 按数字 id 取详情：6 条 user/assistant 交替消息、intent/期间、reportId、table 行全部恢复，用户原文保留 |
| TG-AI-HIST-16-SESSION | AI-16 | 按 `sessionKey` 取详情与数字 id 返回同一线程（兼容旧会话键） |
| TG-AI-SNAPSHOT-25 | AI-25 | `/api/ai/reports/{id}` 可取回 reportId 对应快照；表内容与实时答复 deep-equal；slots/createdAt 可用 |
| TG-AI-ERR-01 | AI-20 | 不存在的 report 返回业务码 40401、不存在的 thread 返回 40410、无意义输入返回安全 unknown 文案、无未捕获异常 |
| TG-AI-CAP-RESTOCK | AI-10 | “What should I restock?” 确定性 navigate → `/stock/replenishment`，replenishment 卡片、items、CTA label/route 一致、无写请求 |
| TG-AI-CAP-PRICES | AI-10 | “Which prices should I review?” pricing 卡片、建议条目、price-suggestions CTA |
| TG-AI-CAP-WINE | AI-10/24 | “Recommend a red wine under $30” sommelier 卡片，条目在预算内且有库存，/recommend CTA |
| TG-AI-CAP-WEEK | AI-10 | “Show me this week’s sales performance” 为本周一至今天的 report_sales；数值同时匹配 native ledger 和机会简报 |
| TG-AI-HIST-CARDS | AI-10/16 | 从历史重新打开补货会话仍恢复卡片、CTA 和文本（不是只剩纯文字） |
| TG-AI-VOICE-ZH-22 | AI-22 | 中文 WAV → `/api/ai/transcribe` 返回中文“今天的销售额是多少？” |
| TG-AI-VOICE-EN-22 | AI-22 | 英文 WAV → 返回英文“What were today's sales?” |
| TG-AI-VOICE-BAD-23 | AI-23 | 空文件 → 40010 Audio file is required；非音频 → 40013 Unsupported audio format；正常文字输入不受影响 |
| TG-AI-NEWCHAT-06 | AI-06 | 用新 threadId 问无期间的 “And the average ticket?” 不带入上一会话的昨天日期 |
| TG-AI-METRICS-02 | AI-17 | 跑完一整轮问答后 24h metrics 请求数增加，拒绝数/允许数仍加总一致 |

### 还必须人工/Telegram 内确认的 UI 项

这些项目前没有用接口结果冒充通过，建议保留为发布前人工检查：

- AI-01 首屏问候、4 张能力卡视觉、New chat/History/Settings 工具栏。
- AI-05 快捷问题点击、AI-07 Enter/Shift+Enter、AI-08 空输入禁用、AI-09 busyRef 拦截并发。
- AI-11 CTA/内联跳转的实际只读页面、AI-13 详情 sheet 的视觉字段、AI-14 Retry 恢复。
- AI-17 Settings 当前项 ✓/高亮、localStorage 持久化；AI-21 关闭 AI 后输入/快捷问题实际禁用。
- AI-22/23 麦克风权限、拒绝提示、TG 原生权限交互；自动测试只验证了服务器转写与受控错误。
- AI-01/02 的 Telegram 主题、安全区、返回手势，以及文档 §9 的真实 Telegram 客户端最终验收。

其中 AI-17/18 的跨语言显式偏好见下面“未修复观察项”；不能把这些人工项写成“已自动通过”。

## 3. 实测发现与修复

功能/测量运行时：`d94d9f353d7925d2d345544a40ee5690139d1bb7`。
通过 `tgapp.orithos.com.au/api/public/version`、Demo、SKR 三处确认 backend/frontend
均为该 SHA。

测试工具和本记录随后提交为 `247afa5ead484d72db81115f758b7c3dec1a8463`；
在该最终 docs/test tip 上又把下面 29 条 TG AI 合同用例干净复跑为 **29/29、107/107**。
功能代码仍是 `d94d9f35`，最终报告以这次复跑为准。

### 缺陷 A：reportId 一直为 null，报告详情与历史表格无法恢复

**现象/证据（修复前）**

- TG 账号调用 `Today's sales` 返回了表格，但 `reportId: null`。
- 同账号 `ai_report_snapshot` 表有 **21,073 行**，其中只有 **3,662 行有 id**，
  **17,411 行的 id 和 created_at 为 NULL**，且该表没有任何索引/主键。
- `AiChatHistoryService.getThread` 只有在 `reportId != null` 时才查询快照并补
  `table`；因此历史详情里 assistant 消息只有文本，表格/报告详情不可恢复（AI-25、AI-16 的
  “存在 reportId 时/历史表格恢复”不成立）。

**根因**

`AiReportSchemaMigrator.ensureSnapshotTable` 只执行 `CREATE TABLE IF NOT EXISTS`。
线上已存在的 `ai_report_snapshot` 表缺少 identity/default/primary key/created_at default；
`CREATE IF NOT EXISTS` 不会修复既有列。`AiReportSnapshotMapper.insert` 未显式插入 id /
created_at，于是每次 INSERT 落成 NULL id；MyBatis 不能从该行取得生成键，service 返回 null。
这不是 TG 前端单独的问题，POS 的 assistant 响应也受影响。

**修复**

- `AiReportSchemaMigrator` 在幂等事务 + advisory lock 中就地修复旧表：
  创建/绑定 `ai_report_snapshot_id_seq`，以现有 MAX(id) 续号，回填 NULL id；
  id 设为 NOT NULL + DEFAULT + PRIMARY KEY；created_at 回填后设 DEFAULT/NOT NULL；
  不删除旧快照。`AiReportSnapshotMapper` 显式声明 `keyColumn = "id"`。
- 线上修复后核对：**21,074 行全部有唯一非空 id/created_at，id 范围 1–21074，PK 存在，
  0 个 NULL**。此前 NULL created_at 的行使用迁移时刻回填；之前已有 id 的行原 id 保留。
- 新请求开始返回数字 reportId（实测 21082 等）；`GET /api/ai/reports/{id}` 返回
  intent/question/table/slots/createdAt，`table` 与实时答复 deep-equal；历史详情恢复
  reportId 和 table 行；补货卡片的 cards 也从历史恢复。

### 缺陷 B：连续追问切换指标时，丢失上一轮已解析的日期

**复现（修复前）**

同一 threadId：

1. `Today's sales` → `2026-12-25`，正确。
2. `What about yesterday?` → `2026-12-24`，正确。
3. `And the average ticket?` → 错回 `2026-12-25`，且 source=llm/llmFallback=true。

**根因**

`FollowUpSupport` 只识别纯时间追问、排名数量追问和带商品的销售追问。只切换指标的短句
（“And the average ticket?”/“那客单价呢”）既没有日期也没有被认定为 follow-up；
classifier 给了 report_aov，但 FillReportSlots 未继承上一轮已解析的日期，默认回今天。

**修复**

- `FollowUpSupport` 新增纯指标追问识别（AOV/销售额/毛利/销量等，中英文），只继承上一轮
  的 `from/to/days`，不把排名的 category/query/limit 污染到新报表。
- `ClassifyQueryNode` 在调用模型前直接路由为对应 report_intent，fastPathId=`followup_metric`。
- `mergeFollowUpSlots` 对无日期的指标追问使用上一轮已解析日期覆盖模型可能编造的日期。

**修复后**

三步仍同一 threadId：今天销售 → 昨天销售 → 昨天客单价。
第三问 `intent=report_aov`、`from=to=2026-12-24`、`fastPathId=followup_metric`、
`source=deterministic`、`llmFallback=false`、reportId 非空；AUD 56.85 / 148 笔与 native
overview 一致。历史中三份报表都保留正确期间、reportId 和一行 table。

### 后续已修复：确定性答案也执行显式回答语言（2026-12-25 晚）

原文档 AI-18 要求请求携带 `responseLanguage/responseLength`，AI-19 要求中文问题在
Auto/中文下答中文；本轮接口合同全部满足。后续截图复验又发现：

- 英文问题 `Today's sales` + `responseLanguage=zh` 仍返回英文；
- 中文问题 `今天营业额多少？` + `responseLanguage=en` 仍返回中文；
- 原因是偏好只进入 LLM response policy，`ReportRespondNode`/向导简报等确定性文本按
  问题语言选择模板。客户端的“Always reply…”提示因此对确定性报表不完全成立。

这不是 PDF 的最低通过条件，但设置页明确承诺“Always reply…/始终使用简体中文回答”，
所以已作为后续缺陷修复：显式 `zh/en` 现在覆盖确定性报表、错误、补货/定价/推荐简报、
快速帮助、导航占位文案，中文问题 + `en` 也返回英文；不引入机器翻译，因此不改变数字或口径。
修复由 `fefc6d37` 与 `d4134e85` 提交，最终线上验收见
[AI 回答语言与语义准确度修复](AI_ACCURACY_AND_LANGUAGE_FIX.md)。

`Answer length` 对确定性报表仍是固定格式（该偏好只调节 LLM 自由文本）；localStorage
持久化属于 UI/人工检查。本轮未声称改变这两项。

## 4. 最终验证结果

| 检查 | 结果 |
| --- | ---: |
| TG Mini App AI 自动合同测试 | **29 / 29 cases PASS，107 / 107 checks PASS，0 SKIP** |
| Backend 全量 Maven | **1798 tests / 299 suites，0 failures，0 errors，4 skipped** |
| Demo / SKR 旧多问句回归（105 条/店） | **105 / 105 各店**；93 answerable + 12 guards，148 parts |
| Demo / SKR 121 条多样化回归 | **114/114 answerable + 7/7 guards 各店** |
| 旧多问句独立 SQL | **92 / 92**（46/店） |
| TG 两个音色夹具转写 | 中文：“今天的销售额是多少？”；英文：“What were today's sales?” |
| TG runtime identity | tgapp / Demo / SKR 均 frontend+backend `d94d9f353d7925d2d345544a40ee5690139d1bb7` |

后端新增单测覆盖指标追问识别、日期继承、模型日期覆盖和 classifier 无 LLM 直连；
旧多问句单测、路由、模板和 FillReportSlots 全部继续通过。

证据（ignored local）：

- TG AI 自动报告：`.local/ai-test-delivery/final-tg-ai-247a/report.json`、同名运行日志
- TG 修复前探针：`.local/ai-test-delivery/probe-output/explore.json`（连续性、reportId=null、语言缺口）
- TG 修复后探针：`.local/ai-test-delivery/postcheck.log`（report 21076、3 轮历史、AOV 日期）
- DB 修复前/后检查脚本：`.local/ai-test-delivery/check-snapshot-*.py`；迁移 dry-run：`dryrun-repair.py`
- backend 全量：`.local/ai-test-delivery/full-tests-1-summary.txt`
- 105/121 回归：`.local/ai-test-delivery/regression105-d94/`、`regression121-d94/`
- 旧 SQL：`.local/ai-test-delivery/regression105-d94-reconciliation.json`

## 5. 复跑清单

1. 上述 TG AI 自动脚本，参数指向当前 tgapp；确认 runtime SHA 与 source 一致。
2. `mvn test`（pos-api worktree）。
3. `evaluate-assistant-multi-question.mjs --suite=all` + SQL reconciliation。
4. `evaluate-assistant-question-diversity.mjs`。
5. 在真实 Telegram（iOS/Android/Desktop）按本文“人工项”验收 AI-01/05/06/07/08/09/11/13/14/17/18/21/22/23 与原生能力。
