# CAP-API Orithos POS API

状态：**旧外部 API 已退役；门店应用内部 API 在用**。旧 `/api/pos/v1` 将请求明确返回 HTTP 410；其 Odoo JSON-RPC 控制器已移除。业务客户端应使用 Orithos 原生 API。

曾支持的 token、资源读取、报价、批量写入、异步操作和 webhook 契约不再提供，也不再承诺兼容。

当前门店应用内部 API 的完整性和文档状态见 [internal-api.md](internal-api.md)（2026-12-18 检查）。公开文档入口为品牌站 <https://orithos.com.au/api-docs>；POS 的 `/api-docs` 已移除并重定向到该页。实时机器可读文档仍为门店的 `/openapi.json`；它由后端 Spring 控制器生成，不是旧外部 API 的静态 YAML。

门店 `Settings → Account → Developer & API` 提供内部 API 的访问步骤、文档和 OpenAPI 链接。长期集成应创建 **scoped API Token**：管理员或有 `settings.integrations` 权限的用户在页面或 `POST /api/api-tokens` 创建，令牌只在创建时展示一次，保存 SHA-256 哈希；绑定门店与当前门店 outlet，按模块提供 `module:read` / `module:write` scope，可设置过期时间并立即撤销，默认限流 120 次/分钟、10,000 次/日，并记录创建、撤销和请求审计。短生命周期脚本仍可调用 `POST /api/auth/token` 取得用户会话 `accessToken` / `refreshToken`；浏览器继续使用 `POST /api/auth/login` 的 HttpOnly Cookie 会话。用户会话令牌和 API Token 都不能越过门店与 outlet 范围。

库存域当前活跃的库存列表与盘点流程已通过原生 `/api/products`、`/api/products/{id}/inventory`、`/api/stock-list` 和 Express 盘点接口提供（均按 vendor/outlet 隔离，支持 `inventory:read` / `inventory:write` API Token）。legacy `/api/stocktakes` 列表/完整 CRUD 和 `/api/external-stocktakes*` 仍返回 410，需后续原生设计。

批量改价已通过原生 `GET /api/bulk-price-edit` 和 `PATCH /api/bulk-price-edit/prices` 开放，按 vendor/outlet 隔离；会话用户需要 `stock.products.view` / `stock.products.edit`，API Token 需要 `pricing:read` / `pricing:write`。价格修改写入产品修订审计，其他 legacy bulk-price-edit 路由仍返回 410。

产品主数据创建/更新/删除及其价格、条码、标签、供应商、竞争价子资源写入按当前 vendor/outlet 校验；越界产品返回 404。库存 adjust/list/set 也按当前 outlet，条码可用性、标签和供应商关联均校验当前 outlet；产品列表的 `stockQuantity` 仍汇总 vendor 全部 outlet。

促销读取与促销类别管理已按 vendor/outlet 隔离并提供 `pricing:read` / `pricing:write` API Token（促销类别读取需要 `settings.view`，写入需要 `settings.store`）。促销写入（创建、修改、删除、启停、克隆）仍返回 410，需要后续价格/折扣计算和幂等设计。

礼品卡查询、详情和流水已按 vendor/outlet 隔离，需要 `customers.gift_cards` 权限或 `customers:read` API Token。礼品卡发放、核销/退款关联、导入和导出仍返回 410。

Webhook 注册、列表、停用、投递记录和测试事件已提供；管理需要 `settings.integrations` 或具备 `integrations:read`/`integrations:write` 的 API Token。签名密钥加密存储，仅创建时展示一次；当前事件覆盖 `product.created`、`product.updated`、`product.deleted`、`inventory.adjusted`、`inventory.replaced`、`sale.completed`、`refund.completed` 和 `webhook.test`，其他业务事件仍待接入。

OpenAPI 文档已补充统一 `ApiError` 错误响应、每个操作的 default/401/403/429 响应、关键模型的字段说明/枚举/示例，以及通用字段 fallback description；其余生成式 schema 仍在逐步补齐。

历史设计和验收记录保留为归档材料：[design.md](design.md)、[progress.md](progress.md)、[validation.md](validation.md)。当前退役说明：[API.md](API.md)。
