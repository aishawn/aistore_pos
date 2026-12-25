# AI 助手线上准确率与速度复验

日期：2026-12-25

范围：使用真实账号密码重新登录线上 SKR、Demo 和 TG Mini App，复跑已部署的
准确率、语言、客户/商品追问、多问句和多样化回归，并记录客户端端到端耗时。
本次是线上复验，未修改生产业务代码。

> 历史记录：本报告记录的是当时已部署版本；店主随后明确要求聊天支持客户资料/联系方式
> 查询，并规定中文提问必须中文回答。新的当前契约见
> [CUSTOMER_DIRECTORY_CHAT.md](CUSTOMER_DIRECTORY_CHAT.md)。

## 1. 结论

- **之前定位并修复的缺陷没有在实际线上回归。** 最终统计为 504 个自动化场景、
  7,539 条断言全部通过；另 37 条发散探针的 intent/fast path 与修复后基线完全一致。
- **普通主 POS AI 请求速度正常。** 492 次主 POS 请求的中位数 **716 ms**、P95
  **2,497 ms**、P99 **3,290 ms**、最大 **4,460 ms**，没有超过 5 秒或超时。
- **发现一个独立的冷缓存性能点。** TG 的首次酒款推荐在目录缓存过期后的请求耗时
  **6.30–9.23 秒**；紧跟其后的重复请求 **0.61–0.93 秒**。它返回的推荐依然正确，
  但首次响应偏慢，不属于本轮已修语言/路由问题的回归，未在本次验证中修改。
- **“已修复”不等于所有可能的分析问题都支持。** 客户去重人数/偏好仍因客户关联
  不足而被如实拒绝；员工、供应商、商品毛利等排行仍不提供；总客户数会去 Customers
  页面而非直接报数。这批是之前已记录的能力边界，不是本次新回归。

## 2. 线上身份与方法

- 执行时全部站点 `/api/public/version` 的 frontend、backend commit 都是
  `9ffc2a524caf49aabd4a24d882571a20ca427459`。
- 每个套件开始都调用真实用户名/密码登录换新会话；登录使用
  `ORITHOS_SKR_USER`/`ORITHOS_SKR_PASS`、`INITIAL_ADMIN_PASSWORD`（Demo admin）、
  `ORITHOS_TG_USERNAME`/`ORITHOS_TG_PASSWORD`。没有复用旧 token/cookie，也没有在
  报告写密码、token 或 cookie。
- SKR 登录后的身份为 vendor 55 / outlet 87 / isAdmin=true。所有 AI 测试都是只读问答。
- 速度口径：Node 22 客户端在 `POST /api/ai/assistant` 之前开始计时，读完完整 JSON
  响应体后停止。包含客户端到站点的网络/TLS/网关、鉴权、后端查询/模型和响应传输；
  不包含浏览器绘制、首 token（接口整包返回）、登录本身或 ASR。
- 每个套件内部顺序执行，测试脚本不重试；无并发压测。目标业务日由 Melbourne 时区
  决定，昨日仍是 2026-12-24。

## 3. 准确率复验

| 套件 | 线上登录站点 | 场景/通过 | 断言/通过 |
| --- | --- | ---: | ---: |
| 截图问题、语言、客户/商品追问专项 | SKR | 23 / 23 | 54 / 54 |
| 多问句回归（93 answerable + 12 guard） | Demo | 105 / 105 | 2,442 / 2,442 |
| 多问句回归（93 answerable + 12 guard） | SKR | 105 / 105 | 2,442 / 2,442 |
| 多样化回归（114 answerable + 7 guard） | Demo | 121 / 121 | 1,247 / 1,247 |
| 多样化回归（114 answerable + 7 guard） | SKR | 121 / 121 | 1,247 / 1,247 |
| TG Mini App AI 合同（含多轮、历史、语音、权限） | TG | 29 / 29 | 107 / 107 |
| **合计** | | **504 / 504** | **7,539 / 7,539** |

两个店的 105 场景回归均覆盖 65 个复合问题、148 个 part；两个店各有 12 个 guard。
105/121 回归的输出值已由固定期望或原生 overview/SQL 独立核对；不是仅检查“有回答”。

专项复验直接核对：

- `Today's sales` + 中文偏好返回中文；中文提问 + English 偏好返回英文；补货/定价/帮助/
  导航均跟随显式偏好。
- 隐私列表请求不再报 schema/command 错误，也没有暴露手机号/邮箱；中文解释隐私边界。
- “哪个客户喜欢在我们家买商品”“哪些客户买得最多”“昨天有多少人买东西”等不再用
  商品销量、交易笔数或字面客户搜索冒充；明确说明关联覆盖不足。
- 同 thread：`昨天哪个商品卖得最好？` → PERONI 102 件 / AUD 301.95；
  `有多少人买这个商品昨天？` → 不把销量当人数；后续单商品销量 → 102 件；销售额 →
  AUD 301.95；`它还有多少库存？`仍定位 PERONI。新 thread 的裸“这个商品”要求澄清。
- 按销售额的 qualifier 保持在一个问题里，第一名 VEUVE/C NV ICE JACKET 750ML
  AUD 629.93；品牌、预测、最低销量、最大库存、跨店比较被确定性 guard 拦住。

额外的 37 条发散探针（实际登录 SKR，逐条 HTTP 200/code 0）与修复后基线逐条对比：
**37 条的 intent + fastPathId 均相同，0 条变为错误路由**。其中：

- 客户购买人数/偏好/排行仍如实拒绝或要求到 Customers 页面；
- “卖得最差/最低销量/最高库存/品牌/预测/跨店”等仍返回对应的确定性范围说明；
- “利润最高/毛利最高/员工销售最好/供应商供货最多”仍是通用“自定义查询暂不支持”；
  没有输出伪数字或换指标，但回答不是针对各字段的专门说明；
- “总共有多少客户”会导航 Customers 页面，不返回精确客户总数；
- “销量最高的酒”把啤酒等所有酒类都纳入，是既有宽泛品类解释；如果要葡萄酒应明确说
  “葡萄酒/红酒”。

## 4. 速度实测

单位 ms。P95/P99 为 nearest-rank（向上取整），样本量较小的组仅作参考。

| 实测组 | 请求数 | 平均 | P50 | P90 | P95 | P99 | 最大 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| SKR 截图/语言/追问专项 | 28 | 815.2 | 653 | 1,566 | 1,809 | 1,932 | 1,932 |
| Demo 多问句（含 65 复合） | 105 | 1,101.4 | 695 | 2,178 | 2,664 | 3,290 | 3,312 |
| SKR 多问句（含 65 复合） | 105 | 1,082.2 | 717 | 2,098 | 2,860 | 3,148 | 3,387 |
| Demo 多样化（含多轮） | 127 | 1,244.7 | 1,003 | 2,219 | 2,497 | 4,104 | 4,460 |
| SKR 多样化（含多轮） | 127 | 937.3 | 671 | 1,637 | 1,780 | 2,573 | 2,646 |
| **主 POS 合计** | **492** | **1,075.6** | **716** | **1,932** | **2,497** | **3,290** | **4,460** |
| 额外 37 条发散探针 | 37 | 839.2 | 608 | 1,627 | 1,936 | 3,359 | 3,359 |
| TG Mini App（样本仅 14） | 14 | 1,358.9 | 639 | 2,645 | 6,707 | 6,707 | 6,707 |

- 主 POS 的 492 次 **0 次 > 5 s，0 次 > 10 s**；内置的多样化回归也检查单轮
  `elapsedMs <= 5000`，两个店 242 个 case 全过。
- 主 POS 按输出 source 分层：确定性 297 次 P50/P95/Max 为
  **668 / 1,460 / 4,460 ms**；LLM 65 次为 **1,682 / 2,573 / 4,104 ms**；
  复合 130 次为 **937 / 2,921 / 3,387 ms**。LLM 与复合问题较慢，但都未超 5 秒。
- 同会话轻量 `/api/auth/me` 3 次为 **573 / 583 / 567 ms**，提供客户端/网络/网关
  往返的参考基线；首次登录花 2.153 秒（冷连接），不能当作 AI 耗时。
- 两次慢例：Demo `followup-sales-yesterday` 4.460 秒；SKR 多问句四混问
  `expanded-zh-four-mixed-questions` 3.387 秒。均 HTTP 200/code 0、答案正确。
  最高主 POS 时延在 5 秒内，但它是单次尾部延迟，不应承诺每次都小于 2 秒。

### 4.1 酒款推荐的冷缓存长尾

TG 套件中 `Recommend a red wine under $30` 耗时 **6,707 ms**，是唯一超过 5 秒的
自动化请求。随后单独登录复测：

| 条件 | 耗时 |
| --- | ---: |
| TG 套件内首次推荐 | 6,707 ms |
| 单独复测：空闲后第一次英文推荐 | 6,649 ms |
| 紧接第 2–4 次（中文/英文/英文） | 625 / 611 / 612 ms |
| 空闲 >30 秒后第一次英文推荐 | 6,301 ms |
| 再空闲 32 秒后第一次英文推荐 | 9,228 ms |
| 立刻重复同问 | 927 ms |
| 同期对照 `Today's sales` | 698 ms |

所有请求均 HTTP 200/code 0、intent `navigate`、route `/sommelier`、返回 3 个酒款卡片；
不是答案错误或超时。源码 `SommelierCatalogService` 注明全门店目录读取是推荐最慢部分，
目录缓存 TTL 为 **30 秒**；空闲超过 TTL 后的首个请求会重新加载目录，与观察一致。
这是候选优化点（例如更长但仍有界的新鲜度/后台刷新/请求合并需另行评估并回归），
本次只完成测试取证，没有改动缓存或生产代码。

## 5. 服务端旁证与证据位置

客户端测试之后读取管理员 `/api/ai/metrics?hours=2` 的审计聚合（包含其他线上流量，
不用于计算上面的客户端分位数）：SKR 1,529 条平均 282.57 ms、P50 89、P95 1,297；
Demo 1,054 条平均 214.96 ms、P50 82、P95 1,130；TG 72 条平均 526.67 ms、P50 75、
P95 2,076。服务端耗时低于客户端整包 wall-clock，符合客户端还包含网络/网关往返
（约 0.55 秒基线）的口径。

本次本地证据目录：
`.local/ai-test-delivery/live-verification-20261225-1/`

- `timed-accuracy-skr/report.json`、`.log`：专项 23/54 + 28 次耗时样本；
- `multi-question/{demo,skr}.json`、`multi-question/combined.json`、`.log`；
- `diversity/{demo,skr}.json`、`diversity/combined.json`、`.log`；
- `tg-ai/report.json`、`.log`：TG 29/107 + 14 次 AI 耗时样本；
- `extra-37-probe.json`、`previous-37-probe.json`、`extra-37-probe.log`；
- `tg-wine-latency-recheck.json`、`tg-wine-ttl-recheck.json`；
- `server-audit-metrics.json`、`summary.json`（机器可读汇总）。

复跑入口（密码通过环境变量或本地 ignored env 文件提供，不会写入报告）：

```powershell
node scripts/ai-eval/evaluate-assistant-accuracy-language.mjs `
  --env-file=C:/path/to/orithopos-master/.env --output-dir=C:/path/to/accuracy
node scripts/ai-eval/evaluate-assistant-multi-question.mjs --stores=demo,skr `
  --env-file=C:/path/to/orithopos-master/.env --output-dir=C:/path/to/multi
node scripts/ai-eval/evaluate-assistant-question-diversity.mjs --stores=demo,skr `
  --env-file=C:/path/to/orithopos-master/.env --output-dir=C:/path/to/diversity
node scripts/ai-eval/evaluate-telegram-mini-app-ai.mjs `
  --env-file=C:/path/to/local/tg-ai.env --output-dir=C:/path/to/tg
```

本次给 accuracy 和 TG 两个脚本补充了逐请求 `latency`（multi/diversity 原本已保存
耗时），并写入各自报告的 `summary.latency` / `latency.allRequests` 及样本。
它们不改变问题、断言、通过条件或线上业务行为。

## 6. 结论范围

对原截图及上一轮记录的问题：**线上 9ffc2a52 的准确率/语言修复复验通过**。
对客户级偏好/去重人数和未实现分析模板：仍是明确的诚实限制。速度方面，
主 POS 已测请求整体稳定，酒推荐在 30 秒目录缓存过期后的首次请求仍有可观长尾。
