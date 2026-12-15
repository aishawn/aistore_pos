# CAP-CONN — 通用门店数据源连接器

更新日期：2026-12-16。负责人：待指定。

店主在 Settings → Integrations 配置上游门店网站的地址、适配器/连接方式、账号密码、数据集与同步间隔。Orithos POS 保存加密凭据并负责排期，独立 `connector-runner` 服务以只读方式登录来源网站并抓取，数据先进入 `connector_*` 暂存表，供后续映射和导入审核。

| 状态 | 说明 |
|---|---|
| 设计中 | 否（2026-12-16 方案已确认） |
| 已实现 | M1 源码候选：POS 数据源/凭据/调度/运行/回传接口，Settings → Integrations 配置界面，`connector-runner` 与 `generic-portal` 适配器；商品/库存/销售只入暂存 |
| 本地验证 | Java 定向单测 2/2；runner pytest 10/10；一次性 PostgreSQL 18 临时库迁移两次 + 主要 SQL 冒烟通过；POS UI typecheck 0 错误，定向 ESLint 0 错误/1 条 effect 警告 |
| 已部署 | 否（未 push，未配置 Dokploy 服务与环境变量） |
| 线上验证 | 未运行（无真实来源站点、无已部署环境） |

入口：页面 `/settings/integrations`（Data sources 区）；管理员 API `/api/integrations/connectors/**`；runner 回传 API `/api/integrations/connectors/runner/**`；独立服务目录 [connector-runner](../../../../connector-runner/README.md)。

已实现的边界：仅保存配置和暂存抓取结果，不修改商品、库存、销售等业务账本；不绕过 CAPTCHA/二次验证；不向来源网站写入。M2 的商品映射/原生导入，以及特殊站点的专用适配器尚未实现。

阅读路径：[design](design.md) · [progress](progress.md) · [validation](validation.md) · [全功能清单](../README.md)
