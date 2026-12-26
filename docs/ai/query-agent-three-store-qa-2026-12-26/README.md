# Query Agent 三店测试样例与结果（2026-12-26）

本目录是 [三店扩充测试与核对报告](../QUERY_AGENT_THREE_STORE_EXPANSION_2026-12-26.md) 的机器可读附件：

- `test-cases.csv` — 411 行（137 个案例 × SCA/SKR/Demo 三店），含查询原文与预期 outcome；可直接改造成自动化或人工验收表。
- `test-results.csv` — 每条的真实 intent、fastPathId、outcome、reportDataStatus、是否通过和错误说明（已去掉含客户文本的原始答案）。
- `scorecard.json` — 与结果 CSV 同源的脱敏逐条断言；无原始 answer。
- `summary.json` — 最终运行版本、测试时间窗、每店通过数、outcome 分布、分组覆盖数。

复放方式：真实 UI 通过 ego-browser 逐条输入；账本对照只读 PostgreSQL（`.local/query-agent-work/multistore/oracle_build.py`）和只读 API 快照（`post-api-oracle.mjs`）；评分器为 `verify_final.py`。原始证据在仓库被忽略的 `.local/query-agent-work/multistore/` 下。

**结果说明：** 完整回归跑了三轮（每轮 411 条），每轮首过都是 409/411。不同轮次命中的是少量分类模型非确定性问题：库存概况/无周期营业额/退款缺周期等偶发误路由（立即重试恢复）；英文 `total units moved`（SCA/Demo）和中文「葡萄酒卖了多少件」被模型收窄成红酒（33 vs 应为 78）则是稳定复现的规则缺口。两者分别在 `3b4915eb`、`42b07d89` 修复；最终运行 `42b07d89` 上三店 7 个受影响问法共 21 条定向复测全通过，`qty-wine` 在 SCA 连测 3 次均为 78 件，SKR=144、Demo=17。完整三轮记录、独立 oracle 和未覆盖的正向竞品报价/关班/采购空数据边界见主报告「实际结果」「最终补修与剩余观察」。
