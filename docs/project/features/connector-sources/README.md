# CAP-CONN — 通用门店数据源连接器

更新日期：2026-12-16。负责人：待指定。

店主在 Settings → Integrations 配置上游门店网站的地址、适配器/连接方式、账号密码、数据集与同步间隔。Orithos POS 保存加密凭据并负责排期，独立 `connector-runner` 服务以只读方式登录来源网站并抓取，数据先进入 `connector_*` 暂存表，供后续映射和导入审核。

| 状态 | 说明 |
|---|---|
| 设计中 | 否（2026-12-16 方案已确认） |
| 已实现 | M1 + M2a 源码候选：POS 数据源/凭据/调度/运行/回传接口，Settings → Integrations 配置界面，`connector-runner` 与 `generic-portal` 适配器；另含商品映射（建议匹配、按条码批量匹配、按来源商品创建未启用商品）、完整库存快照导入（手动或按策略自动）、导入历史 |
| 本地验证 | Java 定向单测 4/4（加密与密钥复用、manifest）；runner pytest 11/11；一次性 PostgreSQL 18 临时库：两份迁移可重复执行、主要 SQL 冒烟通过；POS UI typecheck 0 错误，定向 ESLint 0 错误/1 条 effect 警告 |
| 已部署 | 是：`b8f74741`，Dokploy POS Compose 部署 Done；`/api/public/version` 前后端运行 SHA 一致；内置 `connector-runner` 容器 running (healthy)，日志持续 `claim HTTP 200` |
| 线上验证 | 基础设施已验证：runner 轮询 POS 成功；已配置来源数 0，尚未接入真实来源站点/账号，端到端抓取与自动同步未验证 |

入口：页面 `/settings/integrations`（Data sources 区）；管理员 API `/api/integrations/connectors/**`；runner 回传 API `/api/integrations/connectors/runner/**`；独立服务目录 [connector-runner](../../../../connector-runner/README.md)。

已实现的边界：抓取本身不改业务账本；商品仅做映射/创建（新建为未启用、无价格和税），库存只在运行完整且商品已映射时写入 `product_inventory`；销售仍只暂存，商品价格/税和销售的自动入账未实现；不绕过 CAPTCHA/二次验证；不向来源网站写入。特殊站点仍需专用适配器。

阅读路径：[design](design.md) · [progress](progress.md) · [validation](validation.md) · [全功能清单](../README.md)
