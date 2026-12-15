# 通用数据源连接器 — 验证与效果

更新日期：2026-12-16；负责人：待指定。

## 最近适用结果

环境：本地 fixture / 本地静态检查。source：`1bd60263` 上的未提交工作树（无 runtime SHA）。数据库：仅一次性本地临时库，未连接项目数据库。真实业务写入：0。真实来源站点请求：0。

| 检查 | 命令 / 范围 | 结果 | 限制 |
|---|---|---|---|
| Java 定向测试 | `mvn -q -Dtest=ConnectorSecretCipherTest,ConnectorAdapterCatalogTest test`（JDK 21） | PASS，exit 0 | 只覆盖加密往返与 manifest 加载；未覆盖数据库、权限、调度、回调集成 |
| 迁移脚本 | 一次性本地 PostgreSQL 18 临时实例执行 `migration_connector_sources.sql` 两次（ON_ERROR_STOP=1） | PASS，exit 0；8 张 `connector_*` 表存在，第二次幂等跳过 | 临时实例位于系统临时目录、验证后已停止并删除；未连接任何项目数据库 |
| SQL 冒烟 | 临时库中插入合成来源/凭据/运行，执行来源查询、claim 查询、产品/库存/销售(行)/回填 upsert、心跳与终态更新 | PASS，exit 0 | 验证语句语法与列名；未通过 Java 服务层执行，不含真实业务数据 |
| Runner 测试 | `python -m pytest -q`（connector-runner，Python 3.13.5） | PASS，10/10 | 使用本机 HTTP fixture；未访问真实远端站点，未执行浏览器策略的真实页面测试 |
| UI 类型检查 | `npx tsc --noEmit`（pos-ui） | PASS，exit 0 | 不证明运行时接口联调 |
| UI 定向 lint | `npx eslint src/components/ConnectorSourcesPanel.tsx app/settings/integrations/page.tsx` | 0 errors，1 warning（effect 调异步刷新触发的 setState-in-effect 提示） | 非错误，未阻止检查 |

## 证据与适用范围

- 测试 session：[2026-12-16 connector sources foundation](../../../test-sessions/2026-12-16-connector-sources-foundation.md)。
- Runner 覆盖：登录表单隐藏 CSRF 字段、成功跳转判定、错误密码 `AUTH_FAILED`、验证码 `ACTION_REQUIRED`、JSON 分页、HTML 表格字段映射、销售嵌套行项目、缺少 externalId 的 `SELECTOR_CHANGED`、默认 URL 策略拒绝私网与 http、Worker 分批回传与成功/失败摘要。
- 未登记 mock provider 花费；本功能不调用模型。

## 测试方法

本地 fixture 验证适配器的登录、分页、字段映射、销售行项目和错误分类；Worker 用假 POS 客户端验证分批与终态；一次性 PostgreSQL 18 临时实例验证迁移可重复执行和主要 SQL 语句。真实数据库服务层/权限/多租户/调度/runner 回调的集成测试尚未编写或运行。上线前需在隔离环境验证：迁移、凭据加密环境变量、测试通过才允许启用、同来源不重叠运行、租约恢复、跨 vendor 拒绝、响应/日志不含密码。

## 效果指标与基线

尚未部署，无线上数据；不提供同步成功率、时效或数据完整率基线。M1 的验收目标是行为正确性与安全边界，不是业务收益。

## 验收与限制

M1 已完成源码和本地检查；未完成：POS 服务连接真实数据库的迁移验证、部署与运行 SHA 确认、真实来源账号只读验收、M2 映射/原生导入。任何线上或业务账本结论此刻都是 NOT RUN。
