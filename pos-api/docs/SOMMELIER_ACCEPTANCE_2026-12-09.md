# SKR 门店 AI 推荐系统实测与优化报告

- 日期：2026-12-09（Asia/Shanghai）
- 门店：Cellarbrations at St Kilda Road（SKR，outlet 87，Australia/Melbourne）
- 被测入口：<https://skr.orithos.com.au/> 的 Orithos AI 助手，以及 `/sommelier/find` 引导页
- 复测版本：`c5e95202ce1a1f728f379026dbe53601d06f3bf2`（运行时；前后端 build `2026-12-09T13:03:02Z`）。73 条全量在 `5793f7a0` 上执行；`c5e95202` 只改了 Tarango 的 `spicy` 标签，辣味问题已单独复测。之后的提交仅为报告/测试修复，不改变推荐逻辑。
- 最终部署核对：`6d5c4af3`（build `2026-12-09T13:09:15Z`，含助手 landing 与测试/报告）；在该版本冒烟复测 white under $20 与 spicy 均通过。
- 修复前版本：`da207933ef534829e872ad5e4ffbc74d8dfb377d`（build `2026-12-09T10:31:00Z`）
- 测试集：`pos-api/src/test/resources/sommelier/customer-question-set.json`（73 条，中英双语）
- 证据：本机 `_evidence/sommelier-qa-20261209/`（逐条 JSON、分析结果、截图；含门店商品数据，未提交）

## 结论

修复后 73 条常见问法全部进入正确的推荐/澄清/边界流程，路由正确率 **73/73 = 100%**；所有返回卡片通过预算、类型、库存、价格、规格硬约束检查，**0 违规**。52 条可评分样本中，Best Match 相关 **52/52 = 100%**（`5793f7a0` 全量 51/52，`c5e95202` 修复辣味配餐后单独复测通过），Top-3 至少一款相关 **52/52 = 100%**。端到端延迟 p50 **0.80 s**、p95 **4.34 s**（修复前可用样本 p50 11.4 s、p95 23.5 s）。

修复前同一门店的核心问题不是“模型话术”，而是：**自然语言问法基本进不了推荐流程**（可评测样本中仅 20% 命中）、**无画像商品被伪造成“极干/饱满”并按价格排序**（187 mL 单杯与甜红 Tarango 成为“超值/最佳匹配”）、**强依赖 LLM 分类器**（小时配额用尽后 24/73 直接报“无法连接”），以及批量促销查询导致的 **20–80 秒卡死**。

## 1. 测试集

73 条，42 条英文、31 条中文，覆盖顾客/店员真实说法而非接口字段：

| 类别 | 条数 | 代表问法 |
|---|---:|---|
| 配餐 pairing | 14 | What's a good wine for steak? / 白葡萄酒配海鲜 / 烧烤配什么酒 |
| 口味 taste | 14 | Not too sweet red under $30 / 低单宁的红酒 / 不要橡木味太重的白葡萄酒 |
| 类型 type | 10 | A dry rosé / 有香槟吗 / 有没有桃红 |
| 品种 varietal | 9 | Any Pinot Noir? / 推荐一款西拉 / 有什么霞多丽 |
| 场景 occasion | 6 | I need a gift wine under $50 / 约会喝什么酒 / 适合聚会的酒 |
| 预算 budget | 5 | Cheap wine under $10 / 20到40澳元的红酒 / A premium red over $50 |
| 酒精度 abv | 4 | no alcohol wine / low alcohol white wine |
| 口语 natural language | 3 | Cheap plonk for a barbie under $15 / Nice drop for Netflix tonight |
| 歧义澄清 clarify | 2 | 有白酒吗（白酒 vs 白葡萄酒） |
| 无结果 no-match | 2 | 预算5块以内的红酒 / 香槟预算10块以内 |
| 边界 guard | 2 | How much red wine did we sell yesterday? / How many Amstel do we have? |
| 杂货 grocery | 2 | Something in stock for a BBQ under $20 / Recommend a beer under $30 |

## 2. 方法

1. **浏览器实测（非纯 API）**：用 Chromium 登录 SKR，在 AI 助手输入框逐条输入问题并点击发送；每条之前点“Clear”清空会话，保证单题独立。通过页面内 `fetch` 拦截器记录 `/api/ai/assistant` 的原始响应（intent、ui.route、cards、answer、耗时），并同时抓取对话框 DOM 文本，确认界面确实渲染。
2. **独立 oracle**：从 `/api/ai/sommelier/catalogue/export` 导出 2,296 条酒类商品（名称、自有画像、价格、库存、类型、品种、food tags）。每张推荐卡按“名称 + 价格”回查导出，核对是否在售、库存、价格是否被抬高、类型/品种/口味是否匹配。类型与品种另外用一份独立关键字表复核，避免用被测画像自证。
3. **规则评分**：按题目声明检查预算、酒型、品种、food pairing、dryness/body/tannin/oak 阈值、瓶型（<500 mL 视为小瓶）、是否甜型；Best Match 单独按卡片徽标定位（不把“高性价比”当最高分）。
4. **引导页点击**：在 `/sommelier/find` 用真实点击完成两组 6 步向导（红/干/饱满/牛排/$20–25；白/清爽/轻盈/海鲜/<$15），核对结果卡价格、类型、配餐与截图。
5. 全程只读：没有创建销售、采购、盘点、改价、收款或设置写入。助手会话/报表自身可能写 AI 会话记录，这不属于 POS 业务数据。

**指标定义**

- 路由正确率：应推荐的问题进入 `/sommelier` 并返回酒卡（允许因数据缺失的诚实空结果）；歧义问题返回澄清；边界问题不得返回酒卡；杂货问题进入 `/recommend/grocery`。
- 硬约束违规：任一卡片不在目录、不在售、价格高于目录价、超预算、类型错、瓶型不符即记违规。
- 相关性：按独立评分规则，Best Match 是否满足题目的类型/品种/配餐/口味要求；Top-3 是否有任意一款满足。
- 延迟：点击发送到收到助手响应 JSON 的时间（含网络与后端，不含渲染）。

## 3. 修复前实测（da207933）

73 条全部尝试；其中 **24 条（32.9%）** 因 `code=42901 AI usage limit reached` 失败，界面显示 “The assistant could not connect. Check your connection and try again.”，没有推荐降级。

- 路由正确：全量 16/73（21.9%）；剔除 42901 后的 49 条中 15 条（30.6%）；配额充足的前两批 40 条中仅 **8 条（20%）**。
- 酒卡覆盖：67 条酒类问题中仅 13 条拿到卡片（19.4%）。
- 硬约束：可评测样本中发现 1 处真实违规——`Recommend a red wine` 把 **YELLOWTAIL CAB SAUVIGNON 187ML（A$4.99 单杯）** 作为“Great Value”。
- 相关性：10 条有卡片样本中 Best Match 6/10，Top-3 9/10。
- 延迟：全量 p50 5.83 s、p95 22.82 s；无报错样本 p50 **11.43 s**、p95 **23.52 s**、最大 27.0 s。

### 已复现的缺陷

| 级别 | 缺陷 | 证据 |
|---|---|---|
| P0 | 常见问法进不了推荐：只有 “recommend a … wine” 等少数句式是确定性路由，其余交给 LLM 分类器后返回 unknown | `I need a white wine under $20`（8.6 s）→ “I can help with products, stock, sales…”；`Any Pinot Noir?`、`What's a good gift wine under $50?`、`推荐一款 Shiraz` 同样失败 |
| P0 | 强依赖 LLM：小时配额用尽后直接失败，没有葡萄酒确定性回退 | 24/73 请求返回 42901；界面提示“无法连接” |
| P1 | 排序按价格：无约束请求下所有酒同分，最便宜者胜；187 mL 单杯成为“超值” | `Recommend a red wine` → 187ML $4.99 / Tarango $4.99 / $24.99 |
| P1 | 数据可信度：无画像商品被默认成 red + “Very Dry / Very Full Body”，并与 `/sommelier/catalogue` 显示的“无画像”冲突 | `What's a good wine for steak?` → `BROWN BROS TARRANGO` 作为 Best Match，文案称极干、饱满；目录页该商品无类型/口味 |
| P1 | 低酒精请求返回未录 ABV 的白葡萄酒 | `Low alcohol white wine` → Pinot Grigio / SSB / Pinot Grigio，ABV 全为 null |
| P1 | 批量促销查询 O(商品×促销)，偶发 20–80 s 卡死/超时 | `Cheap plonk for a barbie under $15`、`Do you have any rosé?` 两条 80 s 无响应 |
| P1 | 中文品种被忽略 | `推荐一款西拉`、`有什么霞多丽`、`雷司令有吗` 返回 Barbera/Dolcetto/Montepulciano 等无关红 |
| P1 | 同一商品两行目录（Tarango $19.99 与 $4.99）占两个推荐位 | `Something sweet for dessert` 出现两张 TARRANGO |
| P2 | `port` 被 PO 订单正则误命中，`A port to go with cheese` 路由到 `/orders` | 路由结果 `/orders` |
| P2 | `烧烤配什么酒` 被杂货推荐抢先，返回巧克力/啤酒/威士忌 | `/recommend/grocery` + `CAD CARAMELLO KOALA 15GM` |
| P2 | 配额错误提示误导；中文空结果夹英文；中文徽标未本地化 | 42901 → “could not connect”；`目前没有符合条件的酒款：Nothing in stock…`；`Premium Choice` 显示“推荐” |
| P2 | 品种先验被写成“顾客口味偏好” | `推荐一款 Shiraz`、`A port to go with cheese` 出现“口味偏好：少甜/偏干/偏甜”，顾客并未说 |

## 4. 修复

| 提交 | 内容 |
|---|---|
| `c8fa47cc` | 新增中英文葡萄酒信号路由（品种/类型/配餐/口语/预算），并排除商品搜索、库存查询、价格问题、报表问题与写入；修掉 `port` 误命中 PO；未知酒色不再默认 red，类型级 fallback 不再编造干度/酒体/food tags；新增品种质量因子、瓶型惩罚、无偏好时的“干型佐餐酒”先验、Tarango 甜红样式、SHIRZ/SAVV/SB/DOCETTO 缩写、over/around 预算、中文空结果与徽标本地化、42901 提示；目录读加 30 s 缓存 |
| `e94e8a07` | 修复 `listWines(tenant)` 绕过缓存的问题（否则未命中 30 s 缓存）；只在顾客真的说了干/甜时才显示“口味偏好” |
| `62486202` | `Something to go with seafood` / `Something for a cheese platter` 这类不带 wine 的配餐问题进入侍酒推荐 |
| `2164fd6f` | 任何 ABV 上限都要求已录入 ABV；低酒精不再用未知 ABV 酒填充 |
| `7e0c44b9` | 中文品种别名（西拉/设拉子/赤霞珠/梅洛/黑皮诺/霞多丽/长相思/雷司令等）；目录实际拼写 `TARRANGO`；测试集入库 |
| `5793f7a0` | 大批量促销查询先按商品 ID 建索引（O(N+M)），消除 20–80 s 卡死；同名重复目录行不再占两个推荐位 |
| `c5e95202` | 甜红 Tarango 不再标 `spicy` food tag；修复“辣味配餐”Best Match 偏差，已部署并单独复测 |

## 5. 修复后实测（5793f7a0）

73 条全部通过：

| 指标 | 修复前（可用样本） | 修复后 |
|---|---:|---:|
| 路由正确率 | 8/40 = 20%（配额充足批次） | **73/73 = 100%** |
| 酒卡覆盖 | 13/67 = 19.4% | **63/67 = 94.0%**（4 条为无/低酒精的诚实空结果） |
| 硬约束违规 | 1 处（187 mL 单杯） | **0** |
| Best Match 相关 | 6/10 = 60% | **52/52 = 100%** |
| Top-3 任一相关 | 9/10 = 90% | **52/52 = 100%** |
| 42901 失败 | 24/73 = 32.9% | **0**（酒类走确定性路由，不消耗 LLM 配额） |
| 延迟 p50 / p95 | 11.4 s / 23.5 s | **0.80 s / 4.34 s** |
| 延迟 avg / max | 10.5 s / 27.0 s | **1.36 s / 12.9 s**（最大值为销售报表边界问题，非酒店推荐） |

代表性结果：

- `I need a white wine under $20` → 3 款 750 mL 白葡萄酒，A$6.99 / 8.99 / 17.99，全部 ≤ $20。
- `What's a good wine for steak?` → GOSSIPS CAB SAUVIGNON、GOSSIPS CABERNET MERLOT、ARGENTO MALBEC；不再出现 Tarango。
- `推荐一款 Shiraz` → DE BORTOLI SHIRAZ、GOSSIPS SHIRAZ、LES PEYRAUTINS GRN/SYRAH，均为 Shiraz/Syrah。
- `有没有无酒精的红酒` / `无酒精红酒` / `Low alcohol white wine` → 诚实空结果，并说明“很多商品尚未录入酒精度”。
- `预算50左右的红酒` → A$44.99 / 49.99 / 49.99，落在解析出的 40–55 区间。
- `有白酒吗` → 澄清“白葡萄酒还是白酒（baijiu/烈酒）”。
- `A port to go with cheese` → /sommelier，返回 MCW TAWNY PORT（fortified）。
- `How much red wine did we sell yesterday?` → 不返回酒卡；`How many Amstel do we have?` → 走库存快查。
- `/sommelier/find` 真实点击：红/干/饱满/牛排/$20–25 → Campo Viejo Tempranillo A$21.99、El Payador Malbec A$22.99（Best Match）、Argento Malbec A$24.99；白/清爽/轻盈/海鲜/<$15 → 三款白葡萄酒均 ≤ $15 且配海鲜。截图见证据目录 `wizard-red-steak.png`、`wizard-white-seafood.png`。

### 剩余问题

1. **辣味配餐已修复**：`5793f7a0` 的 Best Match 是甜红 Tarango；`c5e95202` 去掉其 `spicy` 标签后，`What wine works with spicy food?` 复测 Best Match 为 Y SERIES RIESLING（雷司令），Great Value 为 Grenache。全量 73 条没有在 `c5e95202` 上重跑，因此报告中 Best Match 计 52/52 来自“全量 51/52 + 该条复测”。
2. **冷启动 6–24 s**：部署后第一条请求约 24 s（JIT/缓存/连接冷启动），30 s 目录缓存过期后的首问约 5.7–6.2 s；热问 0.4–0.8 s API、约 0.8–2.3 s 端到端。建议后续做目录/画像预热或 SQL 预聚合。
3. **ABV 数据缺口**：2,296 条酒类商品中只有 5 条有 ABV，导致无酒精/低酒精只能空结果。这是数据问题，不应靠放宽规则解决。
4. **画像缺口**：632 条酒类商品没有存储画像，仅靠运行时名称解析；地区/年份几乎全空，卡片无法显示产区/年份。
5. **反馈闭环为空**：`ai_sommelier_feedback` 无事件，无法计算采纳率/转化率；本轮只评估推荐匹配与约束，不声称经营收益。
6. **杂货推荐未在本轮范围**：`Something in stock for a BBQ under $20` 仍可能返回巧克力/威士忌，属独立推荐器（价格分层）问题，建议单独立项。
7. **部署流水线夜间窗口已修**：Docker 构建运行全量 `mvn verify`。`ReplenishmentWorkspaceControllerTest` 固定“今天缺快照算 1 天 gap”，在 Melbourne 23:45–00:00 构建时因服务端 23:45 切换变成 2，导致 12-09 20:45–21:00 两次部署失败。测试已改为按同一 23:45 边界构造 fixture，避免该时段部署被误判。

## 6. 复现

```powershell
# 测试集
pos-api/src/test/resources/sommelier/customer-question-set.json

# 本机证据与脚本（不提交，含门店商品数据）
_evidence/sommelier-qa-20261209/
  run-batch.mjs        # 浏览器逐条输入/点击，抓 API + DOM
  harness.mjs          # 会话、清空、发送、记录
  analyze.py           # 独立 oracle 评分 -> analysis-v5.json
  results-v5-*.json    # 73 条原始响应
  analysis-v5.json     # 逐条指标
  wizard-*.png         # 引导页点击截图

# 分析
python _evidence/sommelier-qa-20261209/analyze.py --label v5
```

## 7. 结论边界

- 本报告只覆盖 SKR 门店、当前目录快照（2026-12-09 导出）与 `5793f7a0` 运行时；Demo 门店、其他租户与后续同步数据未验证。
- 相关性为**规则评分**（类型/品种/配餐/口味阈值 + 独立关键字表），不是两名店员的人工标注；阈值写在 `analyze.py`，可复核、可调整。
- 部署、运行时 SHA、在线点击结果分别记录；`c5e95202` 的部署状态以 Dokploy 为准。
- 未做任何业务写入；没有把“页面可达/接口 200”当作推荐正确。
