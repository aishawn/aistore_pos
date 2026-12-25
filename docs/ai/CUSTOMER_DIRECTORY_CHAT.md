# 客户资料聊天查询（Customer directory in chat）

日期：2026-12-25  
适用：主 POS 工作台与 Telegram Mini App 共用的 AI 助手后端。

## 目标与结论

店主明确要求：

1. 用户用中文提问，就必须用中文回答，不能因为浏览器里旧的默认英文偏好而输出英文。
2. 数据库里已有的客户信息应尽量支持查询，包括手机号、邮箱、地址和其他联系方式。

实现采用**带权限、只读、租户隔离的确定性客户目录**：解析用户问题为受控查询，
由后端执行参数化 SQL，再按问题语言生成答案（通常为 Markdown 表格或字段清单）。
该路径在生成目录答复的当前回合不调用分类模型、查询规划器或报表生成模型，也不会把
查出的联系方式用于该回合的模型生成。现有会话机制会把答复保存为聊天历史；后续轮次
如果调用模型，历史中的截断片段可能随现有会话上下文进入模型请求（本次没有改变会话
记忆机制）。

## 回答语言

- 前端默认偏好从固定 `en` 改为 `auto`；旧的未版本化自动偏好不再被迁移成英文。
- 后端 `AssistantResponseLanguage.isChinese(preference, question)` 现在优先看问题本身：
  **问题包含中文 → 中文回答**，即使保存的偏好是 `en`。英文问题仍可按 `en` 偏好回答英文；
  `zh` 偏好仍会强制中文。
- 普通生成节点也会把中文问题的有效语言改为 `zh`；各确定性报表、导航占位、客户目录
  同样遵守这一优先级。设置面板对 English 的说明已改为“非中文问题用英文回答”。

## 调用位置

`ClassifyQueryNode.apply` 在身份/门店范围校验之后、`AssistantFastPathRouter` 的受限请求
检查、语义分类器、Query Agent 和产品/客户分析限制之前调用
`CustomerDirectoryService.tryAnswer(question, AssistantTenantContext.get())`。
该服务只在解析成功时返回结果：

- 意图/快速路径：`customer_directory`；计数专用为 `customer_directory_count`；
  `source=deterministic`、`llmFallback=false`、无 UI 路由。
- 没有权限：`customer_directory_no_permission`，不查数据库、不返回任何联系方式。
- 未绑定门店：`customer_directory_no_outlet`。
- 数据库异常：`customer_directory_unavailable`，仅中文/英文的稍后重试说明。
- 写操作（例如“修改客户张三的手机号”）不会被目录接管，仍走原有引导式写流程。

旧的“聊天不会列出客户手机号、邮箱、地址”的拒绝逻辑已从 `AssistantFastPathRouter`、
`ClassifyQueryNode` 中移除；回答语言/客户问题边界说明见
[CUSTOMER_QUESTION_BOUNDARY.md](CUSTOMER_QUESTION_BOUNDARY.md)。

## 支持的问题

### 列客户与联系方式

- “列出最近购买的客户手机号和邮箱”
- “哪些客户有邮箱？”
- “哪些客户没有手机号？”
- “列出所有客户的手机号和邮箱”
- “查询客户邮箱”
- “有哪些客户有联系方式？”
- “客户总数是多少？” / “有多少客户有邮箱？”

“最近购买”未指定天数时，按最近购买日期倒序列出**全部历史**中有已完成购买记录的
已关联客户（不虚构 30 天限制）；显式说“最近 30 天/近 7 天/上个月”等才应用时间窗口。
这样当前数据库里 2026-11-09 购买过的、确有联系方式的老客户也会出现在“最近购买客户”
列表中，而不是被任意截断。

### 按客户查询字段

- “张三的手机号和地址是多少？”
- “帮我查一下客户 Alex 的邮箱”
- “What is Alex's phone number?”
- “张三的购买次数、总消费和最近购买时间”
- “查询张三的完整资料”

可用姓名、客户编号、公司、手机号、邮箱（含 `customer_email` 多邮箱表）做模糊搜索。
搜索值通过绑定参数传入，`%`、`_`、`!` 会被转义；不会拼接用户输入到 SQL。

### 购买排行（只基于已关联客户账户的销售）

- “最近购买最多的用户的手机号”（默认最近 30 天，按完成购买笔数降序）
- “哪些客户买得最多？”
- “上个月消费最高的前 5 位客户”
- “top 10 customers by spend this month”

支持按购买笔数或销售额排序；可用“最近/近 N 天/周/个月/年、今天、昨天、本月、上个月、
今年、去年、all time”等时间表达。销售额统计只计已完成、未退款（非负、无
`refund_reason`、无 `linked_sale_id`）的销售。答案会明确写出：

- 统计范围；
- 仅基于已关联客户账户的销售，未关联交易无法归属；
- 全店已完成销售数、其中关联客户账户的销售数和客户数（来自实时聚合）。

这与“客户去重人数/客户喜好”不同：后者仍受匿名销售和关联覆盖率不足限制，不会被
目录查询冒充为可可靠回答的分析。

## 可查询的数据库字段

以下全部来自 `customer`、`customer_email`、`contact`（账单/送货地址、网站、Twitter、
Facebook）、`customer_group`、`price_list` 及已关联的 `sale` 聚合，均为只读：

| 类别 | 字段 |
|---|---|
| 基本资料 | 姓名、名、姓、客户编号、公司、ABN/商业编号、生日、性别 |
| 联系方式 | 手机/电话（`mobile` 与 `phone` 去重合并）、全部邮箱（主邮箱 + `customer_email`）、账单地址、送货地址、传真、网站、Twitter/X、Facebook |
| 分组与价格 | 客户分组名称、价目表名称 |
| 会员与账户 | 是否启用积分、积分率、积分、信用额度、当前欠款、是否覆盖分组设置、是否停用促销、是否要求订单参考 |
| 营销与备注 | 是否允许营销邮件、发票留言、内部备注、创建时间、更新时间 |
| 购买摘要 | 已完成购买笔数、销售额（不含退款）、最近购买日期 |

没有的列不会被编造。例如数据库没有微信号字段，就不会返回微信号；未登记的值在表格
显示“未登记”，在完整资料清单里省略。地址合并显示账单/送货；值缺失不会伪装成空字符串。

## 权限、隔离与边界

- `CustomerDirectoryService` 要求 `TenantContext.canViewCustomers()`：实时角色权限包含
  `perm:customers.view`，或 `ROLE_ADMIN`。普通店员默认有此权限；被收回权限的账号立即
  失败关闭，不查库、不返回联系方式。
- SQL 同时限定 `customer.outlet_id = 当前登录门店` 且该门店属于当前
  `vendorId`；默认只返回未软删除客户。集团/其他门店不可见。
- 每次最多返回 50 行（完整资料列表默认 10 行、排行默认 10 行）；超过时明确写
  “共 X 位，以下显示前 N 位”。可用“前 N 位/前 N 名/top N”调整（上限 50）。
- 目录只做查询，不创建、不修改、不合并、不删除客户；写问题仍走引导式确认。
- 目录答复的当前回合不调用模型来生成，也不把查询结果传给模型；日志只记录 mode、返回
  行数、总数、语言，不记录客户值。答复会按现有 AI 会话/聊天历史机制保存（访问它需要
  原账号会话）；后续模型轮次的会话历史可能包含该答复的截断片段。若要求联系方式完全
  不进入任何后续模型上下文，需要另行对会话历史做隔离/脱敏，不能把本回合确定性生成
  等同于“历史永远不进模型”。
- 若数据库里没有某字段值，结果只会如实显示“未登记”，不会改用其他客户的数据或编造。

## 截至 2026-12-25 的线上数据覆盖

只读聚合校验（SKR，outlet 87，未删除客户）：

- 客户 21 位，其中 3 位有手机/电话，1 位有邮箱，0 位有地址或账单/送货地址字段；
- 已关联客户账户的已完成销售来自 11 位客户；全店约 16.3 万笔已完成销售中只有
  267 笔带 `customer_id`。

因此“最近购买客户的手机号和邮箱”会列出 11 位已关联客户，并在其中有登记的联系方式
上返回真实值，其余显示“未登记”。“最近购买最多的用户手机号”同样只对已关联销售排序，
并明确说明覆盖率；不会把关联不足包装成全店完整客户排行。

## 验证

本地针对性检查：

```powershell
mvn -f pos-api/pom.xml -q "-Dtest=CustomerDirectoryQuestionParserTest,CustomerDirectoryServiceTest,ClassifyQueryNodeTest,ClassifyQueryNodeQueryAgentTest,AssistantFastPathRouterTest,AssistantResponseLanguageTest,ReportRespondNodeTest,CustomerQuestionScopeTest" test
npm --prefix pos-ui run typecheck
```

只读实时 SQL 探测已用真实 `.env` 的 `POSTGRESQL_URL` 验证过 recent、top（笔数/金额）、
has/missing 邮箱/手机号、指定客户完整资料、总数、关联覆盖率；输出仅打印模式/行数/耗时，
不打印客户字段。该临时测试不提交，不把一次性探测当作持续测试。

部署后的线上验收由
`scripts/ai-eval/evaluate-assistant-accuracy-language.mjs` 的
`ACC-CUSTOMER-DIR-01` / `ACC-CUSTOMER-DIR-02`、`ACC-LANG-03/04` 与更新后的
`ACC-CUSTOMER-02/04` 覆盖；验收报告不会写入实际手机号/邮箱值。

### 本次线上验证结果（2026-12-25）

- 源码/部署提交：`0b4401ae411255dd7836676b97d339b82c81af3b`。Dokploy 完成后 SKR
  的 `frontend.commit` 与 `backend.commit` 均等于该 SHA（`builtAt=2026-12-25T13:57:35Z`）。
- `evaluate-assistant-accuracy-language.mjs` 实际运行（SKR，admin，outlet 87）：
  `ACC-CUSTOMER-DIR-01` 6/6、`ACC-CUSTOMER-DIR-02` 4/4、`ACC-LANG-03` 2/2、
  `ACC-LANG-04` 5/5、`ACC-CUSTOMER-02` 2/2、`ACC-CUSTOMER-04` 2/2 全部通过。
  `ACC-CUSTOMER-DIR-01` 的“至少返回一个真实联系方式”断言显示 `hasPhone=true`、
  `hasEmail=true`；报告本身未出现电话/邮箱模式。
- 额外实时只读探针：`有哪些客户有邮箱？` 返回确定性 `customer_directory`，含真实邮箱；
  `总共有多少客户？` 返回 `customer_directory_count` 且为 21 位；`最近30天购买过的客户手机号`
  有明确日期窗口与手机列；`What is the store phone number?` 没有被客户目录误接管；
  指定客户完整资料返回客户编号等字段。
- 宽范围日期固定脚本同时跑到的非本次范围失败（ACC-PRODUCT-*、ACC-LANG-02）来自运行时间
  已过墨尔本午夜：脚本硬编码的 2026-12-24 排行与“昨天有销售”假设不再成立；本次改动的
  六个验收用例全部通过，不把全脚本宣称为绿。
- 本地：`mvn -f pos-api/pom.xml -q "-Dtest=!ApiDocumentationTest" test` 退出码 0；
  `npm --prefix pos-ui run typecheck` 通过；UI 偏好/路由 12 个单测通过。
  `ApiDocumentationTest` 的唯一失败来自工作区未跟踪的并发 `ReplenishmentDecisionShadowController`
  未登记文档 tag，与本提交无关，未纳入提交。
