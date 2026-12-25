# AI 助手回答语言与语义准确度修复

日期：2026-12-25（截图反馈后的后续修复）

范围：Orithos AI 助手（主 POS 工作台与 Telegram Mini App 共用后端）。本文记录截图
问题的复现、根因、修复、发散测试及未解决的边界。

> 历史记录：文中“聊天不会输出客户联系方式”的边界已被店主当日晚些时候提出的新要求取代。
> 当前客户资料查询与中文优先规则见 [CUSTOMER_DIRECTORY_CHAT.md](CUSTOMER_DIRECTORY_CHAT.md)
> 和 [CUSTOMER_QUESTION_BOUNDARY.md](CUSTOMER_QUESTION_BOUNDARY.md)。

## 1. 结论先行

1. **配置中文仍出现英文**不是截图设置没保存，而是显式语言偏好只进入了 LLM 回答的
   system prompt。确定性报表、错误、帮助、补货/定价/推荐简报、导航占位文案都仍按
   “问题语言”或固定英文模板输出。现已统一遵守 `responseLanguage=zh/en`，且不改写数字。
2. **“列出最近购买的客户手机号和邮箱”的 schema 错误**是前端误判：命中
   `/api/ai/commands/parse` 的写命令预检，后端却把它当结构化修改指令交给模型，模型
   不按 schema 输出后返回技术英文错误。该问题是只读查询，本不应进入写命令解析。
   即使走正确路径，聊天也**不会输出客户手机/邮箱/地址等个人联系方式**，这是既有隐私
   边界；现在会明确说明原因并引导到 Customers 页面，而不是报“其他门店”或 schema error。
3. **“哪个客户喜欢在我们家买商品”**此前被语义分类成 `search_customer`，用字面关键词
   “喜欢在我们家买商品”搜索客户，界面只显示 “Showing customers for …”。该店没有可靠
   的客户-小票关联，销售记录也不能证明“喜欢”；现在确定性说明数据限制，不再冒充商品排行。
4. **“有多少人买这个商品昨天”** 此前答成全店所有商品合计 1468 件。这里有三个叠加缺陷：
   去重购买人数被模型映射成 `report_qty`；数量模板不读取模型放在 `query` 的商品过滤；
   “这个商品”的上下文在澄清轮后容易丢失。现在不会把销量/交易笔数当人数，同时后续单商品
   销量/销售额追问能携带准确 product_id，输出 102 件 / AUD 301.95。
5. **截图中的“昨天哪个商品卖得最好？”本身按件数口径是对的**：SKR 门店 2026-12-24
   的独立 SQL、模板查询和回答均为 PERONI NASTRO AZZURRO BTL330ML，102 件、AUD 301.95，
   全店合计 1468 件。它明确写了“按售出件数”。真正的错误是紧随其后的“有多少人”。若
   用户要按销售额，正确第一是 VEUVE/C NV ICE JACKET 750ML（AUD 629.93）；现已修好
   “卖得最好？按销售额”被拆成两个不相关回答的问题。

复现使用 SKR 门店账号（vendor 55 / outlet 87，`isAdmin=true`），对应截图中同一天的
SKR 数据。TG 账号属于另一个演示门店（vendor 152），数值不同，不能用来判断截图数据对错。

## 2. 根因与修复

### 2.1 回答语言偏好要覆盖所有渲染者

修复前实测：

| 请求 | 响应的错误语言/行为 |
| --- | --- |
| `Today's sales` + `responseLanguage=zh` | `Sales for 2026-12-24 were AUD …` |
| `今天营业额多少？` + `responseLanguage=en` | 仍为中文 |
| `What should I restock?` + `zh` | `Top restock suggestions …`（英文） |
| `Which prices should I review?` + `zh` | `Prices that need review …`（英文） |
| `What can you do?` + `zh` | `I can help with …`（英文） |
| `查询客户` + `en` | `Opened customers.`（中文模板） |

根因：`responseLanguage` 被正确传到 `/api/ai/assistant`，但只被
`GenerateResponseNode.responsePreferencePolicy` 使用（且仅针对 LLM intent）；
`ReportRespondNode`、`ClassifyQueryNode`、补货/定价/推荐简报、`GenerateResponseNode`
的确定性分支都从问题字符串猜语言。

修复：

- 新增请求线程级 `AssistantResponseLanguage`，`PosAssistantGraphService.askSingle`
  绑定并在 `finally` 清理；`zh`/`en` 显式偏好优先于问题文字，`auto` 才跟随问题语言。
- `ReportRespondNode` 的报表、空数据提示、权限/配额/超时错误均使用显式偏好；
  `ClassifyQueryNode` 的范围拒绝、澄清、帮助，`GenerateResponseNode` 的兜底与导航占位，
  `ReplenishmentChatBrief`、`PricingChatBrief`、`SommelierChatBrief`、`GroceryChatBrief`
  全部改读同一偏好。
- 主工作台前端对界面生成的聊天气泡也本地化：客户/商品搜索结果提示、部分失败/超时、
  命令错误及技术性 fallback；设置仍是原 `localStorage` 偏好，不新增存储或翻译服务。
- 这是**模板级本地化，不是机器翻译**，不改变金额、日期、件数、排名或来源披露。

边界：应用按钮/设置弹窗等 chrome 仍有固定 UI 文案；“Answer length”仍是 LLM 自由文本的
风格提示，确定性报表格式固定。本轮未改这两项。

### 2.2 只读问题被误送进写命令解析

`pos-ui/src/lib/assistant-command-routing.ts` 原判断包含
`客户.*(?:电话|邮箱)|customer.*(?:phone|email)`，且只要出现
`修改/更新/change/update` 等词就算写命令。于是
“列出最近购买的客户手机号和邮箱”被送到 `/api/ai/commands/parse`。
`AiCommandParser` 要求模型返回严格的 `{type,confidence,summary,items,changes,excluded}`；
模型输出不符合时返回
`AI command output did not match the allowed schema.`，即截图英文气泡。

修复：

- 预检改为要求**明确的祈使修改形式**：英文以 edit/change/update/set/rename/raise 等开头并
  带修改目标；中文要求“把/将…改成/设为/调整到…”或“修改/更新…的字段为…”；保留
  replenishment 的量化表达。去掉仅凭“客户 + 电话/邮箱”就进入写解析的规则。
- 新增单测覆盖只读联系方式、价格变更历史、哪些商品最近更新过、哪些价格需要更新等
  反例，以及真正的改名/改价/改库存命令正例。
- 只读请求现在走 `/api/ai/assistant` 的安全拒绝。该拒绝原先错误地问其他门店文案，
  现按原因区分：个人联系方式隐私、跨店、SQL、凭据、收银写入等。
- 联系方式请求的确定性答复（中文）：

  > 聊天不会列出或检索客户的手机号、邮箱、地址等个人联系方式。请到 Customers 页面
  > 按权限查看；我可以继续查询不含个人联系方式的销售、库存或商品汇总。

  不输出真实邮箱/手机号，不进入 command parser。

### 2.3 客户购买偏好/排行被答成商品排行

修复前，实测 `我说哪个客户喜欢在我们家买商品?`：

- `intent=search_customer`，`slots.query="喜欢在我们家买商品"`；
- 前端截图为 `Showing customers for “喜欢在我们家买商品”.`；
- 同类“哪些客户买得最多”“哪个客户最常来买”“哪些客户买过 Peroni”会答成商品销量
  或 `report_adhoc`；`昨天客户消费了多少` 会答成全店销量件数。

根因：没有客户分析模板/能力，语义路由只能把客户问句硬映射到 `search_customer`、
`report_qty` 或 `report_top_product_revenue`，用“字面搜索”或“商品排行”填空白。

数据事实（只读 SQL，不输出客户 PII）：

| 指标（SKR，全部已完成销售） | 值 |
| --- | ---: |
| completed sales | 163,147 |
| 关联了 customer_id 的 sales | 267 |
| 覆盖率 | 0.16%（消息按 1 位小数显示 0.2%） |
| 关联到不同 customer_id | 11 |

未关联的小票无法知道购买人；已关联比例过低也不能代表全店。即使全部关联，“喜欢/忠诚”
也不是小票可证明的事实。因此修复选择**如实说不能可靠回答，不编造**，而不是把销量
排行包装成客户偏好：

- 新增 `CustomerQuestionScope`，在调用模型前确定性识别两类：
  `BUYER_HEADCOUNT`（多少人/几位顾客买）与 `CUSTOMER_ANALYTICS`
  （哪些客户买得最多、最常来、喜欢什么、消费排行、新客/老客等）。
- `ClassifyQueryNode` 用 `NativeAiReportQueryService.customerLinkageStats` 返回本店覆盖率；
  答复明确说明实际关联笔数/总销售笔数，并说明销量、交易笔数不是去重人数。
- 不产生 `reportId`/表格，不返回商品排行或字面客户搜索；不泄露任何客户联系方式。
- 澄清轮保留之前的 report `lastIntent`/`lastSlots`（尤其是单个商品焦点），后续产品追问
  仍能连续；另外清掉状态里的临时 `continuity_intent`，避免泄漏到下一轮历史。

### 2.4 单商品追问丢失过滤，销量不等于人数

修复前同一 thread 实测：

1. `昨天哪个商品卖得最好？` → `report_top_product`，PERONI 102 件 / AUD 301.95。
2. `有多少人买这个商品昨天？` → `report_qty`，**全店合计 1468 件**。
3. 之后 `这个商品昨天卖了多少件？` → 仍可能全店 1468，或模型加入“啤酒”类目后得到
   852（全啤酒），而不是 PERONI 的 102。
4. `昨天卖了多少件Peroni？` / 英文同问 → 仍返回全店 1468；
   `这个商品昨天卖了多少钱？` → 被答成“啤酒类销售额排名”，不是该商品本身。

根因是多处契约不一致：

- `ReportTemplateRegistry.sales` 只接收 `category`，不读取 `query`/`product_name`；
  `FillReportSlotsNode` 没有把模型/快路径写入的商品槽统一成模板消费的字段。
- `ReportRespondNode.formatQuantitySeries` 却以 `product_name` 决定是否显示单商品口径，
  所以模型给 `query` 时回答甚至不带商品名。
- 产品排名查询没有“指定商品 id/name”的过滤；单商品收入被当成该类目的 top-1 排名。
- 排名结果返回后没有保存实际获选商品身份；“这个商品”无法指向 PERONI。
- `AssistantQuestionDecomposer` 的填充词清理把“这个”当语气词删除，使
  “这个商品昨天卖了多少件”变成“商品昨天卖了多少件”，破坏了产品指代；
  首问没有上下文时还可能默默退回全店销量。

修复：

- `PosAssistantGraphService.askSingle` 对**只有一行结果的 top product/revenue 报表**
  把该行 `id/name/units_sold` 记入 `focus_product_id/name/units` 槽，由短期记忆保存。
- `AssistantQuestionDecomposer.LEADING_FILLER` 不再把
  “这个商品/这个产品/这个货/这个酒”的“这个”当填充词；其他“这个/那个”填充清理不变。
- 新增 `FollowUpSupport.productReferenceIntent`：确定性识别“这个商品/该商品/它”的
  销量、销售额、库存追问；`productReferenceSlots` 只从上一轮可信结果取 id/name；
  生新 thread 的“这个商品…”无焦点时返回澄清“请说明具体商品”，不回答全店 1468。
- `FillReportSlotsNode.normalizeProductScope` 统一 `query/product_name/product_id/category`：
  具体商品 → 保留 id（有则用 id）或名称过滤，移除模型猜的冲突类目（如“啤酒”）；
  真类目词（啤酒/红酒…）仍保留类别过滤，并在答复里明确写“啤酒”；
  对单商品销售额去掉“排名”话术，改成单商品销售额/件数。
- `ReportTemplateRegistry` 的 `report_qty`、`report_top_product`、
  `report_top_product_revenue` 支持 outlet 内 `product_id` 精确条件或 `p.name ILIKE`；
  `ReportRespondNode` 对指定商品展示带商品名、金额、件数的确定性答复。

最终同 thread 实测：

| 问题 | 结果 |
| --- | --- |
| `有多少人买这个商品昨天？` | 不再给 1468/217/客单价；说明 163,147 笔中仅 267 笔关联客户，不能把 102 件当作人数 |
| `这个商品昨天卖了多少件？` | 同一 thread 接续，`report_qty`，PERONI… 102 件 |
| `这个商品昨天卖了多少钱？` | PERONI… AUD 301.95，售出 102 件，不是类目排行 |
| `那它的销售额呢？` | 同一商品，AUD 301.95 / 102 件 |
| `它还有多少库存？` | `report_stock`，同一商品，有库存答案和 reportId |
| 新 thread 直接问 `这个商品昨天卖了多少件？` | 追问澄清“请先说明具体商品名称”，无全店数量 |
| `昨天卖了多少件Peroni？`、英文同问 | `report_qty`，102 件（含中文/英文偏好验证） |

注意：这里“102 件”是数量，**不是 102 个顾客**。在客户关联补齐前，AI 不应给出唯一购买
人数；后续若要支持按客户/人数分析，需要先有合规且覆盖充分的 customer_id 关联与去重
口径，再单独实现客户报表模板，不能只改提示词。

### 2.5 发散检查后修复的其他错误路由

| 实测问题 | 修复前错误 | 修复后 |
| --- | --- | --- |
| 昨天哪个商品卖得最好？按销售额 | 被拆成两个问题：按件数 top1 + 全店销售汇总 | 保持一个 `report_top_product_revenue`；VEUVE/C NV ICE JACKET 750ML AUD 629.93 |
| 昨天哪个品牌卖得最好？ | 用单品 PERONI 排行冒充品牌排行 | `unsupported_brand_ranking`：目录无可靠品牌字段，不能按品牌排行 |
| 预测明天 / 下周哪个商品卖得最好？ | 当作历史报表，回今天无数据 | `unsupported_forecast`：只查已发生销售，不能预测未来 |
| 昨天哪个商品销量最低 / 卖得最差？ | `report_dead_stock`（期间零销量）或通用 custom | `unsupported_bottom_ranking`：支持 top/滞销，不给“最低销量”伪排行 |
| 哪个商品库存最多？ | 回答全店库存总量 53,740 | `unsupported_max_stock`：不能把全店汇总当单品；库存页排序 |
| 昨天哪家店卖得最好？ | 用本店单品销量排行 | `restricted_request`：只能当前登录门店，禁止跨店比较 |
| 昨天客户消费了多少？ | 返 `report_qty` 全店 1468 件 | 客户分析数据限制，说明不是销量 |
| 哪些客户买了 Peroni / 哪些客户喜欢哪里 / 老客户 / 忠诚度 | 字面客户搜索或商品排行 | 客户分析数据限制，说明小票不能证明偏好且关联不足 |

相关常量集中在 `UnsupportedQuestionScope`、`CustomerQuestionScope`，由
`ClassifyQueryNode` 在语义模型之前短路，因此不依赖模型是否临时猜错。品牌/预测/最低销量/
最大库存/客服等错误输出在修复前探针中真实出现，不是假想用例。

## 3. 最终验证

最终功能提交 `d4134e85dd72882e9170e25e005dcf00db8f11a0`（包含第一轮
`fefc6d37` 及上一轮快照/多轮日期修复）；部署后三个站点的 frontend/backend 均为该 SHA。

| 验证 | 结果 |
| --- | ---: |
| 新增语言/准确度 live 验收（SKR） | **23 / 23 cases，54 / 54 checks PASS** |
| Backend 全量 Maven（302 suites） | **1826 tests，0 failures，0 errors，4 skipped** |
| Telegram AI 合同回归（tgapp，29 场景） | **29 / 29 PASS，107 / 107 checks，0 SKIP** |
| 旧多问句回归（Demo / SKR） | 两店各 **105 / 105**（93 answerable + 12 guards，65 compound，148 parts） |
| 多样化回归（Demo / SKR） | 两店各 **114 / 114 answerable + 7 / 7 guards** |
| 前端 `tsc --noEmit` | PASS |
| 前端相关单元测试（含新命令路由反例） | 7 / 7 PASS；全量共享库串行测试 **563 / 563 PASS** |
| 客户关联只读 SQL | SKR 163,147 完成销售 / 267 关联 / 11 distinct customer；TG 演示店 0 关联 |

说明：`npm run test:unit` 默认并发全量首跑曾为 560/561，唯一失败是既有的
`assistant-operations-preview.test.ts` 对单个 mock 调用耗时 `<40ms` 的计时断言（当时与
后端全量测试并行，实际 174ms）；该文件单独复跑 25/25 通过，改用
`--test-concurrency=1` 串行全量复跑 **563/563 全通过**，与本次改动模块无关。前端
真实浏览器/Telegram 原生 UI 的视觉、麦克风权限、localStorage 交互仍按原测试文档人工项
验收，本轮没有用 API 通过替代它们。

独立证据：

- 修复前截图复现：`.local/ai-test-delivery/probe-language.mjs` 输出基线、
  `.local/ai-test-delivery/probe-output/current-ai-issues-skr.json`、
  `.local/ai-test-delivery/probe-output/current-accuracy-skr-before.json`
- 修复前准确度探针：`.local/ai-test-delivery/probe-accuracy.mjs`
- 修复后语言/准确度验收：`.local/ai-test-delivery/accuracy-run-d413-1/report.json`、
  对应 `.log`（该报告 version 字段确认 d413）
- 修复后发散探针：`.local/ai-test-delivery/probe-output/current-accuracy-skr.json`、
  `.local/ai-test-delivery/probe-accuracy-after-d413.log`
- 最终全量后端：`.local/ai-test-delivery/full-tests-accuracy-2-summary.txt`（1826 tests）
- 最终 105 / 121：`.local/ai-test-delivery/regression105-d413/`、
  `.local/ai-test-delivery/regression121-d413/`
- Telegram AI 最终回归：`.local/ai-test-delivery/final-tg-ai-d413/report.json`
- 前端类型检查/测试：`.local/ai-test-delivery/pos-ui-typecheck-accuracy-4.log`、
  `.local/ai-test-delivery/pos-ui-unit-accuracy-3-serial.log`

## 4. 仍明确不支持的边界（不会编造数值）

- **客户级排行/偏好/忠诚度/去重人数**：受 customer_id 关联不足限制；本轮只修正确性，
  未扩大个人数据采集，也未让 LLM 搜索/打印联系方式。需产品/数据单独确认授权与客户归属。
- **员工销售排行、供应商供货排行、商品毛利排行**：仍会返回受控的“不支持该自定义报表/
  暂无该模板”一类答复（不编造数字，也不冒充其他排行）；未新增这些指标体系。
- **总客户数、新客数**：仍可能转 Customers 页面；没有无依据吐出数字。若要精确统计需定义
  active/deleted/created_at 等口径，不能把销售笔数当客户数。
- **未来预测**：不把历史/今天销量伪装成预测；真正的需求预测需走专门预测页并披露模型。
- **“酒”泛词**：例如“销量最高的酒”会把啤酒等酒类都纳入，这是品类词口径而非单品错误；
  要仅葡萄酒可问“销量最高的葡萄酒/红酒”。模板的品类词典仍按既有配置，不将模糊词硬猜。
- `Answer length` 确定性报表格式、UI chrome 本地化、真实客户端视觉/麦克风/持久化仍是
  单独的产品/UI 验收项。

## 5. 复跑命令

```powershell
# 新的语言+准确度 live 验收（只读，SKR）
node scripts/ai-eval/evaluate-assistant-accuracy-language.mjs `
  --env-file=C:/path/to/orithopos-master/.env `
  --output-dir=C:/path/to/local-evidence/accuracy-run

# 原多问句两店回归
node scripts/ai-eval/evaluate-assistant-multi-question.mjs --stores=demo,skr `
  --env-file=C:/path/to/orithopos-master/.env --output-dir=C:/path/to/local-evidence/regression105

# 原多样化回归两店
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --stores=demo,skr `
  --env-file=C:/path/to/orithopos-master/.env --output-dir=C:/path/to/local-evidence/regression121

# 后端全量（pos-api 目录）
mvn test
```
