# 通用数据源连接器 — 进展与问题

更新日期：2026-12-16；负责人：待指定。

## 已完成

- M1 控制面：新增 `connector_*` 表迁移、AES-256-GCM 凭据加密、数据源 CRUD、测试连接、立即同步、暂停/启用、运行历史接口；后端按 `settings.integrations` 权限与 vendor/outlet 过滤。
- M1 调度与运行：POS 每 30 秒排队到期来源，处理租约恢复、去重与重试；runner 领取机制与 run 级回传令牌；来源变更/人工处理失败自动暂停并清除测试通过状态。
- M1 UI：Settings → Integrations 新增 Data sources 区，支持列表、新增/编辑向导、测试、启用/暂停、立即同步、查看运行、删除；密码永不回填。
- M1 Runner：独立 `connector-runner` 服务，含 `generic-portal` v1 适配器（HTTP 表单/JSON/HTML、CSRF 隐藏字段、页码分页、销售行项目、Playwright 浏览器策略）、SSRF 防护、心跳与失败上报。
- 验证：Java 定向测试 `ConnectorSecretCipherTest`、`ConnectorAdapterCatalogTest` 通过；runner pytest 10/10 通过；一次性本地 PostgreSQL 18 临时库重复执行迁移与主要 SQL 冒烟通过；POS UI typecheck 通过，定向 ESLint 0 错误/1 条 effect 警告。

## 问题与下一步

| 问题 ID | 优先级 | 问题 / 证据 | 状态 | 负责人 | 下一步 / 关闭条件 |
|---|---|---|---|---|---|
| CONN-001 | P1 | M1 只写入暂存表；`connector_product_link`、映射界面、原生商品/库存/销售导入均未实现 | OPEN | 待指定 | 完成映射确认、完整快照门禁与幂等原生导入，并验证重复运行不产生重复或误删 |
| CONN-002 | P1 | 未部署：未提交/推送，未新增 runner 的 Dokploy 服务与 `CONNECTOR_SECRET_KEY`、`CONNECTOR_RUNNER_TOKEN` 环境变量 | OPEN | 待指定 | 部署 POS 与 runner，并用实际运行 SHA、迁移结果、健康检查与只读运行证据关闭 |
| CONN-003 | P1 | 只有 `generic-portal` v1；特殊站点结构需要新增适配器代码并随 runner 发布 | OPEN | 待指定 | 按真实来源逐个实现适配器与脱敏 fixture 回归，并在 UI manifest 中登记 |
| CONN-004 | P1 | 无真实来源站点验证；本地测试只使用 HTTP fixture 与假 POS 客户端 | OPEN | 待指定 | 用已获授权的真实来源账号完成测试连接、一次手动同步、一次定时同步与只读对账 |
| CONN-005 | P2 | 暂存未定义原始 payload 保留期/清理任务 | OPEN | 待指定 | 实现保留期清理与账本保留策略分离，并在设计/验证中记录 |

## 验证闭环

当前关闭级别：仅本地 fixture/静态检查。真实数据库迁移、部署、真实来源抓取与 M2 导入均未执行，不能把本候选当成已上线能力。测试 session：[2026-12-16 connector sources foundation](../../../test-sessions/2026-12-16-connector-sources-foundation.md)。

## 迭代策略

先安全与数据边界（暂存、脱敏、只读、SSRF、租户隔离），再补 M2 映射/导入与完整快照门禁，最后按真实来源增加适配器与运营告警。每次涉及自动入账的改动都必须增加“部分/失败运行不删数据、不误改库存”的回归。
