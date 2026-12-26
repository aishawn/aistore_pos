# Query Agent 三店测试样例与结果（2026-12-26）

本目录是 [三店扩充测试与核对报告](../QUERY_AGENT_THREE_STORE_EXPANSION_2026-12-26.md) 的机器可读附件：

- `test-cases.csv` — 411 行（137 个案例 × SCA/SKR/Demo 三店），含查询原文与预期 outcome；可直接改造成自动化或人工验收表。
- `test-results.csv` — 每条的真实 intent、fastPathId、outcome、reportDataStatus、是否通过和错误说明（已去掉含客户文本的原始答案）。
- `scorecard.json` — 与结果 CSV 同源的脱敏逐条断言；无原始 answer。
- `summary.json` — 最终运行版本、测试时间窗、每店通过数、outcome 分布、分组覆盖数。

复放方式：真实 UI 通过 ego-browser 逐条输入；账本对照只读 PostgreSQL（`.local/query-agent-work/multistore/oracle_build.py`）和只读 API 快照（`post-api-oracle.mjs`）；评分器为 `verify_final.py`。原始证据在仓库被忽略的 `.local/query-agent-work/multistore/` 下。

**结果说明：** 首轮全量 411 条中 409 条通过；2 条失败的英文 `What was our total units moved on 2026-12-24?` 都是同一确定性路由缺口（SCA/Demo），已在 `3b4915eb` 增加精确的 storewide total-units 规则与回归测试并单独复测。两个偶发的模型路由瞬态（SCA 库存概况、SKR 缺周期营业额）在重试中恢复，细节和未覆盖的正向竞品报价/关班/采购空数据边界见主报告「最终补修与剩余观察」。
