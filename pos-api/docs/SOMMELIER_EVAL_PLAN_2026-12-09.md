# 葡萄酒推荐效果评估方案（2026-12-09）

本方案回答三个问题：常见问法是否都被准确回答、怎么测、怎么判断"效果好"。
范围：`sommelier`（酒类推荐）链路；不含补货、定价、发票识别。

---

## 0. 先拆开三个能力，"准确回答"不能混为一谈

一条"红酒配牛排"要经过三段完全不同的能力，任何一段错了，用户看到的都叫"答错了"：

| 能力 | 失败表现 | 可测性 | 现用工具 |
|---|---|---|---|
| A. 意图路由 | 问酒却被送到补货页 | 可测（需 AI 开启环境） | `scripts/pilot-ai-workflow-utterances-online-uat.mjs`、`ClassifyQueryNodeTest` |
| B. 槽位抽取 | 问"不要橡木"却当成"要中等橡木" | 可测（纯函数、零成本） | `WineQuestionGoldenSetTest` + `question-slots.json` |
| C. 推荐质量 | 条件都对，但推的 3 瓶不合适 | 只能人工评 | `sommelier-eval-set.json` 盲评 |

当前状态：B 已有 38 条金标覆盖 12 类问法并每次提交自动回归；A 有 216 条线上 UAT 目录但需要 AI 开启的演示环境；C 的 60 场景标注**全为空**，所以"推荐准不准"目前没有数字，只有推断。

**结论**：不要承诺"所有问法都准确"。可以承诺的是——"金标集覆盖的 12 类问法 100% 通过；线上长尾问法按周回灌；推荐质量用人工盲评给数字"。

---

## 1. 四层评估金字塔

### L1 槽位金标（秒级，每次提交，硬门禁）
- 工具：`pos-api/src/test/java/.../WineQuestionGoldenSetTest.java` + `pos-api/src/test/resources/sommelier/question-slots.json`
- 做法：每条问法写期望槽位；JSON 里**不写 = 不校验**，**写 null = 必须为空**。
- 指标：字段级完全匹配；12 类每类 ≥3 条（中英各半）；澄清类用例必须命中 code。
- 阈值：**100% 通过**。新问法先加用例、再改 `WineSlotExtractor`，不允许"先改代码后补测试"。
- 命令：
  `mvn -q -Dtest="WineQuestionGoldenSetTest" -DfailIfNoTests=false test`

### L2 排序离线评估（分钟级，每次改打分/画像/词表）
- 工具：JUnit 用例读取**本地快照** `.local/sommelier-eval/skr-catalog-snapshot.json`（含真实 SKU，已被 `.gitignore`，不进仓库）；无快照时 `Assumptions.assumeTrue` 自动跳过，CI 不受影响。
- 指标：
  - 硬过滤违规数（越预算、类型不符、不可售、ABV 超标）→ **必须 0**
  - 有库存时的空结果率 → 目标 < 5%
  - Top-1 / Top-3 命中（需 L4 标注）、NDCG@3
  - 三档互斥率、品种/价格分散度（防止三张卡同款）
- 阈值：违规 0；NDCG@3 ≥ 基线；空结果率不上升。
- 基线必须在改动前跑一次并存证据，否则"变好了"只是感觉。

### L3 接口 / 路由回归（部署后，发版前）
- 工具：现成脚本
  - `scripts/pilot-ai-sommelier-recommend-online-uat.mjs`（推荐接口）
  - `scripts/pilot-sommelier-readonly-uat.mjs`（只读页面）
  - `scripts/pilot-ai-workflow-utterances-online-uat.mjs`（问法路由，216 条）
- 断言：route 命中 `/sommelier`；回复必含事实（价格带 AUD + GST 字样、`inferred` 提示、澄清文案）；无 502 / 无脱敏码。
- 指标：酒类子集 route 准确率 ≥ 95%；澄清与否定类 **100%**；延迟 p95。
- 注意：线上 `AI_ENABLED=false` 时 brief 不生效，L3 必须在开启 AI 的演示/预发环境跑。

### L4 人工盲评（每迭代，2 名店员）
- 工具：`.local/sommelier-eval/sommelier-eval-set.json`（24 硬过滤 + 36 相关性）
- 做法：两名员工**独立**给候选打 0–3 分（0 不该推 / 1 勉强 / 2 合适 / 3 很合适），记录理由；分歧单独保留，不覆盖原始判断；"没有合适项"就标没有，不许为了让指标好看放宽请求。
- 指标：Top-3 至少含 1 个 ≥2 分；"明显不该推"（0 分进 Top-1）= 0；理由与卡片事实一致率。
- 阈值：硬过滤 0 违规；Top-3 命中 ≥ 80%（首轮基线出来后按类别定）。

---

## 2. 要不要"模拟 Web 点击输入"？

**要，但只做冒烟，不用来评质量。**

- 值得点的路径：`/sommelier/find` 六步向导（type → budget → dryness → body → food → occasion → results）、`/sommelier/wine/[id]` 卡片与"更便宜/升级"按钮、`/sommelier/profiles` 策展页。
- 用 Playwright 断言：向导可走通、卡片渲染出价格（含 GST）、空态文案正确、无 console error、无 500。
- 不值得的：用点击模拟给"推荐准不准"打分——成本高且无法判断对错；聊天入口直接打接口（`/assistant`）更稳。
- 已有可复用资产：仓库内 `scripts/*-uat.mjs` 已封装登录 cookie、路由断言、截图，优先扩展而不是新写。

---

## 3. 怎么评价效果（指标定义）

| 指标 | 定义 | 目标 |
|---|---|---|
| Hard-filter violation | 越预算/类型不符/不可售/ABV 超标的卡片数 | 0 |
| Empty-result rate | 有库存却返回空的比例 | < 5% |
| Clarification precision | 歧义问法给出澄清而不是乱推的比例 | 100% |
| Route accuracy | 酒类问法进入 `/sommelier` 的比例 | ≥ 95% |
| Top-1 hit | 第 1 张卡 ≥2 分的比例 | 基线 + 持续提升 |
| Top-3 recall | 前 3 张卡至少一个 ≥2 分的比例 | ≥ 80% |
| NDCG@3 | `DCG@3 / IDCG@3`，grade 作相关性 | ≥ 基线 |
| Explainability | 卡片理由与商品事实一致的比例（人工抽查 20 张） | 100% |
| Cost / latency | 单次简报 LLM 调用数、p95 延迟 | 简报 0 次 LLM（确定性路径） |

打分规则固定：0–3 四档、双人独立、取两人均值报 NDCG、分歧单独列表复核。证据文件记录：环境、样本数、门店/outlet、结果、限制、源码 SHA。

---

## 4. 执行节奏

| 时机 | 跑什么 | 耗时 |
|---|---|---|
| 每次提交 | L1 `Wine*Test` + 金标集 | 秒级 |
| 改打分/词表 | L1 + L2 快照回放 | 分钟级 |
| 发版前 | L3 酒类子集 UAT（开启 AI 的预发环境） | 10–20 分钟 |
| 每迭代 | L4 盲评 30 例 + 结果对比基线 | 半天（人力） |

线上失败问法必须**回灌**：每次至少把 3 条真实问法加进 `question-slots.json`，否则长尾永远测不到。

---

## 5. 目前无法自动验证的部分（要写进证据的限制）

- 真实口感：492 个 SKU 里 0 个有策展口味资料（2026-11-27 快照），L4 只能评"是否符合常理"，不能评"这支酒到底好不好喝"。
- 促销截止日期、实时库存：依赖 Shopfront 快照与促销解析，卡片只能标"未核实"。
- 中文口语长尾：只能用真实失败样本持续回灌。
- `AI_WINE_KNOWLEDGE_ENABLED=false`：知识服务链路不参与评估，L2 只覆盖本地画像路径。

---

## 6. 待办（按优先级）

1. 给 60 场景补两名员工标注 → 才有 L4 数字。
2. 把本地快照回放写成 `@Disabled`/`assumeTrue` 的 L2 测试。
3. L3 增加酒类 20 条路由断言（含澄清、否定、无酒精三类）。
4. 每周把线上失败问法回灌金标集（≥3 条/次）。
5. 用 [audit-wine-profile-coverage.sql](../../scripts/audit-wine-profile-coverage.sql) 每月看一次画像覆盖率，推动 L2 数据补齐。
