# 通用数据源连接器 — 验证与效果

更新日期：2026-12-16；负责人：待指定。

## 最近适用结果

环境：本地 fixture / 本地静态检查。source：`ea406eeb` 上的未提交工作树（无 runtime SHA）。数据库：仅一次性本地临时库，未连接项目数据库。真实业务写入：0。真实来源站点请求：0。

| 检查 | 命令 / 范围 | 结果 | 限制 |
|---|---|---|---|
| Java 定向测试 | `mvn -q -Dtest=ConnectorSecretCipherTest,ConnectorAdapterCatalogTest test`（JDK 21） | PASS，4 个测试；exit 0 | 覆盖加密往返、已有密钥派生复用、缺钥匙拒绝、manifest 加载；未覆盖数据库、权限、调度、回调、映射/导入服务层集成 |
| 迁移脚本 | 一次性本地 PostgreSQL 18 临时实例执行 `migration_connector_sources.sql` 与 `migration_connector_import.sql`（ON_ERROR_STOP=1） | PASS，exit 0；connector 表与 import 表创建成功 | 临时实例位于系统临时目录、验证后已停止并删除；未连接任何项目数据库 |
| SQL 冒烟 | 临时库（最小 stub 业务表）中插入合成来源/凭据/运行/暂存商品与库存，执行来源查询、claim、产品/库存/销售(行) upsert、来源商品列表/建议匹配、条码匹配、映射、完整快照筛选、库存导入 upsert 与导入历史写入 | PASS，exit 0 | 验证语句语法与列名；未通过 Java 服务层执行，不含真实业务数据 |
| Runner 测试 | `python -m pytest -q`（connector-runner，Python 3.13.5） | PASS，11/11 | 使用本机 HTTP fixture；未访问真实远端站点，未执行浏览器策略的真实页面测试 |
| UI 类型检查 | `npx tsc --noEmit`（pos-ui） | PASS，exit 0 | 不证明运行时接口联调 |
| UI 定向 lint | `npx eslint src/components/ConnectorSourcesPanel.tsx app/settings/integrations/page.tsx` | 0 errors，1 warning（effect 调异步刷新触发的 setState-in-effect 提示） | 非错误，未阻止检查 |

## 线上部署验证（2026-12-16）

- Dokploy POS Compose 最新部署 `b8f74741d18d4f0308f51faac9eafbb2f070c5de` 状态 **Done**；镜像 `orithos-backend`、`orithos-frontend`、`orithos-connector-runner` 构建成功并启动。
- `https://skr.orithos.com.au/api/public/version` 返回前后端运行 SHA 均为 `b8f74741d18d4f0308f51faac9eafbb2f070c5de`。
- Dokploy 容器列表：`orithos-pos-qeyai0-connector-runner-1` 为 `running Up ... (healthy)`；日志显示每 5 秒请求 `POST http://backend:8080/api/integrations/connectors/runner/claim` 并返回 `HTTP/1.1 200`（部署 `4085d03e` 时该请求因退役接口保护返回 410，`b8f74741` 修复后转为 200）。
- 使用只读管理员 API 检查 `/api/integrations/connectors/sources`：返回 200、`code=0`、来源数 0。没有用合成来源替换真实来源，因此端到端抓取、测试连接、定时同步与映射/导入验收为 **NOT RUN**。
- 共享环境真实业务写入：0（仅管理端只读查询；未修改业务账本）。
- 部署修复：runner 镜像安装 `libatomic1` 后才能运行 Playwright 安装器；连接器管理与 runner 路由从退役接口 gate 放行。

## 线上端到端同步验证（2026-12-16，运行 SHA `fd6be3ec8c3fb2d8eb3ca70414e76a50d6e37387`）

- 目标：公开演示门户 `https://the-internet.herokuapp.com`（公开测试账号），临时来源仅选择 `products`，HTML 表格行提取，导入策略为空。
- 测试连接：run #1 `TEST` → `SUCCEEDED`；来源启用成功（`ACTIVE`）。
- 手动同步：run #2 `MANUAL` → `SUCCEEDED`，`summary.products = {records: 4, complete: true}`；`GET .../products` 返回 4 条暂存商品。
- 自动同步：另一个临时来源启用后不调用手动同步；调度器自动排队 run #4 `SCHEDULED` → `SUCCEEDED`，同样 4 条 products、complete=true。
- 清理：两个临时来源均 `DELETE` 返回 200，之后 `GET .../sources` 返回 0 个来源。
- 写入范围：仅连接器配置、凭据表、运行/暂存表及删除清理；没有勾选 inventory、没有映射/导入，也没有修改业务账本。
- 限制：这不是用户真实门店来源的验收；现有可用的用户来源网站/账号未提供。公开演示站点的数据不是经营数据。

## 证据与适用范围

- 测试 session：[2026-12-16 connector sources foundation](../../../test-sessions/2026-12-16-connector-sources-foundation.md)。
- Runner 覆盖：登录表单隐藏 CSRF 字段、成功跳转判定、错误密码 `AUTH_FAILED`、验证码 `ACTION_REQUIRED`、JSON 分页、达到 maxPages 标记不完整、HTML 表格字段映射、销售嵌套行项目、缺少 externalId 的 `SELECTOR_CHANGED`、默认 URL 策略拒绝私网与 http、Worker 分批回传与成功/失败摘要。
- 未登记 mock provider 花费；本功能不调用模型。

## 测试方法

本地 fixture 验证适配器的登录、分页、字段映射、销售行项目、完整性标记和错误分类；Worker 用假 POS 客户端验证分批与终态；一次性 PostgreSQL 18 临时实例验证迁移与映射/库存导入 SQL。真实数据库服务层/权限/多租户/调度/runner 回调/导入状态机的集成测试尚未编写或运行。上线前需在隔离环境验证：迁移、已有密钥复用、测试通过才允许启用、同来源不重叠运行、租约恢复、跨 vendor 拒绝、响应/日志不含密码、部分/失败运行不改库存、重复导入幂等。

## 效果指标与基线

尚未部署，无线上数据；不提供同步成功率、时效或数据完整率基线。M1 的验收目标是行为正确性与安全边界，不是业务收益。

## 验收与限制

M1 与 M2a（映射/创建商品、完整库存快照手动/自动导入、导入历史）已完成源码和本地检查；未完成：POS 服务连接真实数据库的迁移验证、部署与运行 SHA 确认、真实来源账号只读验收、销售与价格/税导入。任何线上或业务账本结论此刻都是 NOT RUN。
