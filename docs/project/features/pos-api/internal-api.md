# 门店应用内部 API 检查（2026-12-18）

本页记录 Orithos POS 门店应用内部 API 的文档与功能覆盖检查。这里区分两件事：面向门店应用及其
长期集成的内部 API，以及已退役的 `/api/pos/v1` 外部 API。内部 API 现在提供可自助创建的
scoped API Token，但仍是门店范围的内部 API；合作伙伴级 SLA、接入与配额需单独约定。

## 文档入口迁移（2026-12-18）

面向开发者的公开 API 文档入口已迁到品牌站 <https://orithos.com.au/api-docs>，页面源码位于
`orithos-brand`，包含试用接入步骤、Quick start、认证约定、当前 API 覆盖范围和合作伙伴入口。POS 的
`/api-docs` 页面已移除，旧地址由 Next.js 307 重定向到品牌站；门店的 `/openapi.json` 仍保留为实时
机器可读契约。POS 的 `Settings → Account → Developer & API` 中的 API 文档链接也指向品牌站。
下文“本轮完成”和“验证”中提到的门店 `/api-docs` 是迁移前的历史记录。

## 结论

- **文档完整性：不完整，已补强。** 修改前，生产 Demo 的 `/api/openapi.json` 标题是
  `OpenAPI definition`、版本 `v0`，`servers` 指向内部地址 `http://backend:8080`；612 个操作没有
  summary、description 或安全方案，103 个标签是控制器类名。更严重的是其中 175 个操作实际被
  `LegacyApiWriteProtectionFilter` 返回 HTTP 410，却被 OpenAPI 当成可调用接口发布。
- **功能覆盖：覆盖门店日常主流程，但不是“全门店功能”且不是公开 API。** 初次检查时同一份生产文档中
  437 个操作可调用（后续稳定性和退役清理后为 426 个；第三轮增加 scoped token 管理操作后为 432 个；
  第四轮开放库存列表与 Express 盘点后为 439 个；第五轮开放促销读取后为 441 个；第六轮开放礼品卡
  读取后为 444 个；第七轮开放 Webhook 管理后为 450 个；第八轮文档补强后（含并行 AI/库存提交）
  为 451 个；第十二轮开放批量改价后为 453 个；运行版本 `98ad4445` 含并行补货改动后为 454 个；
  第十九轮开放未来价格/成本只读后为 456 个；第二十轮开放厨房屏只读后为 458 个；第二十一轮
  开放礼品卡导出与导入模板后为 460 个；第二十二轮开放客户对账单预览后为 461 个；第二十三轮
  开放客户导出后为 462 个；第二十四轮补充供应商/采购模型字段说明后仍为 462 个），
  覆盖认证/账户、商品、价格、库存、销售收银、
  班次/支付、客户、采购、报表、AI、集成、设置和平台管理。库存盘点主流程已走原生商品/库存 API，
  库存列表与 Express 盘点也已开放；legacy stocktake 列表/完整 CRUD、external stocktake 导入/导出、
  礼品卡发放/核销/导入写入、促销写入、通知、票据模板、部分客户/供应链/报表写入等仍被
  原生账本保护闸门关闭，
  不能通过 API 使用。
- **对外部集成：旧外部契约不恢复，内部 API 提供 self-serve scoped token。** `/api/pos/v1` 全部返回
  HTTP 410。门店内部 API 现在可以用长期、可撤销、按模块授权的 API Token 访问；但接入仍是门店
  范围，不构成合作伙伴级 SLA，合作伙伴接入由 Orithos 单独约定。

## 修改前证据

只读请求 `https://demo.orithos.com.au/api/openapi.json`（2026-12-18）：

| 项目 | 观察值 |
|---|---|
| OpenAPI 版本 | 3.0.1 |
| info | title `OpenAPI definition`，version `v0` |
| servers | `http://backend:8080` |
| paths / operations | 457 / 612 |
| 有 summary / description 的操作 | 0 / 0 |
| 声明的 tags / securitySchemes | 0 / 无 |
| 操作上的自动 tags | 103 个控制器类名 |
| 被运行时闸门判定为 410 的操作 | 175 |
| 预计可调用操作 | 437 |

只读探针确认：

- `GET /api/openapi.json` → 200
- `GET /api/stocktakes`、`GET /api/webhooks`、`GET /api/customers/export` → 410
  `{"code":41001,"message":"This Classic POS API route is retired.","data":null}`
- `GET /api/products` → 401（需要门店登录）
- `GET /api/reports/native-overview` → 401（需要门店登录，属于允许的实时报表）
- `GET /api/pos/v1/products` → 410（旧外部 API 已退役）

## 本轮完成

- 抽出 `LegacyApiPolicy`，让运行时保护过滤器和 OpenAPI 生成器使用同一份“是否退役”判定，避免文档
  再把 410 路由当成可调用接口。
- OpenAPI 生成时移除被闸门关闭的操作；修正相对 server URL `/`；设置标题、版本、说明；补充
  `bearerAuth` 安全方案；为 103 个控制器配置 12 个业务模块标签和说明；为缺少 summary 的操作生成
  可读的方法名摘要。
- 扩充门店 `/api-docs` 页面：说明认证方式、租户/权限范围、响应信封、分页字段、基础 URL、当前
  模块目录，以及旧 API 退役状态。
- 把 Settings → Account → **Developer & API** 从占位提示改为可操作页面：提供 API 文档、OpenAPI
  JSON、专用用户获取访问令牌的步骤和 curl 示例。（当时尚未发放长期 API Key；scoped API Token 已在
  第三轮实施，见下文。）
- 新增后端单测覆盖 OpenAPI 元数据、退役操作过滤、模块标签和现有门禁行为；现有
  `LegacyApiWriteProtectionFilterTest` 保持通过。

## 当前 API 覆盖边界

可用的内部 API 业务域（按 OpenAPI 标签）：

- Auth & account、Catalog & inventory、Pricing & promotions、Sales & checkout
- Registers & payments、Customers & accounts、Purchasing & suppliers、Reports & analytics
- AI & insights、Integrations & sync、Settings & configuration、Platform & public

仍由门禁返回 410 的主要功能域（不是本次文档变更造成的，而是现有原生账本边界）：

- legacy stocktake 列表/完整 CRUD、external stocktake 导入/导出、商品缺货写入、垃圾桶恢复
- 礼品卡发放/核销/导入写入、促销写入、通知读写、推送设备/票据模板/货架标签/厨房屏写入
- 未来成本/未来价格写入、限价写入、快捷菜单写入、安全事件、邮件日志、资源锁
- 客户合并/客户付款写入（对账单预览与客户导出已开放）；部分供应链写入（订单审核读取已开放，
  写入仍退役）；部分报表与门店寄存器路由

这些路由需要按域完成原生实现并经授权后再开放，不能仅从文档中删除或重新打开旧写入。

## 验证

本地聚焦后端测试（Java 21，Maven）：

```text
mvn -q "-Dtest=OpenApiConfigTest,ApiDocumentationTest,LegacyApiWriteProtectionFilterTest" test
```

截至 2026-12-18：通过。前端 `npx --no-install tsc --noEmit` 通过；`app/api-docs/page.tsx` 定向
ESLint 通过。

生产验证（2026-12-18，提交/运行版本 `e29f3d08a4098eca265805b26aad61e522eef20e`）：

- Demo 与 SKR 的 `/api/public/version` 均报告 frontend/backend 为 `e29f3d08`。
- 两店 `/api/openapi.json` 均为 OpenAPI 3.0.1，标题 `Orithos POS API`、版本 `1.0.0`、相对
  server `/`，337 个 path、437 个操作、437 个 summary、12 个带说明的标签和 `bearerAuth` 方案。
- 已退役路由（如 `GET /api/stocktakes`、`GET /api/webhooks`、`GET /api/gift-cards`、
  `GET /api/customers/export`、`POST /api/sales`）不再出现；`/api/products`、`POST /api/sales/checkout`
  和 `POST /api/sales/{id}/refunds` 等活跃路由仍出现。
- 两店 `/api-docs` 页面均已包含新的认证、响应信封、模块目录和旧 API 说明。

## 仍需完善

- OpenAPI 已为关键模型、通用字段和错误响应补充说明、枚举、示例与 schema；运行版本 `c9b488bd`
  的生产文档中 3401 个属性里 1521 个已有 description（44.7%），130 个有 example，其余生成式
  schema 仍在逐步补齐。
- 仍受门禁保护的功能域如果必须通过 API 提供，需要产品确定优先级并建设原生接口。
- Webhook 管理、签名、投递审计和 `product.*`、`inventory.adjusted`、`inventory.replaced`、
  `sale.completed`、`refund.completed`、`customer.created`、`customer.updated`、
  `customer.deleted`、`purchase.order.created`、`purchase.receipt.completed`、`webhook.test`
  事件已开放；其他业务事件仍待接入。
- scoped API Token 已建立；下一步仍需决定是否开放 OAuth2 / 外部 IdP、更细粒度 scope、配额计费，
  以及仍受门禁域的原生实现优先级。

## 稳定性与准确性复查（2026-12-18 第二轮）

对 Demo 和 SKR 同一份 OpenAPI 及 171 个 GET 操作做认证后的只读探测（含缺省参数和 `id=1`
探针）后，确认并修复以下问题：

- Spring MVC 必填 query 参数/header 缺失、参数类型错误、未知路径和错误 HTTP 方法此前会落入通用
  500。`GlobalExceptionHandler` 现在分别返回 400 / 404 / 405 / 415 等 4xx 响应，继续使用
  `{ code, message, data }` 信封。
- `GET /api/customer-payments` 在 `customerId`、`status` 为空时返回 503：PostgreSQL 无法推断
  `(? IS NULL OR ...)` 空参数类型。`CustomerPaymentMapper` 改用 MyBatis 动态条件后，空筛选、
  按客户和按状态均可查询。
- 门店域名的 `POST /api/auth/login` 由 Next.js BFF 处理，只设置 HttpOnly Cookie，不在 JSON 中返回
  `accessToken` / `refreshToken`；旧文档和设置页却宣称返回令牌。新增后端 JSON 接口
  `POST /api/auth/token`、`POST /api/auth/token/refresh` 和 `POST /api/auth/token/logout`，
  经现有 `/api/**` 代理访问，脚本可使用 Bearer；浏览器 Cookie 会话保持不变。
- OpenAPI 设置全局 `bearerAuth`，公共或使用服务令牌的操作显式标记 `security: []`；修正标签描述
  与通用方法摘要，并移除 14 个始终返回 HTTP 410 的 Shopfront / 样例数据操作。
- 浏览器登出及刷新失败时的 Cookie 清理此前只发出旧路径 `/api`、`/api/auth` 的过期指令：
  NextResponse 的 Cookie 存储按名称去重，`/` 上的 access/refresh Cookie 被覆盖而没有失效。
  现在追加旧路径的过期 `Set-Cookie`，同时清除当前 `/` 和旧路径，并新增 `server-auth.test.ts`
  覆盖该行为。
- 增加后端单测覆盖 4xx 映射、OpenAPI 安全声明、退役操作判定和摘要生成。

线上回归（2026-12-18，POS 提交/运行版本 `3e0566b3`，品牌站提交 `d321c75`）：

- Demo 与 SKR 的 `/api/public/version` 均报告前端/后端 `3e0566b3`。
- 两店 `/api/openapi.json` 与门店 `/openapi.json` 一致：OpenAPI 3.0.1、326 个 path、426 个操作、
  165 个 GET；全局 `bearerAuth` 生效，公共/服务令牌操作为 `security: []`；14 个总是返回 410 的
  操作已移除，同时新增 3 个 JSON 令牌操作。
- Demo 与 SKR 的 `POST /api/auth/token` 都返回 `accessToken` / `refreshToken`；Bearer 访问
  `/api/auth/me` 成功；`POST /api/auth/token/refresh` 轮换成功；`POST /api/auth/token/logout`
  后旧 access token 返回 401，旧 refresh token 返回业务码 `40103`。浏览器 `POST /api/auth/login`
  的 HttpOnly Cookie 会话仍可用；浏览器登出会同时过期当前 `/` 与旧 `/api`、`/api/auth` 路径的
  Cookie，之后 `/api/auth/me` 返回 401。跨店 token 返回 403（`40310`）。
- 认证后逐一探测两店 165 个 GET 操作：Demo 为 148 个 200、17 个 400；SKR 为 147 个 200、
  16 个 400、2 个 404；没有 401 / 403 / 410 / 429 / 5xx / 超时。400 来自缺必填参数或无效路径参数
  （现在返回 400 而不是 500），404 是指定的测试 ID 不存在。
- `GET /api/customer-payments` 在空筛选、按客户、按状态和客户+状态四种情况下都为 200；此前空
  筛选返回 503。
- 缺少必填 query 参数、缺少必填 header、无效 UUID 路径参数分别返回 400；未知认证路径返回 404；
  错误 HTTP 方法返回 405；公开的 `GET /api/public/subdomain-available?slug=demo` 返回 200。
- 品牌站 `/api-docs`、Demo/SKR 的 `Settings → Account → Developer & API` 都显示新的 JSON 令牌
  流程；品牌页在桌面和 390px 视口无横向溢出。

## scoped API Token 与速率限制（2026-12-18 第三轮）

面向长期集成的 scoped API Token 已落地，不再要求共享门店用户密码，也不复用已退役的
`/api/pos/v1` 令牌契约：

- **密钥与存储**：令牌格式为 `orithos_sk_<24 hex prefix>_<64 hex secret>`，由 32 字节强随机数生成；
  数据库只保存 prefix 与 SHA-256 哈希，创建响应是唯一一次展示完整令牌的时机。比较哈希使用
  constant-time（`MessageDigest.isEqual`）。
- **绑定范围**：令牌绑定创建时的 vendor、outlet 和创建用户；门店 host 必须与令牌 vendor 一致，
  跨店返回 403（`40310`）。创建用户被删除后令牌立即不可用；密码修改或角色变更不会改变令牌权限，
  因为令牌权限由自身 scope 决定，撤销由管理员显式执行。
- **模块 scope**：支持 `catalog`、`inventory`、`pricing`、`sales`、`registers`、`customers`、
  `purchasing`、`reports`、`ai`、`integrations`、`settings` 和 `identity`（2026-12-22 第四十四轮新增，
  覆盖 `users`/`roles`/`permissions`/`auth`/`account`）共 12 个模块、24 个 scope。每个模块提供
  `module:read` 与 `module:write`；write 包含 read。运行时按 `/api/<segment>` 的模块映射和 HTTP
  方法（GET/HEAD/OPTIONS 为读，其余为写）统一校验，未映射路径默认拒绝，避免新控制器绕过 scope。
- **边界（2026-12-22 第四十四轮更新）**：`/api/admin`、`/api/api-tokens`、`/api/platform`、
  `/api/tenant`、`/api/pos`、`/api/public` 段，以及 `/api/auth/work-context`、
  `/api/auth/change-password`、`/api/auth/logout`、`/api/auth/token/logout` 这 4 条登录生命周期路径
  仍为 session-only，API Token 返回 40302。`/api/users`、`/api/roles`、`/api/permissions`、
  `/api/auth/me`、`/api/account/stores` 等员工/身份接口改为 `identity:read`/`identity:write`；
  API Token 在已授权模块内按门店管理员权限执行（包括原先只允许管理员会话的
  `AdminAccess.requireAdmin()` 操作）。第三轮的原始边界记录保留在上文作为历史。
- **管理接口**：`GET /api/api-tokens/scopes`、`GET /api/api-tokens`、`POST /api/api-tokens`、
  `POST /api/api-tokens/{id}/revoke`、`GET /api/api-tokens/{id}/audit`。管理需要登录用户具备
  `settings.integrations`（管理员默认具备）；创建可设置 0–3650 天过期、单令牌每分钟/每日额度。
- **速率限制与配额**：Redis 按 vendor + token id 计数；默认 120 次/分钟、10,000 次/日，可通过
  `API_TOKEN_RATE_LIMIT_PER_MINUTE` / `API_TOKEN_DAILY_QUOTA` 调整，单令牌创建时可覆盖。超限返回
  HTTP 429、`Retry-After` 和 `{ code:42900, ... }` 信封；响应附带
  `X-RateLimit-Limit/Remaining`、`X-Daily-Quota-Limit/Remaining`。Redis 不可用时按可用性优先放行，
  并记录告警。
- **审计**：`api_access_token_audit` 记录创建、撤销、每次已认证请求、鉴权失败（prefix 命中时）、
  scope 拒绝和限流拒绝，包含 token id、vendor/outlet、动作、method、path、HTTP 状态、IP、
  correlation id 和耗时；默认保留 90 天（`API_TOKEN_AUDIT_RETENTION_DAYS`），由定时任务清理。
- **OpenAPI**：`bearerAuth` 现在同时描述用户会话令牌和 `orithos_sk_...` API Token；每个操作增加
  `x-api-token-scope` 或 `x-api-token-access`（`public` / `session-only` / `unavailable`）。
- **UI**：`Settings → Account → Developer & API` 增加令牌列表、创建（模块 scope、过期时间）、
  一次性令牌展示、撤销、最近使用时间和活动审计查看。
- **BFF 响应头**：门店域名的 Next catch-all 代理只转发白名单响应头。已将 `Retry-After`、
  `X-RateLimit-Limit/Remaining`、`X-Daily-Quota-Limit/Remaining` 加入白名单，否则通过门店域名
  调用时看不到限流头（生产验证时发现并修复）。

本地验证：

- 后端定向测试：codec、scope 映射、令牌创建参数校验、认证过滤链、权限边界和 OpenAPI 扩展通过。
- 使用临时 PostgreSQL 实例跑通创建 → 认证 → 请求审计 → 撤销 → 撤销后拒绝的真实 SQL 流程；
  临时数据库和测试程序均已删除。
- 本地完整 Spring Boot 上下文（临时 PostgreSQL 18 + Redis DB 15）通过
  `X-Orithos-Tenant-Slug` 的 store 上下文跑通：11 个 scope 组、创建 100 字符令牌、
  跨店 403（40310）、只读令牌写请求 403（40301）、用户/管理接口 403（40302）、
  2 次/分钟令牌的 200/200/429、撤销后 401、列表不含明文、审计含
  `created/auth_failed/request/scope_denied/revoked`。该验证还发现并修复了
  `AI_ENABLED=false` 时 `AiProperties` 缺失和 OpenAI 模型自动配置仍要求 API key 的启动问题；
  AI 开启和关闭两种模式均已本地启动成功。
- POS 前端 `next typegen`、`tsc --noEmit` 和定向 ESLint 通过。

线上验证（2026-12-18，POS 运行版本 `9b7f14a5`，品牌站 `f46c58e`；只读、令牌生命周期和限流边界）：

- 两店 OpenAPI 一致：331 个 path、432 个操作、168 个 GET；`x-api-token-scope` 325 个、
  `public` 50 个、`session-only` 57 个。
- 33/33 scoped token 检查通过：创建、GET products、只读令牌写拒绝 `403/40301`、users/auth/me/
  token management 拒绝 `403/40302`、跨店 `403/40310`、撤销后 401、列表不含明文、审计包含
  `created/request/scope_denied/revoked/auth_failed`、2 次/分钟令牌的 200/200/429 且存在
  `Retry-After`。
- 84/84 既有 API 健康回归通过；GET 扫描 Demo 为 151 个 200 + 17 个 400，SKR 为 150 个 200 +
  16 个 400 + 2 个 404；没有 5xx / 401 / 403 / 410 / 429 / 超时。
- 品牌站 `/api-docs` 与 Demo/SKR 的 `Settings → Account → Developer & API` 在 Playwright 中
  通过：scoped API token 表单、scope 组、限流字段、短会话令牌示例和桌面/390px 无横向溢出。
- 未对业务写接口做生产写入验证。

上线说明：首次发布时，另一个会话的约 58 分钟只读 PostgreSQL 分析查询持有 `sale_item` 读锁，
导致启动迁移等待、Hikari 连接池被等待中的 DDL 占用，登录和业务请求一度出现 503/超时。
在取消/终止该查询及其触发的重复 forecast 只读查询后迁移完成；token 表的幂等 DDL 在阻塞期间
已单独执行。服务随后恢复。建议后续为启动迁移增加 `lock_timeout`/重试或维护窗口，避免长查询
阻塞启动。

## 库存列表与盘点 Express 原生接口（2026-12-18 第四轮）

先检查当前 UI 的真实依赖，再决定开放范围：

- 库存列表页使用原生 `/api/products` 和 `/api/products` 分页导出；`/api/stock-list` 只被未被引用的
  `exportStockListCsv` 客户端包装引用。
- 盘点主流程 `/products?tab=stocktake` 使用 `/api/products/{id}/inventory`；`/api/stocktakes` 只被
  可达但未在当前导航中链接的 Express 页面，以及未被引用的 `NewStocktakeModal` 使用。
- 因此本轮不打开 legacy stocktake 列表/完整 CRUD，也不打开 external stocktake 的 import/export；
  只把 stock list 和已存在的 Express 盘点路径做成租户隔离的原生接口，避免把旧的未隔离控制器
  直接放行。

已启用（仍由 `LegacyApiWriteProtectionFilter` 精确放行，不是整段 prefix 放行）：

- `GET /api/stock-list`、`GET /api/stock-list/export`、`PATCH /api/stock-list/{id}`；需要
  `stock.products.view` / `stock.products.edit`，并按当前 vendor + outlet 过滤 product、outlet、
  category、price 和 inventory。PATCH 先验证 product 属于当前 vendor/outlet，再更新
  product_price 时 SQL 同时绑定 product_id、outlet_id 和 vendor_id。
- `POST /api/stocktakes/express`、`GET /api/stocktakes/{id}/express`、
  `GET /api/stocktakes/{id}/product-search`、`POST /api/stocktakes/{id}/scan`；需要
  `stock.stocktake`，stocktake、商品搜索、条码查找、库存读数和商品行都按当前 vendor + outlet
  查询。
- 两类接口都支持 scoped API Token：GET 使用 `inventory:read`，POST/PATCH 使用
  `inventory:write`；只读 token 对写请求返回 `403/40301`。
- 修复 legacy stocktake mapper 的既有类型问题：`display_expected`、`applied`、`scanned` 在
  PostgreSQL 中是 SMALLINT，插入/更新从 Boolean 改为 `CASE WHEN ... THEN 1 ELSE 0 END`，否则
  Express 盘点一启用就会返回 503（本轮本地启动时实际复现并修复）。
- 仍返回 410：`GET/POST /api/stocktakes`、`PUT /api/stocktakes/{id}`、`complete`/`apply` 等
  legacy CRUD，以及 `/api/external-stocktakes*`。它们需要独立的 native 设计，不能直接打开旧
  控制器。

本地验证（临时 PostgreSQL 18 + 完整 Spring Boot 上下文，AI disabled 启动）：

- stock list GET 返回当前门店商品、库存和价格；export 返回 CSV；PATCH 成功更新 name/price。
- Express 盘点 start、detail、product-search、按 productId scan、按条码 scan 均成功；商品行
  的 cost、expected count 和 actual count 正确。
- 只读 API Token 可读 stock-list/express，但 PATCH stock-list 与 scan 返回 `403/40301`；
  `inventory:write` token 可写且仍可读。
- `GET /api/stocktakes` 和 `GET /api/external-stocktakes` 仍为 410。
- 后端定向测试：StockListControllerScopeTest 4、StockListServiceScopeTest 6、
  StocktakeControllerScopeTest 4、StocktakeServiceScopeTest 9、
  LegacyApiWriteProtectionFilterTest 18、OpenApiConfigTest 4；全部通过。

线上验证（2026-12-18，运行版本 `f89072b6`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `f89072b6`；两店 OpenAPI 一致：
  338 个 path、439 个操作、172 个 GET；`x-api-token-scope` 332 个、`public` 50 个、
  `session-only` 57 个。新增 7 个 stock 操作均带 scope。
- Demo `GET /api/stock-list` 返回 11,565 个商品，SKR 返回 11,528 个；Demo 导出 CSV 为
  977,394 字节，content-type 为 `text/csv`。
- Demo 现有 Express 盘点 #1 的详情、product-search 均成功（搜索命中 20 个）；legacy
  `GET /api/stocktakes` 与 `GET /api/external-stocktakes` 仍为 410；无认证的 Express
  start/scan 返回 401，证明门禁已放行但认证仍被要求。
- `inventory:read` token 可读 stock-list 与 Express 详情，尝试 PATCH stock-list 和 scan 均返回
  `403/40301`；撤销后再次访问返回 401。
- 品牌站 `/api-docs` 已更新，明确 legacy stocktake session management 与 external stocktake
  import/export 仍是缺口。
- 仓库内 `.local/api-audit/verify_stock_native_api.py`：26/26 通过。
- 全量 GET 扫描（172 个 GET × 2 店）无 5xx/401/403/410/429；Demo 为 153×200、18×400 加 1 次
  `/api/suppliers` 连接中断，SKR 为 153×200、17×400、2×404；随后 `/api/suppliers` 连续 3 次
  复测均 200，确认是瞬时网络问题。

## 促销读取与类别写入隔离（2026-12-18 第五轮）

P1 的 webhook、礼品卡、促销三个域在生产库中目前都为空，促销页面已重定向到商品页；因此本轮先
选择风险最低的促销读取做原生接口，避免在未定义事件投递或余额/核销语义前开放 webhook 投递或
礼品卡写入。

- 启用 `GET /api/promotions`、`GET /api/promotions/{id}`，按当前 vendor + outlet 查询，要求
  `settings.view`，API Token 使用 `pricing:read`；促销写接口（POST/PUT/DELETE/activate/clone）
  仍返回 410。
- `/api/promotion-categories` 本来就未退役，但读写此前没有租户隔离；现在列表/详情按当前
  vendor + outlet 查询，读取要求 `settings.view`、写入要求 `settings.store`，API Token 分别使用
  `pricing:read`/`pricing:write`。
- 类别写入现在会写入当前 `outlet_id`；类别插入/更新中的 SMALLINT 布尔字段改为 CASE 1/0，避免
  PostgreSQL 类型错误。促销读取使用动态 SQL 组合可选条件，避免 null 参数类型推断问题。
- 促销、促销条件和促销类别的响应增加 `outletId`。

本地验证（临时 PostgreSQL 18 + 完整 Spring Boot 上下文，AI disabled 启动）：

- 定向测试：PromotionControllerScopeTest 4、PromotionCategoryControllerScopeTest 5、
  PromotionPersistenceScopeTest 3、SetupCatalogWritePermissionTest 1、
  LegacyApiWriteProtectionFilterTest 19、OpenApiConfigTest 4；全部通过。
- 促销列表只返回当前 outlet 的促销，active 布尔筛选可用；详情带条件；其他 outlet 的促销返回 null。
- 类别列表只返回当前 outlet；创建、更新、删除成功；outlet 2 的类别更新返回 40400。
- 促销写请求仍为 410。
- `pricing:read` token 可读促销、写类别返回 403/40301；`pricing:write` token 可写类别且可读促销。

线上验证（2026-12-18，运行版本 `b58b9be5`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `b58b9be5`；两店 OpenAPI 一致：
  340 个 path、441 个操作、174 个 GET；`x-api-token-scope` 334 个、`public` 50 个、
  `session-only` 57 个。新增促销读取使用 `pricing:read`，促销类别读写分别使用
  `pricing:read`/`pricing:write`。
- Demo/SKR 的 `GET /api/promotions` 均返回 0 条，`GET /api/promotion-categories` 均为空列表；
  促销详情读取正常，legacy `POST /api/promotions` 仍返回 410/41001。
- `pricing:read` token 可读促销和类别，POST 类别返回 `403/40301`；撤销后返回 401。
- 品牌站 `/api-docs` 已更新，写明 promotion definitions 可用、promotion write management 仍是缺口。
- 仓库内 `.local/api-audit/verify_promotion_api.py`：23/23 通过。

## 礼品卡读取与流水隔离（2026-12-18 第六轮）

- 启用 `GET /api/gift-cards`、`GET /api/gift-cards/{id}`、`GET /api/gift-cards/movements`；严格按
  当前 vendor + outlet 过滤，需要 `customers.gift_cards` 权限，API Token 使用 `customers:read`。
- 礼品卡写入、发放、核销/退款关联、导入，以及 `export`、`import-template` 仍返回 410；这些能力
  需要金额/幂等/审计设计后再开放。
- 读取只返回绑定当前 outlet 且 outlet 属于当前 vendor 的礼品卡和流水；`gift_card.outlet_id`
  为 NULL 的旧数据不进入原生读取。
- 列表支持 `code`、`redeemedExpiredOnly` 和分页；流水查询同时要求 `gift_card_movement.outlet_id`
  与 `gift_card.outlet_id` 都等于当前 outlet。后续如需跨门店消费历史，应单独设计披露范围。
- 已将 `outletId` 从礼品卡列表的原生查询参数中移除，门店范围只来自认证上下文。

本地验证（临时 PostgreSQL 18 + 完整 Spring Boot 上下文，AI disabled 启动）：

- 定向测试：GiftCardControllerScopeTest 5、GiftCardPersistenceScopeTest 2、
  LegacyApiWriteProtectionFilterTest 20、OpenApiConfigTest 4；全部通过。
- 种子数据包含 outlet 1 的 3 张卡和 outlet 2 的 1 张卡：outlet 1 列表返回 3 张，code 过滤返回
  1 张；`redeemedExpiredOnly=true` 返回已核销/已过期 2 张，false 返回未核销未过期 1 张。
- 当前 outlet 的详情成功，outlet 2 的详情返回 null；流水只返回 outlet 1 的 2 条，outlet 2 的
  流水不出现；`gift_card_movement` 响应包含 `giftCardCode`。
- `GET /api/gift-cards/export` 与 legacy 写入仍为 410；`customers:read` token 可读列表、详情和
  流水，`pricing:read` token 访问礼品卡返回 `403/40301`。

线上验证（2026-12-18，运行版本 `c4478528`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `c4478528`；两店 OpenAPI 一致：
  343 个 path、444 个操作、177 个 GET；`x-api-token-scope` 337 个、`public` 50 个、
  `session-only` 57 个。新增礼品卡读取使用 `customers:read`。
- Demo/SKR 的 `GET /api/gift-cards` 与 `GET /api/gift-cards/movements` 均为空列表，详情读取正常；
  `GET /api/gift-cards/export` 和 legacy 写入仍为 410/41001。
- `customers:read` token 可读列表、详情和流水；`pricing:read` token 访问礼品卡返回
  `403/40301`；撤销后返回 401。
- 品牌站 `/api-docs` 已更新，Customers 标签说明包含 gift cards，并写明 gift card issuance and
  redemption 仍是缺口。
- 仓库内 `.local/api-audit/verify_giftcard_api.py`：22/22 通过。

## Webhook 管理、签名与投递审计（2026-12-18 第七轮）

- 启用 `GET/POST /api/webhooks`、`DELETE /api/webhooks/{id}`、
  `GET /api/webhooks/{id}/deliveries`、`POST /api/webhooks/{id}/test`。
- 会话用户需要 `settings.integrations`；API Token 使用 `integrations:read` /
  `integrations:write`。API Token 只能查看和撤销自己创建的 webhook；会话管理员可管理当前 vendor
  的全部 webhook，会话创建的 webhook 以 `token_id=0` 表示。
- 创建时生成 `whsec_` 签名密钥，数据库只保存 SHA-256 hash 和 AES-GCM ciphertext，明文只在创建
  响应返回一次。加密 key 优先使用 `POS_API_WEBHOOK_ENCRYPTION_KEY` 或
  `TOKEN_ENCRYPTION_KEY`；两者都未配置时，从 `JWT_SECRET` 用带独立 label 的 HMAC-SHA256 派生，
  不与 JWT 签名密钥直接复用。
- 投递复用并补强 `PosApiWebhookService`：HTTPS-only、解析地址后拒绝私网/回环/链路本地地址、
  `X-Orithos-Signature` HMAC-SHA256、`X-Orithos-Event` 事件 ID、事件 ID 去重、最多 8 次重试、
  30 秒调度和 Delivery 状态记录。API Token 撤销或过期后不再投递；session-owned webhook 由管理员
  显式撤销。
- 事件发布目前覆盖 `product.created`、`product.updated`、`product.deleted`（在商品写接口成功后
  入队）和 `webhook.test`（`POST /api/webhooks/{id}/test`）。销售、支付、库存等其他业务事件尚未
  接入。
- legacy webhook 的详情、更新、activate/deactivate、regenerate-signature 路由仍返回 410。

本地验证（临时 PostgreSQL 18 + 完整 Spring Boot 上下文，AI disabled 启动）：

- 定向测试：WebhookControllerScopeTest 9、PosApiWebhookServiceTest 5、
  ProductControllerWebhookTest 3、ProductControllerInventoryScopeTest 10、
  ProductControllerPriceReviewTest 3、LegacyApiWriteProtectionFilterTest 21、
  OpenApiConfigTest 4、SetupCatalogWritePermissionTest 1；全部通过。
- 用 `integrations:write` API Token 创建 webhook，列表返回 1 条且不回显 secret；会话管理员也能
  列出；`integrations:read` Token 创建返回 `403/40301`；无认证返回 401。
- 创建商品生成了 `product.created` delivery，`webhook.test` 生成了第二条 delivery；配置的
  endpoint 为公开 HTTPS 地址，验证了入队路径。
- 数据库中 `secret_hash` 为 64 字符，`secret_ciphertext` 不含 `whsec_` 明文；撤销 API Token 后，
  管理员向该 webhook 发送测试事件返回 `40400`，webhook 行仍为 active；发送测试和投递调度查询都
  按 `api_access_token` 状态过滤。
- legacy `PUT /api/webhooks/{id}` 仍为 `410/41001`。

线上验证（2026-12-18，运行版本 `5e3925b0`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `5e3925b0`；两店 OpenAPI 一致：
  348 个 path、450 个操作、179 个 GET；`x-api-token-scope` 343 个、`public` 50 个、
  `session-only` 57 个。Webhook 的 GET/POST/DELETE/deliveries/test 均带对应 integrations scope；
  Integrations 标签说明包含 webhook registration/delivery。
- Demo/SKR 的 `GET /api/webhooks` 对管理员会话返回空列表；`GET /api/webhooks/1/deliveries` 在无
  webhook 时返回 `40400`；legacy `PUT /api/webhooks/1` 返回 `410/41001`；无认证返回 401。
- `integrations:read` token 可列出 webhook，POST 创建返回 `403/40301`；撤销后返回 401。
- 品牌站 `/api-docs` 已更新，写明 webhook registration/delivery，并注明 webhook delivery for sales,
  payment, and inventory events 仍是缺口。
- 仓库内 `.local/api-audit/verify_webhook_api.py`：22/22 通过。
- 生产验证未创建 webhook、未发送测试事件、未触发外部投递；创建、密钥加密存储、事件入队和 token
  状态过滤由本地完整上下文验证，签名与 SSRF 校验由单测覆盖。实际外部 HTTPS 成功投递和重试状态
  迁移未在本地验证。

## OpenAPI 字段说明、枚举、示例与错误响应（2026-12-18 第八轮）

- 新增统一 `ApiError` schema：`code`、`message`、可空 `data`，并说明业务失败可能返回 HTTP 200
  与非零 code。
- 新增组件响应 `DefaultError`、`BadRequest`、`Unauthorized`、`Forbidden`、`NotFound`、
  `Conflict`、`TooManyRequests`、`InternalError`。
  - 每个操作添加 `default` 错误响应。
  - 非公开操作添加 401/403；带 `x-api-token-scope` 的操作添加 429。
  - 429 响应声明 `Retry-After`、`X-RateLimit-Limit`、`X-RateLimit-Remaining`、
    `X-Daily-Quota-Limit`、`X-Daily-Quota-Remaining` 响应头。
- 为关键模型补充字段级 `@Schema`、枚举和示例：Product/ProductPrice/ProductBarcode/
  ProductInventory、GiftCard/GiftCardMovement、Promotion/PromotionCriteria/PromotionCategory、
  StockListRow、ApiTokenView/ApiTokenAuditEntry/ApiTokenService.Created/ApiTokenController.CreateRequest、
  ApiScopeCatalog.Module/ScopeGroup、Webhook 注册/投递/测试模型。
- 对全部组件 schema 的通用字段（id、name、status、type、code、message、vendorId、outletId、
  时间戳、active、quantity、price、cost、total、page、size、items、data、API Token 与 Webhook 常见字段）
  增加 fallback description；不覆盖已有说明。
- 新增唯一 schema 名称，修复 `Created`/`CreateRequest` 名称冲突：
  `ApiTokenCreated`、`WebhookRegistrationCreated`、`ApiTokenCreateRequest`、
  `WebhookRegistrationRequest`。

本地生成的 OpenAPI（当前分支 449 个操作）：

- 591 个 schema、3314 个属性；1243 个属性有 description（37.5%），43 个有 example。
- 关键模型字段覆盖：Product 37/37、GiftCard 8/8、Promotion 13/13、StockListRow 11/11、
  ApiTokenView 11/11；Product.status 等字段带 enum 与 example。
- 449 个操作都有 `default`；398 个非公开操作有 401/403；341 个带 scope 的操作有 429。
- 本地生成结果与生产操作数存在差异（生产 450 个操作），线上部署后以生产文档为准。

测试：OpenApiConfigTest 4、OpenApiModelDocumentationTest 2、ApiDocumentationTest 2，以及
API Token/Webhook 相关定向测试通过。

线上验证（2026-12-18，运行版本 `3b2887f4`）：

- Demo/SKR OpenAPI 一致：349 个 path、451 个操作；598 个 schema、3373 个属性；1248 个属性有
  description（37.0%），43 个有 example；51 个 public 操作、343 个带 scope 操作。
- 451 个操作都有 `default` 错误响应；非公开操作都有 401/403；343 个带 scope 操作都有 429；
  public 操作不声明 401/403；`default` 均引用共享 `DefaultError`。
- 8 个组件错误响应、`TooManyRequests` 配额响应头、`ApiError` schema 均存在。
- Product 37/37、GiftCard 8/8、Promotion 13/13、StockListRow 11/11、ApiTokenView 11/11
  字段均有说明；Product.status 带 enum 与 example；四个去重 schema 名称存在。
- 品牌站 `/api-docs` 已更新，说明 OpenAPI 包含字段说明、枚举、示例、错误信封和配额响应头。
- 仓库内 `.local/api-audit/verify_openapi_docs.py`：23/23 通过。

## Webhook 库存事件扩展（2026-12-18 第九轮）

- `ProductController` 在库存调整成功后发布 `inventory.adjusted`，payload 包含
  `productId`、`outletId`、`delta` 和当前 vendor 范围内的 `inventory` 行。
- 库存替换（`PUT /api/products/{id}/inventory`）成功后发布 `inventory.replaced`，payload 包含
  `productId` 和替换后的 `inventory` 行；该方法在事务内写入库存，事件入队行在事务提交后才对投递
  调度可见。
- `inventory` 行来自 `ProductMapper.findInventoryByProductId`，沿用现有 vendor/outlet 范围。
- 事件订阅仍只对 active webhook 生效；API Token 撤销/过期后不投递，session-owned webhook 由管理员
  显式撤销。`product.created`/`product.updated`/`product.deleted` 和 `webhook.test` 事件保持不变。
- 销售和支付事件尚未接入。

本地验证（临时 PostgreSQL 18 + 完整 Spring Boot 上下文）：

- 定向测试：ProductControllerWebhookTest 5、ProductControllerInventoryScopeTest 10、
  ProductControllerPriceReviewTest 3、PosApiWebhookServiceTest 5；全部通过。
- 创建订阅 `inventory.adjusted`/`inventory.replaced` 的 webhook 后，创建商品、调整库存 +5、
  替换库存为 10；Delivery 审计返回 2 条，eventType 为 `inventory.replaced` 和
  `inventory.adjusted`。由于未订阅 `product.created`，该事件未入队。

线上验证（2026-12-18，运行版本 `f17792a5`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `f17792a5`；OpenAPI 保持
  349 个 path、451 个操作；Webhook 管理路径、integrations scope 和错误响应 schema 均未回退。
- Webhook 管理专项验证 22/22 通过；OpenAPI 文档验证 23/23 通过。
- 品牌站 `/api-docs` 已更新，剩余缺口改为 `webhook delivery for sales and payment events`。
- 生产没有执行库存写入，因此 `inventory.adjusted`/`inventory.replaced` 的实际线上入队未验证；
  本地完整上下文已验证两种事件各生成 delivery，事件类型正确。

## Webhook 销售与退款事件扩展（2026-12-18 第十轮）

- `POST /api/sales/checkout` 在结账服务成功返回且 `completed=true` 时发布 `sale.completed`；
  部分付款或未完成 tender 不发布。payload 包含 `saleId`、`invoiceId`、`status`、`outletId`、
  `totalPrice`、`totalTax`、`tenderType`、`paymentMethod`、`amountDue`、`gst`、`completed`。
- `POST /api/sales/{id}/refunds` 在退款服务返回后发布 `refund.completed`；payload 包含
  `refundSaleId`、`originalSaleId`、`invoiceId`、`amount`、`gst`、`cashPaid`、`reason`、`outletId`。
- 幂等重放：
  - `PosApiWebhookService.publish` 新增可传入 eventId 的重载；三参数版本仍随机生成 eventId。
  - checkout 使用 `sale.completed + vendorId + saleId`，refund 使用 `refund.completed + vendorId +
    refundSaleId` 派生稳定 UUID；重复请求命中 `(webhook_id,event_id)` 唯一约束，不会产生重复
    Delivery。
- 结账/退款服务调用返回后再发布事件，事件行不会早于业务事务提交；原有
  `product.*`、`inventory.*`、`webhook.test` 事件保持不变。
- 测试：SaleControllerWebhookTest 4、SaleControllerWriteSurfaceTest 1、CheckoutServiceFlowTest 13、
  RefundServiceTest 5、PosApiWebhookServiceTest 6；全部通过。
- 尚未用本地完整结账流程验证 delivery 入队；生产只读验证也无法触发结账写入。现有验证覆盖
  控制器事件发布条件、payload、稳定 eventId 与底层 webhook 服务。

线上验证（2026-12-18，运行版本 `168d205e`）：

- Demo/SKR 的 `/api/public/version` 均报告 frontend/backend 为 `168d205e`；OpenAPI 保持
  349 个 path、451 个操作；Webhook 管理路径、scope 和错误响应 schema 均未回退。
- Webhook 管理专项验证 22/22 通过；OpenAPI 文档验证 23/23 通过。
- 品牌站 `/api-docs` 的剩余缺口已改为 `additional webhook event types`，不再列出 sales/payment。
- 生产未执行 checkout/refund 写入，因此 `sale.completed`/`refund.completed` 的线上入队未验证；
  控制器发布条件、payload、稳定 eventId 由单测覆盖，底层 webhook 投递机制沿用已验证路径。

## OpenAPI 客户与销售模型字段补充（2026-12-18 第十一轮）

- 为客户与销售域补充字段级说明、示例和枚举：
  - CustomerDetail、Customer、CustomerGroup
  - CustomerPayment、CustomerPaymentAllocation
  - Sale、SaleItem、SalePayment
  - CheckoutResponse、RefundResponse
- Sale.status 声明 `PENDING`、`ACTIVE`、`PARKED`、`COMPLETED`、`VOIDED`、`REFUNDED`；
  CustomerPayment.status 声明 `COMPLETED`、`VOIDED`，并附带示例。
- CheckoutResponse.sale 以组件引用 `Sale` 提供嵌套结构；验证脚本将纯 `$ref` 属性按引用目标
  组件计数。SalePayment 当前未作为独立 schema 被公开操作引用，但其字段注解已补齐。
- 测试：OpenApiConfigTest 4、OpenApiModelDocumentationTest 2、ApiDocumentationTest 2。

线上验证（2026-12-18，运行版本 `a83bcaba`）：

- Demo/SKR 的 `/api/public/version` 均为 `a83bcaba`；OpenAPI 保持 349 个 path、451 个操作。
- 598 个 schema、3373 个属性；1396 个属性有 description（41.4%），74 个有 example。
- CustomerDetail 46/46、Customer 22/22、Sale 26/26、SaleItem 19/19、CustomerPayment 16/16、
  CheckoutResponse 15/15 字段均有文档；Sale/CustomerPayment 状态枚举与示例存在。
- OpenAPI 验证 31/31 通过；Webhook 管理回归验证 22/22 通过；错误响应、scope 和退役路由
  过滤保持通过。
- 品牌站无需改动；`/api-docs` 已说明 OpenAPI 字段说明能力。

## 批量改价原生 API（2026-12-18 第十二轮）

- 开放 `GET /api/bulk-price-edit` 与 `PATCH /api/bulk-price-edit/prices`；其余
  `/api/bulk-price-edit*` 路由仍返回 410。
- 会话权限：读取需要 `stock.products.view`，写入需要 `stock.products.edit`；API Token 使用
  `pricing:read` / `pricing:write`。
- 查询与写入按当前 vendor+outlet 过滤 `product`、`product_inventory`、`product_price` 和首条价格
  的 price set；产品列表、库存聚合和价格行均只取当前 outlet。
- 更新时校验产品属于当前 vendor/outlet，且选中 `priceId` 的行必须匹配产品、outlet 和 quantity；
  未传 `priceId` 时按 product+outlet+quantity 查找。数量不匹配返回 `40900`。修改成功写入
  `product_revision`（action `UPDATED`、summary `Updated Price (qty N)`）。
- 控制器覆写 query 的 `vendorId`/`outletId`，忽略客户端传入值；查询对象中的这两个字段标记为
  隐藏，不作为公开筛选参数。

本地验证（临时 PostgreSQL 18）：

- 种子数据包含 vendor 1 的 outlet 1/2 和 vendor 999 的 outlet 3。`pricing:read` token 只看到
  outlet 1 的 1 个产品；同 token PATCH 返回 `40301`。
- `pricing:write` PATCH 成功将 product 901 的价格更新为 12.50；outlet 2 与 vendor 999 的价格
  行保持 20.00/30.00；跨 outlet 产品返回 `40400`，quantity 不匹配返回 `40900`。
- legacy `POST /api/bulk-price-edit` 返回 `410/41001`；产品修订记录出现
  `Updated Price (qty 1)`。
- 测试：BulkPriceEditServiceTest 5、BulkPriceEditControllerScopeTest 2、
  LegacyApiWriteProtectionFilterTest 22、OpenApiConfigTest 4、OpenApiModelDocumentationTest 2、
  ApiDocumentationTest 2；全部通过。

线上只读验证（2026-12-18，运行版本 `6c63ca09`）：

- Demo/SKR OpenAPI 一致：351 个 path、453 个操作；598 个 schema、3373 个属性；1407 个属性有
  description（41.7%），81 个有 example；`GET /api/bulk-price-edit` 为 `pricing:read`，
  `PATCH /api/bulk-price-edit/prices` 为 `pricing:write`。
- Demo admin/`pricing:read` token 均能列出 11565 条；SKR 为 11528 条；read token PATCH 返回
  `403/40301`；legacy POST 返回 `410/41001`；未认证返回 401。
- 品牌站已更新为 `future price and cost changes`，不再列出 bulk price changes。
- 验证脚本：`verify_bulk_price_api.py` 12/12、`verify_openapi_docs.py` 34/34、
  `verify_webhook_api.py` 22/22。
- 生产未执行价格写入；写入、审计和跨 outlet 拒绝由本地完整上下文验证。

- 已知后续：第十三、十四轮已加固产品主 CRUD、子资源、库存、条码可用性和标签/供应商校验；
  剩余产品库存汇总（`stockQuantity`）和其他调用产品写入的后台服务。

## 产品目录 outlet 隔离加固（2026-12-18 第十三轮）

- `Product` 增加只读 `outletId`；产品 INSERT 写入当前 `outlet_id`。`ProductService.create`
  强制使用当前 vendor/outlet，并改为按 outlet 检查商品名称唯一性。
- 产品更新/删除/批量删除/合并使用当前 vendor+outlet 查询；越界产品返回 `40400`。
- 产品详情、成本来源、活动、销售/采购/调拨记录、库存日志和修订历史均先验证产品属于当前 outlet。
- 产品子资源写接口均先验证产品归属：
  - 条码、标签、供应商关联写入时使用产品自身的 `outlet_id`。
  - 条码删除限定 product_id；产品价格读写全部按当前 outlet 过滤。
  - 竞争价删除先解析所属产品，再验证当前 outlet。
- 本地完整上下文验证：
  - 种子数据包含 vendor 1 的 outlet 1/2 和 vendor 999 的 outlet 3；`catalog:write` token
    无法读取、更新或改价/加条码到 outlet 2 的产品。
  - 产品 901 的列表只返回 outlet 1 的价格 10，不返回 outlet 2 的隐藏价格 11；更新后 outlet 1
    为 12.34，outlet 2 仍为 11.00。
  - 新产品创建返回 `outletId=1`；名称与 outlet 2 已有产品同名仍可创建（名称唯一性已按 outlet）；
    条码、标签、供应商子表行的 `outlet_id` 均为 1。
- 测试：ProductServiceScopeTest 3、ProductControllerRelationScopeTest 5、
  ProductControllerInventoryScopeTest 10、ProductControllerWebhookTest 5、
  ProductControllerPriceReviewTest 3、OpenApiModelDocumentationTest 2；以及产品/发票扫描/库存列表/
  AI 命令/产品导入的相邻回归测试通过。

线上只读验证（2026-12-18，运行版本 `ac8ed2b4`）：

- Demo/SKR 运行版本一致；Demo 产品 22680、SKR 产品 22645。
- 两店的 `catalog:read` token 能读取自己的产品详情和价格；读取另一店产品详情返回空数据；
  读取另一店的 `/prices` 与 `/revisions` 返回 `40400`；未认证返回 401。
- `verify_product_scope_api.py` 14/14、`verify_openapi_docs.py` 34/34、
  `verify_webhook_api.py` 22/22 通过。
- OpenAPI：351 个 path、453 个操作、598 个 schema、3374 个属性；1408 个有 description
  （41.7%），81 个有 example；Product 38/38 字段有说明。
- 生产未执行产品写入；创建、更新、子资源归属和跨 outlet 拒绝由本地完整上下文验证。

- 当时仍需继续：库存 adjust/list/set 端点、条码可用性和标签/供应商子 ID 校验；这些已在第十四轮
  收口。剩余产品库存汇总（`stockQuantity`）和其他后台调用方。

## 产品库存与关系子资源 outlet 收口（2026-12-18 第十四轮）

- 产品库存接口改为按当前 outlet：
  - `GET /api/products/{id}/inventory` 只返回当前 outlet 的一行。
  - `POST /api/products/{id}/adjust-inventory` 的 body `outletId` 必须是当前 outlet。
  - `PUT /api/products/{id}/inventory` 的行 `outletId` 必须是当前 outlet。
  - 库存事件的 `inventory` payload 也只包含当前 outlet 行。
- 条码可用性检查改为当前 outlet 范围，新增
  `ProductMapper.findProductIdByBarcodeForOutlet`；不再使用全库条码所有者查询。
- 标签/供应商关联插入改为 `JOIN` 当前 outlet 的 tag/supplier 且 `deleted_at IS NULL`；找不到时
  控制器返回 `40400`，批量替换在事务中回滚。

本地完整上下文验证（临时 PostgreSQL 18）：

- 种子数据：vendor 1 的 outlet 1/2、vendor 999 的 outlet 3；product 901/902/903；
  inventory `901:1=5`、`901:2=7`、`902:2=9`；barcode `4006381333931` 属于 product 902/outlet 2；
  tag 7001/7002、supplier 8001/8002 分属 outlet 1/2。
- `catalog:write` token：
  - 读取 product 901 inventory 只得到 `1:5`；跨 outlet 读取 product 902 inventory 返回 `40400`。
  - adjust/set 传 outlet 2 返回 `40400`；当前 outlet adjust 成功，set 后为 `1:8`，outlet 2 仍为
    `7`。
  - 检查 outlet 2 的条码 `available=true`；把同条码关联到 product 901 成功，数据库出现
    `901/outlet 1` 与 `902/outlet 2` 两行。
  - 关联 outlet 2 的 tag/supplier 返回 `40400`；outlet 1 的 tag/supplier 成功；子表
    `outlet_id` 正确。
- 测试：ProductControllerInventoryScopeTest 10、ProductControllerRelationScopeTest 7、
  ProductControllerWebhookTest 5、ProductServiceScopeTest 4、ProductControllerPriceReviewTest 3；
  全部通过。

线上只读验证（2026-12-18，运行版本 `01d1e3e9`）：

- 两店 `catalog:read` token 均可读取自己的产品详情、价格和当前 outlet 库存；读取另一店产品详情
  返回空数据，`/prices`、`/revisions`、`/inventory` 返回 `40400`。
- `verify_product_scope_api.py` 18/18、`verify_openapi_docs.py` 34/34、
  `verify_webhook_api.py` 22/22、`verify_bulk_price_api.py` 12/12 通过。
- OpenAPI 保持 351 个 path、453 个操作、598 个 schema、3374 个属性；1408 个有 description
  （41.7%），81 个有 example。
- 生产未执行产品、库存、条码或关系写入；写入路径由本地完整上下文验证。

- 当时剩余：产品详情的 `stockQuantity` 仍按 vendor 范围汇总（列表查询已按 `p.outlet_id`），已在
  第十五轮收口；其他产品写入调用方/后台服务需继续审计。

## 产品详情库存汇总与分类关联写入 outlet 收口（2026-12-18 第十五轮）

- 产品详情的 `stockQuantity` 改为当前 outlet 汇总：`ProductController.enrichProduct` 改用新增的
  `ProductMapper.sumInventoryByProductIdForOutlet(productId, vendorId, outletId)`；SQL 同时约束
  `o.id = #{outletId}` 和 `o.vendor_id = #{vendorId}`。不再使用的 vendor 范围
  `sumInventoryByProductId` 与 `findInventoryByProductId` 已移除。`Product.stockQuantity` 的
  OpenAPI 描述同步改为当前 outlet 的 on-hand 数量。产品列表的 `inventoryJoin` 原本已按
  `p.outlet_id` 汇总。
- 分类关联产品 `PUT /api/classifications/{type}/{id}/products` 现在先校验所有 productId 属于
  当前 outlet 且未删除；任一不属于时返回 `40410`，不执行任何清空或写入。
- 品牌/类别/家族的清空和赋值 SQL 增加 `outlet_id` 限制；标签清空只删除当前 outlet 产品的关联；
  标签批量插入从当前 outlet 产品选择，并写入 `outlet_id`。

本地完整上下文验证（临时 PostgreSQL 18，admin 会话 + outlet 1/2）：

- 在 outlet 1 创建 product 1、outlet 2 创建 product 2；用 outlet 1 token 把两者一起提交给
  brand/tag 关联均返回 `40410`，数据库中未写入。
- 仅提交 product 1 时 brand 关联成功，product 2 的 `brand_id` 仍为空；tag 关联行为
  `product 1/outlet 1`。
- `product_inventory` 同时存在 `1:5` 与 `2:7` 两行时，`GET /api/products/1` 和产品列表的
  `stockQuantity` 均为 `5`，不再返回 vendor 汇总 `12`。
- 验证脚本 13/13 通过；结束后已停止临时 PostgreSQL、删除测试数据目录并清理临时 Redis 库。

测试：ClassificationServiceTest 7、ProductControllerInventoryScopeTest 11、
ProductControllerRelationScopeTest 7、ProductControllerWebhookTest 5、ProductServiceScopeTest 4、
ProductControllerPriceReviewTest 3，全部通过。

生产未执行写入；本轮写入验证仅使用本地临时数据库。剩余：其他后台/内部产品写入调用方仍需
继续审计（包括 AI 命令、发票扫描、采购/收货，以及分类的更新/删除路径；其中 AI 命令、
采购/收货和分类更新/删除已在第十六轮处理）。

线上只读验证（2026-12-18，运行版本 `98ad4445`）：

- Demo 与 SKR 的 `/api/public/version` 均报告 frontend/backend 为 `98ad4445`；两店
  `catalog:read` token 可分别读取自己的产品列表、详情和当前 outlet 库存。
- 两店 OpenAPI 中的 `Product.stockQuantity` 描述为
  `On-hand quantity for the product's outlet.`，示例为 `5`；两店 OpenAPI 内容一致。
- Demo 产品 22114 的详情 `stockQuantity=164.0`、当前 outlet 库存合计 `164.0`；SKR 产品 11129
  的详情与库存均为 `164.0`。
- `verify_product_scope_api.py` 18/18、`verify_openapi_docs.py` 34/34、
  `verify_catalog_assoc_api.py` 8/8 通过。
- OpenAPI 当前为 352 个 path、454 个操作、600 个 schema、3392 个属性；1412 个有 description
  （41.6%），82 个有 example。操作与 schema 数量的增加来自并行合并的补货改动。
- 生产只读数据库核对发现 34 个产品存在跨 outlet 库存行，但非当前 outlet 的数量均为 `0`，
  因此当前生产数据不会出现 vendor 汇总与当前 outlet 汇总的数值差异；非零跨 outlet 差异由
  本地完整上下文验证。
- 生产未执行产品、库存、分类关联或价格写入；本轮只读验证创建并撤销了临时 `catalog:read`
  API Token。

## AI 命令、采购收货与分类写路径 outlet 收口（2026-12-18 第十六轮）

- AI 命令：
  - 解析后、写入 preview 前校验已解析的 product/customer ID 属于当前 vendor/outlet；商品使用
    `findByIdAndOutlet`，客户使用 `CustomerService.getDetail`。不属于时返回 `40422` / `40410`，
    不写入 `ai_command_draft`。
  - 确认执行时，商品改名使用当前 outlet 的查找与更新；改价读取 `findPricesForOutlet`，默认价目行
    使用 `findDefaultPriceIdForOutlet`，写入使用 `updatePriceByIdForOutlet`；价格缺失或并发变化记为
    `STALE`。
  - 确定性客户名称查询改为按 vendor + 当前 outlet 过滤；客户预览和更新使用
    `CustomerService.getDetail` / `update` 的 outlet 校验；移除 `AiCommandService` 对未限定范围
    `CustomerMapper` 的依赖。
- 采购/收货：
  - 创建采购订单行、直接供应商发票接收行，以及采购订单收货校验产品时，统一使用
    `ProductMapper.findByIdAndOutlet(productId, vendorId, orderOutletId)`；不再接受同一 vendor
    其他 outlet 的产品。
- 分类更新/删除：
  - `PUT /api/classifications/{type}/{id}` 与 `DELETE /api/classifications/{type}/{id}` 改用带
    当前 outlet 的 `ClassificationMapper.update` / `softDelete`；分类行属于其他 outlet 时返回
    `40401`，不再修改或软删共享行。产品关联仍按第十五轮方式只操作当前 outlet 产品。

测试：ClassificationServiceTest 10、AiCommandProductScopeTest 6、OrderServiceProductScopeTest 2、
PurchaseReceiptServiceTest 10、OrderServiceTenantScopeTest 1、AiCommandParserTest 5、
AiCommandRepositoryTest 2、AiCommandReplenishmentPreviewTest 3，共 39 个定向测试通过。

生产只读数据库检查（2026-12-18，未执行写入）：

- `order_product` 与 `product.outlet_id` 不一致的行数为 0；没有开放采购订单存在跨 outlet 产品行。
- 存在 23 个 SKR（vendor 55/outlet 87）产品引用 vendor 1/outlet 1 的类别行，以及 29 个
  `product_tag` 关联引用 vendor 1/outlet 1 的标签行。这些是既有跨 vendor 分类引用；分类更新/删除
  收紧后，SKR 不能再通过分类接口修改这些父行。分类可见性与引用清理仍需后续决定。
- 直接发票接收的 `InvoiceScanService.saveClassic` 仍是私有且不可达的遗留路径（公开 `save` 固定
  返回 `50101`）；若未来恢复，必须改为按目标 outlet 校验产品。
- 其他后台/回填写入路径仍需继续审计。

线上只读验证（2026-12-18，运行版本 `05272439`）：

- Demo 与 SKR 的 `/api/public/version` 均报告 frontend/backend 为 `05272439`。
- `verify_product_scope_api.py` 18/18、`verify_openapi_docs.py` 34/34、`verify_catalog_assoc_api.py`
  8/8 通过；现有产品详情、价格、库存与 OpenAPI 读路径未回归。
- OpenAPI 仍为 352 个 path、454 个操作、600 个 schema、3392 个属性；1412 个有 description
  （41.6%），82 个有 example。
- 生产未执行 AI 命令、采购/收货或分类写入，因此这些拒绝路径由 39 个定向测试和只读数据库检查
  覆盖；线上只读验证创建并撤销了临时 `catalog:read` API Token。

## 设置目录 API 的 outlet 范围收紧（2026-12-18 第十七轮）

以下六个设置页使用的 API 虽然在运行时门禁之外，但此前没有 outlet 过滤；本轮按当前登录 outlet
收紧读取、写入和克隆路径：

- `/api/barcode-templates`
- `/api/receipts`
- `/api/statements`
- `/api/transferees`
- `/api/customer-displays`
- `/api/price-sets`

具体变化：

- 列表查询和详情查询只返回当前 outlet 的行；通过其他 outlet 的 ID 读取、更新、删除或克隆时返回
  `404`。
- 创建时忽略客户端提交的 `outletId` 并写入当前 outlet；更新时只匹配当前 outlet 的行。
- `statements` 的默认行按 outlet 分别创建；SKR 不会再看到或复用 Demo 的默认 statement。
- `price-sets` 的 `parentId` 必须是当前 outlet 的 price set；跨 outlet 父级返回
  `40400`。
- `CustomerStatementService` 解析 statement 模板时也传入当前 outlet。
- 六个模型增加只读 `outletId` 字段及 OpenAPI 描述。写入接口继续要求 `settings.store`。API Token
  沿用现有模块映射：`barcode-templates`、`receipts`、`transferees`、`customer-displays` 使用
  `settings:read`/`settings:write`；`statements` 使用 `customers:read`/`customers:write`；
  `price-sets` 使用 `pricing:read`/`pricing:write`。

上线前只读数据库检查（2026-12-18）：

- `statement` 仅有 1 行，属于 outlet 1；`barcode_template`、`receipt`、`transferee`、
  `customer_display`、`price_set` 当前为空。
- 因此本改动在现有数据的直接影响是 SKR 首次读取 statements 时会创建自己的默认行；其他目录在
  两店均为空，不存在需要迁移的历史 outlet 数据。

测试：SettingsCatalogScopeTest 6、SetupCatalogOutletScopeTest 3、
SetupCatalogWritePermissionTest 1 通过；设置/客户对账单相关回归集合通过。

线上只读验证（2026-12-18，运行版本 `d4855551`）：

- Demo 与 SKR 的 `/api/public/version` 均报告 frontend/backend 为 `d4855551`。
- `verify_settings_scope_api.py` 22/22 通过：六个模型的 `outletId` 已在 OpenAPI 中说明；持有
  `settings:read`、`pricing:read`、`customers:read` 的临时 token 在两店可读取五个目录列表；
  Demo 的 statement 列表只有 outlet 1 的一行且详情可读；SKR 读取 Demo 的 statement id 1 返回
  `404/40400`。
- `verify_product_scope_api.py` 18/18、`verify_openapi_docs.py` 34/34、
  `verify_catalog_assoc_api.py` 8/8 通过。
- OpenAPI 为 352 个 path、454 个操作、600 个 schema、3398 个属性；1418 个有 description
  （41.7%），88 个有 example。新增的 6 个 `outletId` 属性均有说明和示例。
- 生产未执行目录写入或业务写入，也未调用会为 SKR 自动创建默认 statement 的 statements 列表；
  只读验证只创建并撤销了临时 API Token。

## 客户与采购 Webhook 事件（2026-12-18 第十八轮）

- `CustomerController` 的创建、更新、删除成功后发布 `customer.created`、`customer.updated`、
  `customer.deleted`。payload 不包含联系方式，只包含 `customerId`、`name`（创建/更新）和
  `outletId`。创建/删除事件使用 vendor + customerId 的稳定 eventId；更新使用随机 eventId。
- `OrderController.create` 成功后发布 `purchase.order.created`，payload 包含 `orderId`、`type`、
  `status`、`outletId`、`supplierId`、`invoiceNumber`、`orderDate` 和 `totalCost`。
- `OrderController.receiveLines` 在收货结果 `replayed=false` 时发布 `purchase.receipt.completed`，
  payload 包含 `receiptId`、`orderId`、`status`、`outletId` 和 `receivedAt`；幂等重放不重复发布。
  事件 ID 按 vendor + receiptId 稳定生成。
- `WebhookController` 的订阅事件说明列出当前已发布事件；具体订阅仍由调用方选择。

测试：CustomerControllerWebhookTest 3、OrderControllerWebhookTest 3、PosApiWebhookServiceTest 6、
PurchaseReceiptServiceTest 10、OrderControllerNativeWriteGateTest 2、WebhookControllerScopeTest 9、
OpenApiConfigTest 4 通过。

线上只读验证（2026-12-18，运行版本 `ed9db6fe`）：

- Demo 与 SKR 的 `/api/public/version` 均报告 frontend/backend 为 `ed9db6fe`。
- 生产 OpenAPI 的 `WebhookRegistrationRequest.events` 说明包含新增的 `customer.created`、
  `customer.updated`、`customer.deleted`、`purchase.order.created`、`purchase.receipt.completed`
  及既有事件；`/api/customers`、`/api/orders`、`/api/orders/{id}/receipts` 操作仍在。
- 无认证访问 `/api/webhooks` 仍返回 `401`。
- `verify_product_scope_api.py` 18/18、`verify_openapi_docs.py` 34/34 通过；OpenAPI 保持
  352 个 path、454 个操作、600 个 schema、3398 个属性，1418 个有 description（41.7%），
  88 个有 example。
- 生产未执行客户或采购写入，也未执行 webhook 注册/投递写入；事件发布条件、payload 和稳定
  eventId 由单测覆盖。

## 未来价格与成本只读列表（2026-12-18 第十九轮）

按先只读后写入的原则开放两个 P2 管理工具的列表读取：

- `GET /api/future-prices`
- `GET /api/future-costs`

实现要点：

- 两个列表都要求 `stock.products.view`，并只查询当前 vendor/outlet；`productId` 仍可作为可选
  过滤条件。页码/大小归一化为 `page >= 1`、`1 <= size <= 200`。
- API Token 沿用现有 `pricing:read` 模块映射；`pricing:write` 不能绕过写入门禁。
- `FuturePrice` 与 `FutureCost` 增加只读 `outletId` 字段及 OpenAPI 说明。
- 对应的 `POST`、`DELETE` 和 `/apply` 写入路由继续由 `LegacyApiPolicy` 返回 410；本轮没有
  恢复未来价格/成本写入。

上线前只读数据库检查（2026-12-18）：`future_price` 与 `future_cost` 两表当前均为空，因此读取
开放不涉及现有记录回填。

测试：FuturePriceCostScopeTest 5、LegacyApiWriteProtectionFilterTest 23、OpenApiConfigTest 4 通过。

上线验证中发现并修复：首次上线的 `25353725` 在 `productId` 为空时返回
`503/50320`，原因是 PostgreSQL 无法推断 `(#{productId} IS NULL OR product_id = #{productId})`
中绑定参数的类型。`b8603c76` 改为 MyBatis `<if test="productId != null">` 动态拼接过滤条件，
并补强 SQL 断言后重新部署。

线上只读验证（2026-12-18，运行版本 `b8603c76`）：

- Demo 与 SKR 的 frontend/backend 均为 `b8603c76`。
- `verify_future_read_api.py` 13/13 通过：两店 `pricing:read` token 读取 future-prices/future-costs
  均返回 `200/code=0`；两个 endpoint 仍要求认证；OpenAPI 中各自只发布 `GET`。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 354 个 path、456 个操作、600 个 schema、
  3400 个属性，1420 个有 description（41.8%），90 个有 example。
- 生产未执行未来价格/成本写入；只读验证创建并撤销了临时 `pricing:read` API Token。

## 厨房屏只读列表与详情（2026-12-18 第二十轮）

继续按先只读后写入的原则开放 P2 管理工具：

- `GET /api/kitchen-screens`
- `GET /api/kitchen-screens/{id}`

实现要点：

- 两个接口都要求 `settings.view`，按当前 vendor/outlet 过滤；跨 outlet 或不存在的 ID 返回
  `404`。
- API Token 沿用 `settings:read` 模块映射；写入仍由 `LegacyApiPolicy` 返回 410。
- `KitchenScreen` 增加只读 `outletId` 字段及 OpenAPI 说明。`rules` 字段保持数据库 JSONB 的
  字符串形式返回，本轮不改变 JSON 结构。
- 上线前只读数据库检查：`kitchen_screen` 表当前为空。

测试：KitchenScreenScopeTest 5、LegacyApiWriteProtectionFilterTest 24、OpenApiConfigTest 4 通过。

线上只读验证（2026-12-18，运行版本 `21ada642`）：

- Demo 与 SKR 的 frontend/backend 均为 `21ada642`。
- `verify_kitchen_read_api.py` 11/11 通过：两店 `settings:read` token 可列出厨房屏；
  `/api/kitchen-screens/1` 在不存在/跨 outlet 时返回 `404/40400`；未认证列表返回 `401`；
  OpenAPI 中两个路径只发布 `GET`。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 356 个 path、458 个操作、600 个 schema、
  3401 个属性，1421 个有 description（41.8%），91 个有 example。
- 生产未执行厨房屏写入；只读验证创建并撤销了临时 `settings:read` API Token。

## 礼品卡导出与导入模板（2026-12-18 第二十一轮）

开放礼品卡页面已使用的两个只读下载接口：

- `GET /api/gift-cards/export`
- `GET /api/gift-cards/import-template`

实现要点：

- 两个接口要求 `customers.gift_cards`，API Token 沿用 `customers:read` 模块映射。
- 导出使用当前认证的 vendor/outlet，不再接受客户端传入的 `outletId`；`code` 与
  `redeemedExpiredOnly` 过滤条件保留。
- 导入模板接口返回 xlsx 模板；它只要求当前认证范围与权限，不创建或修改礼品卡。
- 礼品卡创建、更新、发放/核销流水和 `POST /api/gift-cards/import` 仍由门禁返回 410。
- 上线前只读检查：`gift_card` 表当前为空。

测试：GiftCardControllerScopeTest 8、LegacyApiWriteProtectionFilterTest 24、OpenApiConfigTest 4 通过。

上线验证中发现并修复：首次上线的 `1ac20abb` 导出接口返回 `503/50320`，原因是旧
`GiftCardMapper.listAll` 的 `FILTER_WHERE` 用 `(? IS NULL ...)` 接收可空参数，PostgreSQL 无法
推断绑定参数类型，而且缺少 outlet 与 vendor 的关联。`634e31e6` 新增动态 SQL
`listAllForOutlet`，按当前 vendor/outlet 和可选过滤条件查询；导出服务和控制器同步传入两个范围。
补强 SQL 断言后重新部署。

线上只读验证（2026-12-18，运行版本 `634e31e6`）：

- Demo 与 SKR 的 frontend/backend 均为 `634e31e6`。
- `verify_giftcard_read_extras.py` 11/11 通过：两店 `customers:read` token 下载导出文件和导入模板
  均返回 `200` xlsx；两个 endpoint 仍要求认证；OpenAPI 中各自只发布 `GET`。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 358 个 path、460 个操作、600 个 schema、
  3401 个属性，1421 个有 description（41.8%），91 个有 example。
- 生产未执行礼品卡写入；只读验证创建并撤销了临时 `customers:read` API Token。

## 客户对账单预览（2026-12-18 第二十二轮）

恢复客户视图使用的只读对账单预览接口：

- `GET /api/customers/statements/preview`

实现要点：

- 要求 `customers.balances`；API Token 沿用 `customers:read` 模块映射。
- 客户查询、销售与付款流水、对账单模板全部按当前 vendor/outlet 过滤；显式传入
  `customerId` 时也先校验该客户属于当前 outlet，跨 outlet 返回空 statements，不返回其他门店数据。
- 其他客户导出、合并、`/api/customers/{id}/payments` 与客户付款写入继续由门禁返回 410。
- `CustomerStatementService` 使用动态 `<if>` 处理可空姓名过滤，避免 PostgreSQL 无法推断绑定
  参数类型。

测试：CustomerStatementPreviewScopeTest 5、LegacyApiWriteProtectionFilterTest 24、
OpenApiConfigTest 4、CustomerControllerWebhookTest 3 通过。

上线验证中发现并修复：首次上线的 `0cd2f490` 在不传 `customerId` 时返回 `503/50320`，原因是
`CustomerStatementMapper.findCustomerIds` 使用 `(#{name} IS NULL OR ...)` 接收可空姓名参数。
`8b4688e6` 改为 `<if test="name != null and name != ''">` 动态拼接，并补充 SQL 断言后重新部署。

线上只读验证（2026-12-18，运行版本 `8b4688e6`）：

- Demo 与 SKR 的 frontend/backend 均为 `8b4688e6`。
- `verify_statement_preview_api.py` 11/11 通过：两店 `customers:read` token 可按当前 outlet
  预览对账单；传入另一门店客户 ID 时 statements 为空；未认证访问返回 `401`。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 359 个 path、461 个操作、600 个 schema、
  3401 个属性，1421 个有 description（41.8%），91 个有 example。
- 生产未执行客户或对账单写入；只读验证创建并撤销了临时 `customers:read` API Token。

## 客户导出（2026-12-18 第二十三轮）

恢复客户列表页面使用的只读 CSV 导出：

- `GET /api/customers/export`

实现要点：

- 要求 `customers.view`；API Token 沿用 `customers:read` 模块映射。
- `name`、`groupId`/`groupIds` 过滤与 `level=simple|full` 输出模式保留。
- 导出查询增加当前 outlet 条件，不再导出其他门店客户；空姓名过滤沿用已有的 `CAST(... AS text)`
  写法。
- 客户合并、`/api/customers/{id}/payments` 与客户付款写入继续由门禁返回 410。

测试：CustomerExportScopeTest 4、CustomerStatementPreviewScopeTest 5、
LegacyApiWriteProtectionFilterTest 24、OpenApiConfigTest 4、CustomerControllerWebhookTest 3 通过。

线上只读验证（2026-12-18，运行版本 `b1113633`）：

- Demo 与 SKR 的 frontend/backend 均为 `b1113633`。
- `verify_customer_export_api.py` 15/15 通过：两店 `customers:read` token 的 simple/full 导出均返回
  `200` CSV；CSV 数据行数分别等于当前门店客户总数（Demo 22、SKR 21），证明没有跨 outlet 导出；
  未认证访问返回 `401`。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 360 个 path、462 个操作、600 个 schema、
  3401 个属性，1421 个有 description（41.8%），91 个有 example。
- 生产未执行客户写入；只读验证创建并撤销了临时 `customers:read` API Token。

## 供应商与采购模型字段说明（2026-12-18 第二十四轮）

为高缺口的核心模型补充字段级说明和示例：

- `SupplierDetail`、`SupplierAdditionalContact`、`Supplier`
- `Order`（含 `ReceivedBatch`）与 `OrderProduct`

补充内容包括供应商联系方式与地址、订单/结算设置、采购订单状态与金额、订单行数量和成本等字段。
本轮只改 OpenAPI 模型说明，不改变任何接口路径、请求参数或业务行为。`OpenApiModelDocumentationTest`
已将上述模型加入“每个字段必须有 description”的检查集合。

测试：OpenApiModelDocumentationTest 2、OpenApiConfigTest 4 通过。

线上只读验证（2026-12-18，运行版本 `c9b488bd`）：

- Demo 与 SKR 的 frontend/backend 均为 `c9b488bd`，OpenAPI 文档一致。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 360 个 path、462 个操作、600 个 schema、
  3401 个属性；1521 个有 description（44.7%），130 个有 example。相比上一轮的 1421 个
  description（41.8%）和 91 个 example，分别增加 100 个说明和 39 个示例。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 管理工具只读接口（2026-12-18 第二十五轮）

开放 7 个受 outlet 范围保护的只读域（写操作继续由 `LegacyApiPolicy` 返回 HTTP 410）：

- `GET /api/product-backorders`、`GET /api/product-backorders/{id}`：权限 `stock.replenishment`，
  Token scope `inventory:read`；支持可选 `productId`。
- `GET /api/order-reviews`、`GET /api/order-reviews/{id}`：权限 `stock.purchases`，
  Token scope `purchasing:read`；支持可选 `orderId`；通过 `purchase_order` 与 `order_review`
  双重 outlet 过滤。
- `GET /api/quick-menu`：权限 `settings.view`，Token scope `settings:read`；支持可选 `userId`。
- `GET /api/push-devices`、`GET /api/push-devices/{id}`：权限 `settings.view`，
  Token scope `settings:read`。
- `GET /api/shelf-tickets`、`GET /api/shelf-tickets/{id}`：权限 `settings.view`。
- `GET /api/ticket-templates`、`GET /api/ticket-templates/{id}`：权限 `settings.view`。
- `GET /api/ticket-template-pages`、`GET /api/ticket-template-pages/{id}`：权限 `settings.view`；
  支持可选 `ticketTemplateId`，按模板与页面双重 outlet 过滤。

实现细节：

- 列表/详情从登录用户或 API Token 绑定的 outlet 取范围，不接受客户端 `outletId`；跨 outlet
  或不存在返回 404。
- 修复 MyBatis `(#{x} IS NULL OR ...)` 可空参数写法，改为 `<script>`/`<if>`，避免 PostgreSQL
  无法推断参数类型的 503/50320。
- 模型新增只读 `outletId`；`TicketTemplate` 的写入路径也补齐 outlet 范围（写入仍被门禁拦截）。
- 写接口（POST/PUT/DELETE）继续返回 410；本轮未新增或恢复任何写入。

测试：`ManagementReadScopeTest` 6、`LegacyApiWriteProtectionFilterTest` 25、
`OpenApiConfigTest` 4、`ApiDocumentationTest` 2、`OpenApiModelDocumentationTest` 2 通过。

线上只读验证（2026-12-18，运行版本 `44dbc487`）：

- Demo 与 SKR 的 frontend/backend 均为 `44dbc487`。
- `verify_management_read_api.py` **73/73** 通过：两店 OpenAPI 仅暴露上述 13 个 GET，scope
  标注正确；`settings:read` token 访问 inventory/purchasing 路径返回 403/40301；三种 scope 的
  token 请求全部 13 个 GET 返回 200，列表为空数组，缺失/跨 outlet id 返回 404；未认证返回 401。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 373 个 path、475 个操作、600 个 schema、
  3406 个属性，1526 个有 description（44.8%），136 个有 example。相比上一轮增加 13 个
  path/操作、5 个属性说明、6 个示例。
- 生产表 `product_backorder`、`order_review`、`quick_menu_item`、`push_device`、
  `shelf_ticket`、`ticket_template`、`ticket_template_page`、`notification`、`mail_log`、
  `security_event` 均为 0 行（只读查询），所以列表为空是预期结果；本轮未执行任何业务写入，
  只读验证创建并撤销了临时 API Token。

## 仪表盘报表与限价只读接口（2026-12-18 第二十六轮）

开放 6 个只读接口（写入仍由门禁返回 410）：

- `GET /api/reports/daily-sales`、`GET /api/reports/weekly-sales`、
  `GET /api/reports/last-week-sales`、`GET /api/reports/last-month-sales`、
  `GET /api/reports/this-month-sales`：权限 `reports.dashboard`，Token scope `reports:read`；
  使用登录用户或 API Token 绑定的 outlet，租户上下文继续由 `TenantContextFactory` 解析。
- `GET /api/capped-pricing`：权限 `stock.products.view`，Token scope `pricing:read`；分页列表
  按 `product.outlet_id` 与 `product_price.outlet_id` 过滤，`outletId` 只由服务端填充且不在
  OpenAPI 中公开。

修复与实现细节：

- 这些仪表盘报表此前在原生 API 下不可用：`sqlDate` 以 `yyyy-MM-dd` 字符串绑定，PostgreSQL
  无法执行 `date = varchar` 或 `date >= varchar` 比较；改为 `CAST(? AS DATE)`。
- `salesByDayRange` 的 `GROUP BY` 改为按 SELECT 别名 `d` 分组，避免 PostgreSQL 把两个位置的
  时区参数视为不同表达式而报 `s.business_date must appear in GROUP BY`，并移除改动后多余的
  时区绑定参数；回归测试同时校验占位符数量与绑定参数数量一致。
- 相同日期比较修复也覆盖 `ReportQueryService` 中 `salesByDay`、`averageOrderValue`、
  `deadStock` 的 AI 报表查询。
- 写入继续 410：`/api/reports` 集合（保存报表 CRUD、POST 运行）、
  `PATCH /api/capped-pricing/current-price`、`POST /api/capped-pricing/import`，以及
  `/api/capped-pricing` 的 POST。

测试：`ReportDashboardReadScopeTest` 2、`ReportQueryServiceReportableSaleTest` 3、
`CappedPriceReadScopeTest` 4、`LegacyApiWriteProtectionFilterTest` 26、`OpenApiConfigTest` 4、
`ApiDocumentationTest` 2、`OpenApiModelDocumentationTest` 2 通过；`*Report*Test` 全部通过。

线上只读验证（2026-12-18，运行版本 `94f6131d`）：

- Demo 与 SKR 的 frontend/backend 均为 `94f6131d`。
- `verify_report_capped_read_api.py` **37/37** 通过：两店 5 个报表 GET 均返回 `200/code 0` 的
  预期形状（日报为带 `totalSales` 的对象，周/本月为数组，上周/上月为对象）；`pricing:read`
  token 访问报表返回 `403/40301`；`capped-pricing` 返回分页对象且 `outletId` 不出现在查询
  参数中；`/api/reports` 集合与写入操作不在 OpenAPI；未认证返回 401。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 为 379 个 path、481 个操作、600 个 schema、
  3406 个属性，1526 个有 description（44.8%），136 个有 example。相比上一轮增加 6 个
  path/操作。
- 本轮未执行业务写入；只读验证创建并撤销了临时 API Token。

本轮提交：`5da1826a`（开放接口与限价范围）、`a14ca09f`（日期 CAST）、`e617708f`（GROUP BY
别名）、`94f6131d`（移除多余绑定参数，最终运行版本）。

## OpenAPI 查询参数展开（2026-12-18 第二十七轮）

修复查询对象在 OpenAPI 中被发布为单个 `q` 对象参数的问题（与 Spring MVC 实际的查询参数绑定
不一致）：

- `/api/products`、`/api/products/on-hand-summary`、`/api/bulk-price-edit`、`/api/stock-list`、
  `/api/stock-list/export` 使用 `@ParameterObject` 展开查询对象，并隐藏仅由服务端填充的
  `vendorId`/`outletId` 及派生 getter（如 `offset`、`statusList`）。
- `/api/capped-pricing` 改为显式 `sourceType`、`page`、`size` 请求参数，并补充参数说明；
  `outletId` 继续只由服务端填充。
- 运行时绑定不变；未改变任何权限、范围或返回格式。

验证（运行版本 `cc0e8c1a`）：

- `verify_openapi_query_params.py` **22/22** 通过：两店 OpenAPI 中 6 个路径的查询参数已展开，
  缺失/禁止项为空；`capped-pricing` 的 3 个参数都有 description；使用 API Token 携带
  `page`/`size`/`search`/`sourceType` 调用 products、on-hand-summary、bulk-price-edit、
  stock-list、stock-list/export、capped-pricing 仍返回 200 且形状正确（export 为 CSV）。
- `verify_openapi_docs.py` 34/34 通过；OpenAPI 现为 379 个 path、481 个操作、596 个 schema、
  3357 个属性，1508 个有 description（44.9%），136 个有 example。减少的 4 个 schema 与 49 个
  属性来自不再被引用的查询对象 schema（ProductQuery、BulkPriceEditQuery、StockListQuery、
  CappedPriceQuery）及其派生/租户字段；查询参数现在展示在操作参数中。
- 本地测试：BulkPriceEdit、ProductController、ProductQuery、StockList、CappedPrice 相关测试，
  以及 OpenApiConfigTest、LegacyApiWriteProtectionFilterTest 通过。
- 本轮未执行业务写入；只读验证创建并撤销了临时 API Token。

## 竞品价格、补货与红酒推荐模型说明（2026-12-18 第二十八轮）

为 5 个高缺口模型补充全部字段的 description 和示例：

- `CompetitorPriceObservation`
- `CompetitorSourceView`
- `ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct`
- `RecommendCard`
- `WineAssistantResponse`

说明覆盖竞品价格类型/GST 口径/审核状态、来源条款审核、补货窗口与预测质量、红酒匹配度、
促销截止日期状态等字段。`OpenApiModelDocumentationTest` 已把上述模型加入“每个字段必须有
description”的检查集合。本轮只改 OpenAPI 模型说明，不改变任何接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`Competitor*`、`Sommelier*`、
`ReplenishmentWorkspaceControllerTest` 通过。

线上只读验证（2026-12-18，运行版本 `ead1626e`；首次模型说明提交 `d59a5693`，
字段取值修正提交 `ead1626e`）：

- Demo 与 SKR 的 frontend/backend 均为 `ead1626e`。
- `verify_openapi_docs.py` **39/39** 通过，新增的 5 个模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**1652** 个有 description
  （**49.2%**），**242** 个有 example。相比上一轮增加 **144 个说明**和 **106 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 供应计划与竞品采集模型说明（2026-12-18 第二十九轮）

为 7 个高缺口模型补充全部字段的 description 和示例：

- `SupplyPlanView`、`SupplyPlanView.SupplierGroup`、`SupplyPlanView.EmailDraft`、
  `SupplyPlanView.Line`
- `CompetitorPriceOverviewService.Quote`
- `CompetitorPriceController.ObservationRequest`
- `CompetitorAutomationService.AutomatedObservation`

说明覆盖供应计划的周需求/安全库存/建议箱数/节省金额/置信度/决策文本，竞品报价的 pack 与
GST 口径，手工观测请求字段及浏览器自动采集结果。`OpenApiModelDocumentationTest` 已把上述
模型加入“每个字段必须有 description”的检查集合。本轮只改 OpenAPI 模型说明，不改变任何
接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`PurchaseOptimizerTest` 及全部 `Competitor*` 测试通过。

线上只读验证（2026-12-18，运行版本 `a3a17ca8`）：

- Demo 与 SKR 的 frontend/backend 均为 `a3a17ca8`。
- `verify_openapi_docs.py` **46/46** 通过，新增 7 个模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**1765** 个有 description
  （**52.6%**），**337** 个有 example。相比上一轮增加 **113 个说明**和 **95 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 助手、发票扫描与补货模型说明（2026-12-18 第三十轮）

为 7 个高缺口模型补充全部字段的 description 和示例：

- `AssistantResponse`
- `InvoiceScanSessionDtos.SessionView`、`InvoiceScanResponse`
- `WineCatalogueRow`
- `CompetitorPriceOverviewService.SourceView`
- `AiReplenishmentDraftDtos.Result`
- `ReplenishmentWorkspaceView`

说明覆盖助手回答来源/数据新鲜度/报告期间状态、发票扫描会话状态与行、红酒目录属性、竞品来源
运行统计、AI 补货草稿幂等与跳过原因、补货工作区元数据。`OpenApiModelDocumentationTest` 已把
上述模型加入“每个字段必须有 description”的检查集合。本轮只改 OpenAPI 模型说明，不改变任何
接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`InvoiceScan*`、`ReplenishmentWorkspaceControllerTest`、
`AiReplenishmentDraftServiceTest`、`WineCatalogueServiceTest` 通过。

线上只读验证（2026-12-18，运行版本 `c68d046d`）：

- Demo 与 SKR 的 frontend/backend 均为 `c68d046d`。
- `verify_openapi_docs.py` **53/53** 通过，新增 7 个模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**1884** 个有 description
  （**56.1%**），**427** 个有 example。相比上一轮增加 **119 个说明**和 **90 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 平台运维、助手机会与杂货推荐模型说明（2026-12-18 第三十一轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `PlatformFailureEvent`、`PlatformAdminAuditEntry`、`PlatformAlert`、
  `TenantProvisionAttemptDetails`
- `AssistantReplenishmentPreviewResponse`、
  `AssistantStoreOpportunitiesBriefResponse`（含 `OpportunitiesSalesSection`、
  `OpportunitiesReplenishmentSection`）
- `InvoiceScanSessionDtos.SaveRequest`
- `GroceryRecommendCard`

说明覆盖平台失败事件指纹/环境/影响租户/耗时、平台审计前后状态、告警生命周期、租户开通步骤，
以及助手补货预览的数据缺口、机会简报的销售/补货分节、发票保存请求字段和杂货推荐 tier/
match 百分比/促销信息。`OpenApiModelDocumentationTest` 已把上述模型加入检查集合。本轮只改
OpenAPI 模型说明，不改变任何接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`Platform*`、`TenantProvisionAttemptServiceTest`、
`Grocery*`、`InvoiceScan*`、`StoreOpportunitiesBriefServiceTest`、`Replenishment*`、
`AiCommandReplenishmentPreviewTest` 通过。

线上只读验证（2026-12-18，运行版本 `b8e1aa50`）：

- Demo 与 SKR 的 frontend/backend 均为 `b8e1aa50`。
- `verify_openapi_docs.py` **63/63** 通过，本轮新增/覆盖的模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2015** 个有 description
  （**60.0%**），**514** 个有 example。相比上一轮增加 **131 个说明**和 **87 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 零售影子、供应商优惠与日报卡片模型说明（2026-12-18 第三十二轮）

为 11 个高缺口模型补充全部字段的 description 和示例：

- `RetailShadowDtos.Snapshot`、`RetailShadowDtos.PricingLine`
- `CompetitorPriceOverviewService.RunView`、`SourcePrice`、`ItemView`
- `AiManagerDailyBriefResponse.Card`
- `RegisterClosure`
- `InvoiceScanSessionDtos.PatchRequest`
- `SupplyChainRows.DealRow`、`SupplyChainController.DealBody`
- `ReplenishmentWorkspaceView.InventoryHistory`

说明覆盖零售影子快照状态与定价建议、竞品采集运行/来源价格/对比明细、经理日报卡片、收银结账
现金汇总、发票扫描草稿修改、供应商优惠规则、补货库存历史覆盖率等字段。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AiManagerDailyBrief*`、`RetailShadow*`、
`RegisterClosureMapperTest`、`PurchaseOptimizerTest`、`InvoiceScanSession*`、
`CompetitorPriceOverviewServiceTest`、`ReplenishmentWorkspaceControllerTest` 通过。

线上只读验证（2026-12-18，运行版本 `1d5b55d3`）：

- Demo 与 SKR 的 frontend/backend 均为 `1d5b55d3`。
- `verify_openapi_docs.py` **74/74** 通过，新增 11 个模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2137** 个有 description
  （**63.7%**），**609** 个有 example。相比上一轮增加 **122 个说明**和 **95 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 红酒请求、订单、用户与 EFTPOS 模型说明（2026-12-18 第三十三轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `RecommendRequest`、`CustomerWineProfile`
- `CreateOrderRequest`、`CreateReceiveRequest`
- `User`
- `CappedPriceRow`、`SupplyChainRows.PriceRow`
- `InvoiceScanSessionDtos.LineView`
- `ForecastDtos.RevenueResponse`
- `RegisterSessionSummary`（含 `Tender`）、`RegisterEftposBindingView`

说明覆盖红酒口味偏好、采购订单/收货请求、用户账号属性、限价行、供应商报价、发票行匹配、
收入预测响应、收银班次汇总和 EFTPOS 绑定等字段。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`Forecast*`、`InvoiceScanSession*`、`Sommelier*`、
`CappedPriceReadScopeTest`、`EftposServiceTest`、`Order*`、`RegisterSessionServiceTest`、
`PurchaseOptimizerTest`、`UserService*`、`ReplenishmentForecastIntegrationTest` 通过。

线上只读验证（2026-12-18，运行版本 `3b6045a8`）：

- Demo 与 SKR 的 frontend/backend 均为 `3b6045a8`。
- `verify_openapi_docs.py` **85/85** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2252** 个有 description
  （**67.1%**），**705** 个有 example。相比上一轮增加 **115 个说明**和 **96 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 租户开通、收银班次与结账模型说明（2026-12-18 第三十四轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `AdminTenantController.AdminProvisionRequest`
- `ConnectorService.SourceRequest`
- `ReplenishmentSuggestion`
- `CheckoutRequest`（含 `Item`）
- `Outlet`、`RegisterSession`
- `TicketTemplatePage`
- `AssistantCard`
- `SecurityEvent`
- `InvoiceScanSessionDtos.LineInput`
- `AiManagerDailyBriefResponse`
- `TenantProvisionAttemptStep`
- `CompetitorPriceOverviewService.Summary`

说明覆盖租户开通请求、连接器数据源、补货建议、结账请求与行项目、门店与收银班次、票据页面、
助手卡片、安全事件、发票扫描行输入、日报顶层字段、开通步骤和竞品概览汇总。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`InvoiceScanSession*`、`AiManagerDailyBrief*`、
`Outlet*`、`SetupCatalogOutletScopeTest`、`RegisterSessionServiceTest`、`Checkout*`、
`AdminTenantLifecycleTest`、`TenantProvisionAttemptServiceTest` 通过。

线上只读验证（2026-12-18，运行版本 `216a1c0f`）：

- Demo 与 SKR 的 frontend/backend 均为 `216a1c0f`。
- `verify_openapi_docs.py` **98/98** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2374** 个有 description
  （**70.7%**），**793** 个有 example。相比上一轮增加 **122 个说明**和 **88 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 注册、盘点与审计模型说明（2026-12-18 第三十五轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `PublicSignupController.SignupRequest`
- `AiReportMetricsResponse.PathMetric`
- `CompetitorPriceOverviewService.Overview`、`Comparison`
- `AiCommandDtos.CommandResponse`
- `StocktakeProductLine`、`StocktakeProduct`
- `StockoutLossView`（含 `Item`）
- `CompetitorAutomationController.RunFinishRequest`
- `ProductRevision`、`CustomerRevision`、`CustomerGroupRevision`
- `EftposAttemptView`

说明覆盖自助注册请求、报表路径指标、竞品概览与对比、AI 命令响应、盘点商品行、缺货损失
估算、自动采集运行收尾、商品/客户/客户组修订审计和 EFTPOS 支付尝试。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AiCommand*`、`StockoutLossServiceTest`、
`AiReportMetricsServiceTest`、`EftposServiceTest`、`CompetitorAutomationParkingTest`、
`CompetitorPriceOverviewServiceTest`、`StocktakeControllerScopeTest`、
`StocktakeServiceScopeTest` 通过。

线上只读验证（2026-12-18，运行版本 `b23be952`）：

- Demo 与 SKR 的 frontend/backend 均为 `b23be952`。
- `verify_openapi_docs.py` **111/111** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2480** 个有 description
  （**73.9%**），**881** 个有 example。相比上一轮增加 **106 个说明**和 **88 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 划拨、支付与票据模型说明（2026-12-18 第三十六轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `UpsertRegisterEftposBindingRequest`、`ProductFilterOptions`
- `RetailShadowDtos.Metrics`、`DataGate`
- `CreateTransferRequest`、`CreateReturnRequest`、`CreateCreditRequest`
- `TokenResponse.UserInfo`
- `TicketTemplate`、`RegisterCashMovement`、`PaymentMethod`
- `InvoiceScanLine`、`IdentifyImageResponse`
- `CompetitorPriceController.SourcePermissionRequest`
- `ReplenishmentWorkspaceView.SalesHistory`
- `SupplyChainController.PriceBody`

说明覆盖 EFTPOS 绑定写入、商品筛选项、零售影子指标与数据门禁、调拨/退货/贷项单、
登录用户信息、票据模板、收银现金移动、支付方式、发票扫描行、图片识别响应、竞品来源条款
权限、补货销售历史与供应商价格写入。上述模型已加入 `OpenApiModelDocumentationTest` 的
逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`InvoiceScan*`、`Sommelier*`、
`AuthControllerWorkContextTest`、`EftposServiceTest`、`OrderService*`、`PaymentMethod*`、
`Competitor*`、`ProductFilterOptionsMapperTest`、`RegisterSessionServiceTest`、
`PurchaseOptimizerTest`、`TokenStoreTest` 通过。

线上只读验证（2026-12-18，运行版本 `ff843430`）：

- Demo 与 SKR 的 frontend/backend 均为 `ff843430`。
- `verify_openapi_docs.py` **127/127** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2598** 个有 description
  （**77.4%**），**972** 个有 example。相比上一轮增加 **118 个说明**和 **91 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 对账单、缺货与盘点等模型说明（2026-12-18 第三十七轮）

为以下高缺口模型补充全部字段的 description 和示例：

- `CustomerStatement`、`ProductBackorder`、`ExternalStocktake`
- `AiSlotValue`、`AiIntent`
- `UserController.UpdateUserRequest`
- `PriceListItem`
- `AiManagerDailyBriefResponse.DataQuality`
- `WineCatalogueResponse.WineCatalogueSummary`
- `TokenResponse`、`AiReportMetricsResponse`
- `Stocktake`、`Report`、`HostConnection`
- `FuturePrice`、`FutureCost`
- `ProductActivityMapper.SaleLine`

说明覆盖客户对账单余额、缺货补货、外部盘点、AI 槽位/意图配置、用户更新请求、价目表项、
日报数据质量、红酒目录统计、登录令牌响应、报表指标、盘点主档、报表保存项、Host 连接、
未来价格/成本以及销售活动行。相关模型已加入 `OpenApiModelDocumentationTest` 的逐字段
检查；`SaleLine` 为包内模型，已在源码中添加字段说明。本轮只改 OpenAPI 模型说明，不改变
任何接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AiConfigController*`、
`AiAssistantReadOnlyReportControllerTest`、`AiReportMetricsServiceTest`、
`NativeAiReportQueryServiceTest`、`NativeReportQueryNodeTest`、`WineCatalogueServiceTest`、
`AuthControllerWorkContextTest`、`CustomerStatementPreviewScopeTest`、`ReportQueryService*`、
`Stocktake*`、`FuturePriceCostScopeTest`、`TokenStoreTest` 通过。

线上只读验证（2026-12-18，运行版本 `51447706`）：

- Demo 与 SKR 的 frontend/backend 均为 `51447706`。
- `verify_openapi_docs.py` **143/143** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2692** 个有 description
  （**80.2%**），**1050** 个有 example。相比上一轮增加 **94 个说明**和 **78 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 采购周期、零售影子与助手请求模型说明（2026-12-18 第三十八轮）

为以下 23 个高缺口模型补充全部字段的 description 和示例：

- `BuyingPeriod`、`ProductActivityMapper.OrderLine`、`SaleLine`
- `RetailShadowMark`、`ShopfrontProductOfferService.Offer`
- `ProductController.InventoryRow`
- `UserController.CreateUserRequest`
- `AiReportSnapshotResponse`
- `SupplySettingsView`、`SupplyChainRows.PrefRow`、`RuleRow`
- `CompetitorPriceController.SuggestionInteractionRequest`
- `ReceiptExpiryReviewController.Review`
- `RetailShadowDtos.Replenishment`、`Pricing`、`PricingSummary`
- `RetailShadowMarksController.MarkRequest`
- `AiReplenishmentDraftDtos.DraftOrder`
- `DailySalesReport`
- `RetailRegisterController.StoreDateTimeOptions`、`SalePolicy`
- `RecommendResponse`、`AssistantRequest`

覆盖采购周期、商品销售/采购活动行、零售影子标记与建议分节、门店优惠、库存行、创建用户、
AI 报告快照、供应设置、推荐交互、到期复核、日报、收银选项和助手请求等字段。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AiAssistant*`、`Assistant*`、`PosAssistant*`、
`AiReplenishmentDraftServiceTest`、`RetailShadow*`、`Sommelier*`、`BuyingPeriodControllerTest`、
`ProductActivityServicePerformanceTest`、`ProductController*`、`Register*`、
`DailySalesReportTest`、`PurchaseOptimizerTest`、`UserService*` 通过。

线上只读验证（2026-12-18，运行版本 `b54b2f66`）：

- Demo 与 SKR 的 frontend/backend 均为 `b54b2f66`。
- `verify_openapi_docs.py` **166/166** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2797** 个有 description
  （**83.3%**），**1137** 个有 example。相比上一轮增加 **105 个说明**和 **87 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 配置、收银与结账模型说明（2026-12-18 第三十九轮）

为以下 26 个高缺口模型补充全部字段的 description 和示例：

- `AiSlot`、`AiCommandDtos.CommandItem`
- `Transferee`、`Register`、`RegisterClosurePayment`
- `Statement`、`Setting`、`CompanySettingsService.SettingView`
- `InviteUserRequest`
- `ForecastDtos.Response`、`Point`
- `PurchaseReceiptResult`、`ParkSaleRequest`
- `CompetitorAutomationController.ObservationBatch`
- `InvoiceScanSessionDtos.LinkPurchaseRequest`
- `ConnectorService.FinishRequest`、`UiAction`
- `CheckoutQuoteResponse`
- `CompetitorPriceController.SourcePreferenceRequest`、`ReviewRequest`
- `RetailShadowDtos.Run`
- `ProductOnHandSummary`
- `SupplyChainController.PreferenceBody`
- `AiReportMetricsResponse.Highlights`
- `GroceryRecommendRequest`
- `CustomerStatementsPreview`

覆盖 AI 槽位与命令项、物流/收银/结账、声明与设置、用户邀请、预测点与响应、采购收货结果、
挂单、竞品观测批次与审核、连接器收尾、结账报价、来源偏好、零售影子运行、商品在手汇总、
供应偏好、报表亮点、杂货推荐请求和客户对账单预览。上述模型已加入
`OpenApiModelDocumentationTest` 的逐字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口
路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AiCommand*`、`AiConfig*`、`Forecast*`、`Grocery*`、
`CompanySettingsServiceTest`、`Settings*`、`CustomerStatementPreviewScopeTest`、
`Connector*`、`CompetitorPriceControllerContractTest`、`ProductOnHandSummaryTest`、
`Register*`、`RetailRegisterControllerTest`、`Checkout*` 通过。

线上只读验证（2026-12-18，运行版本 `8be059c6`）：

- Demo 与 SKR 的 frontend/backend 均为 `8be059c6`。
- `verify_openapi_docs.py` **192/192** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2900** 个有 description
  （**86.4%**），**1226** 个有 example。相比上一轮增加 **103 个说明**和 **89 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 目录、导入与便利功能模型说明（2026-12-18 第四十轮）

为以下 30 个高缺口模型补充全部字段的 description 和示例：

- `QuickMenuItem`、`PriceList`、`ExpressStocktakeDetail`、`CustomerDisplay`
- `Receipt`、`Notification`、`TaxRate`、`StockListUpdate`
- `SupplyChainRows.EventRow`、`Classification`
- `WineCatalogueResponse`、`WineProfileProductOption`
- `RegisterPaymentMethodView`、`ReceiveLineRequest`
- `MailLog`、`HostIdentifier`、`CustomerRecentSaleLine`
- `SellActionResponse`、`SellActionRequest`、`RefundRequest`
- `LookupBatch`、`Forecast`、`PurchaseWorkflow`、`CatalogueCoverage`
- `EftposConnectorCallbackRequest`、`CustomerStatementLine`
- `RetailShadowDtos.Capability`
- `SupplierProductImportResult`、`ProductImportResult`、`RuleBody`

覆盖快捷菜单、价目表、快捷盘点详情、顾客显示屏、收据模板、通知、税率、库存列表更新、供应
事件、分类统计、红酒目录/简介选项、收银支付方式、收货行、邮件日志、Host 标识、客户最近
销售行、销售动作、退款、自动采集批次、预测/工作流/覆盖度、EFTPOS 回调、对账单行、能力
状态及导入结果。上述模型已加入 `OpenApiModelDocumentationTest` 的逐字段检查。本轮只改
OpenAPI 模型说明，不改变任何接口路径、参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`WineCatalogueServiceTest`、`ClassificationServiceTest`、
`CustomerStatementPreviewScopeTest`、`EftposServiceTest`、`PurchaseReceiptServiceTest`、
`RegisterPaymentMethodControllerTest`、`StockList*Test`、`SupplierProductImportServiceTest`、
`TaxRateControllerTest` 通过。

线上只读验证（2026-12-18，运行版本 `176010a6`）：

- Demo 与 SKR 的 frontend/backend 均为 `176010a6`。
- `verify_openapi_docs.py` **222/222** 通过，新增模型均有 0 个缺说明字段。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**2990** 个有 description
  （**89.1%**），**1324** 个有 example。相比上一轮增加 **90 个说明**和 **98 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 请求、导入与集成模型说明（2026-12-18 第四十一轮）

为以下 39 个剩余高缺口模型补齐说明与示例，重点覆盖字段缺失数为 2–3 的模型：

- AI 请求：`PitchResponse`、`PitchRequest`、`ParseRequest`、`ConfirmRequest`、`FeedbackRequest`、
  `LookupRow`、`GroceryRecommendResponse`
- 认证与用户：`LoginRequest`、`ResetPasswordRequest`、`WorkContextRequest`、`Permission`、
  `SupplierRow`
- 导入结果：`GiftCardImportResult`、`CustomerImportResult`、`CappedPriceImportResult`
- EFTPOS/收银：`CreateEftposAttemptRequest`、`CloseRequest`、`CashMovementRequest`
- 订单与库存：`OrderReview`、`Batch`、`InventoryEvent`、`CustomerHit`、`SellSearchResponse`、
  `SellCartItem`、`ShelfTicket`、`TrashedItem`、`VendorConnection`、`BarcodeTemplate`
- 其他：`AiPrompt`、`PushDevice`、`Integration`、`ProductCompetitionPrice`、
  `ListResponse`、`Tier`、`StatusRequest`、`SimilarResponse`、`EventBody`、`CustomSourceRequest`、
  `BacktestRequest`

这些模型此前多数只剩 2–3 个字段没有 description。本轮补齐后，`verify_openapi_docs.py` 中新增
的 39 个模型均 0 个缺说明字段。本轮只改 OpenAPI 模型说明，不改变任何接口路径、参数或业务
行为。

测试：`OpenApiModelDocumentationTest`、`AiCommand*`、`Sommelier*`、`AuthControllerWorkContextTest`、
`CappedPriceReadScopeTest`、`NativeCustomerImportServiceTest`、`EftposServiceTest`、`GiftCard*`、
`CompetitorPrice*`、`PermissionAccessTest` 通过。

线上只读验证（2026-12-18，运行版本 `bb1beb5c`）：

- Demo 与 SKR 的 frontend/backend 均为 `bb1beb5c`。
- `verify_openapi_docs.py` **261/261** 通过。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**3078** 个有 description
  （**91.7%**），**1379** 个有 example。相比上一轮增加 **88 个说明**和 **55 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 请求、认证与盘点模型说明（2026-12-18 第四十二轮）

为以下 22 个剩余双字段缺口模型补齐说明与示例：

- `TrialBody`、`TranscriptionResponse`
- `SimilarRequest`、`AskRequest`、`AskResponse`
- `SetUserPasswordRequest`、`ChangePasswordRequest`、`LoginStaffResponse`
- `ScanProductRequest`、`CountRequest`、`Coverage`、`Chart`
- `RetailPaymentMethodResponse`、`CashReasonOptions`
- `ReportTable`、`RecordsRequest`、`ImportRequest`
- `EftposDispatchClaim`、`CartResult`、`BulkReviewRequest`
- `BarcodeAvailability`、`AssistantCardCta`

覆盖试用、语音转写、相似/问答请求、密码设置与修改、登录员工列表、盘点扫描与计数、到期复核
覆盖度、商品活动图、支付方式、现金原因、报表表头、连接器记录、供应商导入、EFTPOS 派发、
采购车结果、批量审核、条码可用性及助手卡片 CTA。上述 22 个模型已加入
`verify_openapi_docs.py` 的线上字段检查。本轮只改 OpenAPI 模型说明，不改变任何接口路径、
参数或业务行为。

测试：`OpenApiModelDocumentationTest`、`AuthControllerWorkContextTest`、`EftposServiceTest`、
`PurchaseReceiptServiceTest`、`SupplierProductImportServiceTest`、`RegisterControllerScopeTest`、
`StocktakeControllerScopeTest`、`StocktakeServiceScopeTest`、`ProductServiceScopeTest`、
`ProductControllerInventoryScopeTest`、`SommelierControllerTest` 通过。

线上只读验证（2026-12-18，运行版本 `7f9544cb`）：

- Demo 与 SKR 的 frontend/backend 均为 `7f9544cb`。
- `verify_openapi_docs.py` **283/283** 通过。
- OpenAPI 为 379 个 path、481 个操作、596 个 schema、3357 个属性；**3120** 个有 description
  （**92.9%**），**1396** 个有 example。相比上一轮增加 **42 个说明**和 **17 个示例**。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 剩余请求与关联字段说明（2026-12-18 第四十三轮）

本轮补完最后一批可直接补充的字段说明，涉及以下模型：

- 仪表盘与角色：`DashboardRequest`、`RoleRequest`、`Role`
- 合并/分配请求：`MergeRequest`（客户、商品、供应商、税率）、`AssignProductsRequest`
- 设置与编号：`LoyaltyRequest`、`EmailSettingsRequest`、`AssignmentRequest`、
  `SurchargingRequest`、`InvoiceNumberRequest`、`NoteRequest`
- 商品关联：`SaleKeys`、`SetTagsRequest`、`TagRequest`、`SetSuppliersRequest`、
  `SetPricesRequest`、`SetInventoryRequest`、`AssociateRequest`、`ProductFilterOption`
- 价格/屏幕/门店：`PriceSet`、`KitchenScreen`、`OutletSpec`、`CreateStocktakeRequest`、
  `OpenRequest`、`RunStartRequest`、`HostChange`、`ShopfrontProductOfferController.Offers`
- 导入与批处理：`SupplierProductImportError`、`ProductImportError`、`GiftCardImportError`、
  `CustomerImportError`、`CappedPriceImportError`、`PurgeRequest`
- 其他：`SupplierAdditionalContact`、`MapProductRequest`、`BarcodeRequest`、
  `PurchaseReceiptRequest`、`ForgotPasswordRequest`、`AiReplenishmentDraftDtos.Request`、
  `ReasonBody`、`StatusBody`、`CurrentPriceUpdate`、`StocktakeProductSearchHit`、
  `SellSearchResponse.ProductHit`、`ProductBrowseResponse`、`LoginStaffOption`

本轮补齐 46 个字段说明。OpenAPI 共 3357 个属性，**3166 个有 description（94.3%）**、
**1417 个有 example**；剩余 **191** 个缺失全部是 OpenAPI 3.0.1 下 `$ref` 属性无法携带
description 的展示限制（被引用 schema 本身已有说明），不再作为可修复缺口追补。此前
`verify_openapi_docs.py` 密钥模型的逐字段检查继续为 **283/283** 通过。

测试：`OpenApiModelDocumentationTest`、`ProductController*`、`ProductServiceScopeTest`、
`SupplierControllerScopeTest`、`ClassificationControllerScopeTest`、`RoleControllerScopeTest`、
`CustomerControllerScopeTest`、`TaxRateControllerTest`、`RegisterControllerScopeTest`、
`KitchenScreenControllerScopeTest`、`HostControllerScopeTest` 通过。

线上只读验证（2026-12-18，运行版本 `ba797e63`）：

- Demo 与 SKR 的 frontend/backend 均为 `ba797e63`。
- 模型说明覆盖率 **94.3%**；剩余 191 个为 `$ref` 展示限制。
- 生产未执行任何业务写入；本轮只读验证未创建 API Token。

## 后续方案

目标：把“文档可信、凭证可控、缺失接口可补齐”分阶段落地。旧接口不能因为文档里删掉了就重新
打开；任何写入能力都要经过原生实现、权限/租户范围、幂等、审计和验收。

### 阶段 0：文档准确性（本轮已完成）

- OpenAPI 只发布运行时真正可调用的操作；运行时门禁和文档共用同一判定，避免 410 路由继续出现。
- 修正 server URL、标题、版本、说明、安全方案、业务模块标签和生成式摘要。
- 文档页说明认证、响应信封、租户范围、当前模块和退役边界。

### 阶段 1：API 访问与协作（scoped API Token 已实施）

当前可用 / 已实施：

1. 长期集成：管理员或有 `settings.integrations` 权限的用户在
   `Settings → Account → Developer & API` 创建 scoped API Token，或通过登录会话调用
   `POST /api/api-tokens`。令牌只展示一次；绑定 vendor/outlet/创建用户；按 11 个模块授予
   `read` / `write`；可设置过期、单令牌速率和日配额；可立即撤销并查看审计。
2. 短生命周期脚本：仍可用专用门店用户调用 `POST /api/auth/token` 取得 `accessToken` /
   `refreshToken`，通过 Bearer 访问；过期后用 `POST /api/auth/token/refresh`，撤销用
   `POST /api/auth/token/logout`。访问令牌默认 24 小时、刷新令牌默认 365 天。
3. 浏览器：继续使用 `POST /api/auth/login` 的 HttpOnly Cookie 会话。
4. 浏览器跨域调用要求部署端把来源加入 `CORS_ALLOWED_ORIGINS`；服务端脚本调用不受浏览器 CORS 影响。

设计与边界：

- 令牌哈希存储（SHA-256）、高熵随机、constant-time 比较；不把现有用户 JWT 延长有效期，不把令牌写进
  前端代码，也不复用旧 `/api/pos/v1` 外部 token 契约。
- 令牌权限由模块 scope 决定，不继承创建用户的角色权限；创建用户被删除后令牌失效，密码修改或角色
  变更不自动改变令牌 scope。
- `/api/account`、`/api/users`、`/api/roles`、`/api/auth`、`/api/platform`、`/api/tenant` 和
  `/api/api-tokens` 需要已登录用户会话；仅管理员操作同样需要用户会话。
- 限流默认 120 次/分钟、10,000 次/日，超过返回 429 和 `Retry-After`；审计默认保留 90 天。

后续访问增强（尚未实施）：OAuth2 / 外部 IdP、细分到操作的 scope、按 IP 的配额、配额计费和令牌
自助轮换策略。当前实现优先保证可撤销、可审计和模块级最小权限。

### 阶段 2：补齐最需要的原生 API 域

按业务需求排序，先做只读再做写入；每个域完成后再从门禁中移除对应退役路径：

**P0：库存盘点与库存列表（本轮已覆盖当前活跃面）**

- 生产主库存列表/盘点流程已使用 `/api/products` 与 `/api/products/{id}/inventory`；本轮把
  `/api/stock-list`（GET/export/PATCH）和 Express 盘点（start/detail/search/scan）原生化并
  完成 vendor/outlet 隔离。
- legacy stocktake 列表/完整 CRUD 和 external stocktake import/export 仍保持退役；它们没有当前
  导航调用点，或 import 仍是占位实现，需要独立设计后再开放。

**P1：Webhook / 礼品卡 / 促销**

- Webhook：注册、列表、停用、重试记录；需要签名、重放保护和投递审计。第七轮已开放管理、签名、
  投递审计、`product.created`/`product.updated`/`product.deleted` 和 `webhook.test` 事件，第九轮
  补入 `inventory.adjusted`/`inventory.replaced`，第十轮补入 `sale.completed`/`refund.completed`；
  第十八轮补入 `customer.created`/`customer.updated`/`customer.deleted` 和
  `purchase.order.created`/`purchase.receipt.completed`；其他业务事件仍待接入。
- 礼品卡：查询、发放、核销/退款关联，必须绑定门店和审计。第六轮已开放查询和流水；第二十一轮
  开放了导出与导入模板，发放/核销/导入写入仍保持退役。
- 促销：活动/类别读取优先，写入需要价格/折扣计算和幂等。第五轮已开放读取与类别管理，促销
  写入仍保持退役。

**P2：其余管理工具**

- 未来成本/未来价格读写、限价、快捷菜单、厨房屏写入、货架标签、资源锁等；批量改价已在第十二轮
  开放，未来价格/成本与厨房屏只读接口已开放，写入仍保持门禁。按实际客户需求排期，不为“接口数量
  完整”而恢复。

每个域的验收清单：权限、vendor/outlet 隔离、输入校验、幂等性（写入）、审计、错误码、后端单测、
前端调用点、OpenAPI 说明和线上只读回归。

### 阶段 3：文档深度

- 对高频接口补 `@Operation` / `@Parameter` / `@Schema` 业务说明、枚举、示例和错误响应。
- 在文档页增加错误码表、权限说明、常见请求示例和变更记录。
- 增加 OpenAPI 校验：不得出现退役操作、每个操作必须有标签、字段说明覆盖率可度量。

### 阶段 4：合作伙伴 API（仅在业务确认后）

如果要在 self-serve 门店 API Token 之上提供合作伙伴级契约，建议单独的 `/api/partner/v1`，不要
复用门店内部会话令牌或门店 scoped token：

- API Key / OAuth2、scope、速率限制、配额、Webhook、沙箱、版本管理和废弃策略。
- 独立的数据最小化契约和审计；默认只读，写入按域审批。
- 先做商品/库存/销售只读试点，再评估写入；与内部 API 的发布节奏分离。

## API Token 覆盖员工/身份接口与凭据文档澄清（2026-12-22 第四十四轮）

用户反馈：在 `https://sca.orithos.com.au/settings/account?tab=developer` 生成的 API Token 调用部分接口直接
返回 `40302 API tokens cannot call this endpoint. Use a signed-in store user session.`；同时 OpenAPI /
Scalar 参考页的 `POST /api/users` 示例只写 `Authorization: Bearer YOUR_SECRET_TOKEN`，但该接口当时拒绝
Developer 标签页 Token，而“第一个用户”尚未创建时也没有可用的会话 Token。TG 小程序是移动端用户端，
需要从应用端（Bearer 凭据、通常跨源、没有浏览器 Cookie）直接调用接口，包括员工与当前用户信息接口。

### 根因

- 第三轮把 `account`/`auth`/`users`/`roles`/`permissions` 整段设为 session-only，导致 `/api/users`、
  `/api/auth/me`、`/api/account/stores` 等移动端需要的接口对 API Token 一律 `40302`。
- OpenAPI 只有一个同时描述两种凭据的 `bearerAuth`；Scalar 对 Bearer 统一生成 `YOUR_SECRET_TOKEN` 占位，
  没有按接口区分“API Token”与“用户会话 accessToken”。
- 文档没有说明：门店在注册/开通时已有 owner 用户；会话 Token 通过 `POST /api/auth/token` 取得。
- 门店域名的 Next BFF 里，`/api/auth/work-context`、`/api/auth/change-password`、`/api/auth/logout`
  只读取 HttpOnly Cookie，忽略 `Authorization: Bearer`。小程序即使拿到合法会话 Token 或 API Token，
  也会在 BFF 层得到 401/200，而不是到达后端的统一鉴权语义。

### 本轮变更

- **新 `identity` 模块**（`ApiScopeCatalog`）：`identity:read` / `identity:write` 覆盖 `users`、`roles`、
  `permissions`、`auth`、`account` 五个路径段，共 12 个模块 24 个 scope。`identity:write` 包含 read。
  线上升级后的 OpenAPI：`POST /api/users` = `identity:write`，`GET /api/auth/me`、`GET /api/roles`、
  `GET /api/account/stores` = `identity:read`。
- **保留的 session-only 边界**：`/api/admin`、`/api/api-tokens`、`/api/platform`、`/api/tenant`、`/api/pos`、
  `/api/public` 段，以及 `auth` 段内的会话生命周期路径 `/api/auth/work-context`、
  `/api/auth/change-password`、`/api/auth/logout`、`/api/auth/token/logout`。这些路径会签发/吊销或验证
  用户会话，API Token 仍返回 `40302`。平台/租户管理、Token 管理不可被 Token 用来提权或跨店。
- **模块内管理员权限**：`ApiTokenAuthenticationFilter` 为通过 scope 校验的 API Token 构造
  `admin=true` 的 `AuthUser`（与第三轮 `PermissionAccess.hasPermission` 对 API Token 返回 true 的语义一致）。
  因此在已授权模块内，API Token 通过 `AdminAccess.requireAdmin()` 及 `actor.admin()` 判断，例如
  `identity:write` 可完成员工管理、角色/权限管理（含原先只允许管理员会话的子操作）。这是有意的权限升级：
  scope 是唯一授权边界，创建 Token 时 UI/文案明确提示“已授权模块内按门店管理员执行”。
- **路径规范化**：`ApiScopeCatalog.normalizePath` 对 `getRequestURI()` 做 percent-decode、去除
  matrix 参数（`;...`）、折叠 `//`、解析 `.`/`..`、去尾斜杠；`shouldNotFilter`、`isSessionOnlyPath`、
  `moduleForPath`、审计路径和 OpenAPI 判定共用同一规范化结果。防止
  `/api/auth/work-context;v=1`、`/api/%61uth/work-context` 等装饰路径绕过 session-only 判定。
- **OpenAPI 两种安全方案**：`apiTokenAuth`（`orithos_sk_...`）与 `bearerAuth`（用户会话 JWT）。
  模块操作 `security: [apiTokenAuth, bearerAuth]`；session-only 仅 `bearerAuth`；public 为 `[]`。
  两个方案各带 `x-scalar-secret-token`：`<orithos_sk_... from Settings → Account → Developer & API>` 与
  `<store-user accessToken from POST /api/auth/token>`，Scalar 请求示例不再统一显示 `YOUR_SECRET_TOKEN`。
  `ApiDocumentation.DESCRIPTION` / `POST /api/users` / `POST /api/auth/token` 补充凭据选择、
  40301/40302/40310 指引和“首个用户”说明。
- **品牌站文档**：`orithos.com.au/api-docs` 的 Authentication 卡片与新增 “Which credential does this
  endpoint need?” 区块、`/api-docs/reference` 的介绍改为两种 Bearer 凭据、12 个模块、错误码与首个
  owner 的登录路径；模块列表加入 `identity`。
- **Developer & API 面板**：新增 `Select all permissions` / `Clear` 快捷操作（勾选全部 24 个 scope）；
  文案说明已授权模块内为门店管理员权限、仍为 session-only 的接口，以及门店已有 owner。
- **BFF Bearer 支持**：`/api/auth/work-context`、`/api/auth/change-password`、`/api/auth/logout` 在带
  `Authorization: Bearer` 时跳过仅适用于 Cookie 的同源校验，把 Bearer 与公开 Host 头转发给后端，
  原样返回后端 JSON（不把 Token 挪进 Cookie）。无 Bearer 的浏览器 Cookie 流程完全保留；
  `/api/auth/token`、`/api/auth/token/refresh`、`/api/auth/token/logout` 继续由 Next rewrite 直达后端。

### 回答“创建用户的 token 从哪里来”

1. 门店在注册/开通时就已经有 owner 账号（`POST /api/public/signup` 的 `ownerName`/`username`/`password`）。
   自托管首次启动的 vendor 1 `admin` 由 `DataInitializer` 用 `INITIAL_ADMIN_PASSWORD` 播种。
2. 用该已有用户的用户名/密码调用 `POST https://<store>/api/auth/token`，得到 `data.accessToken`（短时会话 JWT）。
   自注册后也可用 `POST /api/auth/bootstrap` + `bootstrapToken` 换同一对 Token。
3. 用 `Authorization: Bearer <accessToken>` 调 `POST /api/users`（管理员或具备 `settings.users` 的角色）；
   或由该登录会话在 Developer & API 创建带 `identity:write` 的 API Token 后调用。
4. Developer 标签页 Token 不是“首个用户”的 Token：Token 管理（`/api/api-tokens`）本身仍是 session-only，
   必须先由已有用户登录。`identity:write` Token 可以创建/管理员工，但无法创建自己或获取平台管理权限。

### 本地验证

- `mvn -q "-Dtest=ApiScopeCatalogTest,ApiTokenAuthenticationFilterTest,ApiTokenCodecTest,ApiTokenRateLimiterTest,ApiTokenServiceValidationTest,WebhookControllerScopeTest,PermissionAccessTest,OpenApiConfigTest,OpenApiModelDocumentationTest" test`：全部通过
  （scope 测试 8、过滤器测试 15、OpenAPI 配置测试 4 等；`ApiTokenAuthenticationFilterTest` 覆盖 identity
  读取/写拒绝、平台与 Token 管理 40302、登录生命周期 40302、装饰路径不可绕过、模块内 admin 语义）。
- `pos-ui`：`npx tsx --test src/lib/auth-bff-bearer.test.ts` 7/7 通过（Bearer 跨源 + 原样 JSON + 租户头；
  Cookie 浏览器流程保留；跨源无 Bearer 仍拒绝）；`npx tsc --noEmit`、针对改动文件的 ESLint 通过。
- `orithos-brand`：`npx tsc --noEmit` 通过。

### 线上验证（SCA 门店，运行版本 `4e340c27`，2026-12-22 14:22 +08；`bb050889` 上也复测通过）

证据：`deliverables/2026-12-22-api-token-identity-scope/live-evidence.json`、
`openapi-check.json`、`developer-ui-check.json`、`brand-docs-after.json` 与两张 UI 截图。

- 部署：SCA `sca.orithos.com.au` 前后端 `/api/public/version` 均为 `4e340c27…`（最终复测；此前的 `bb050889` 也 27/27）
  （我们的 API Token 迭代 `9226b6fb` → BFF Bearer `6de4e4d7` → BFF 租户头 `87579eaa` 已包含在内）。
- OpenAPI：2 个安全方案；485 个操作 = 398 scoped + 51 public + 36 session-only + 0 unavailable
  （本轮前为 377 / 51 / 57）；`/api/users` POST `identity:write` security `apiTokenAuth|bearerAuth`；
  `/api/auth/work-context`、`/api/auth/logout`、`/api/api-tokens`、`/api/platform/metrics/ai` 仅 `bearerAuth`。
- 现场用 owner 会话（`POST /api/auth/token`）创建 3 个短期 Token（identity:read / identity:write /
  catalog:read），全部用后撤销（最终批次 id 119–121，`revoked=true`），会话已退出；证据文件不含明文 Token。
- 27/27 检查符合预期：
  - `identity:read`：`GET /api/users`、`/api/auth/me`、`/api/account/stores`、`/api/roles`、`/api/permissions`
    全部 200/code 0；`POST /api/users`、`DELETE /api/users/999999999` 403/40301（提示缺 `identity:write`）；
    `GET /api/products` 403/40301（缺 `catalog:read`）。
  - `identity:write`：`GET /api/users` 200；`DELETE /api/users/999999999` 与
    `PUT /api/users/999999999/dashboard` 返回 200/40400（已通过 scope 与 AdminAccess 管理员门，业务层找不到
    假 id，未产生业务写入）；`GET /api/api-tokens`、`GET /api/platform/metrics/ai`、
    `POST /api/auth/work-context|change-password|logout`、`POST /api/auth/token/logout` 均 403/40302。
  - `catalog:read`：`GET /api/products` 200，`GET /api/users` 403/40301 提示 `identity:read`；
    跨店（demo host）403/40310；撤销后 401/40100；会话 Bearer `POST /api/auth/logout` 200 且随后
    `/api/auth/me` 401（BFF Bearer 转发生效）。
  - 瞬态：重跑中 `/api/auth/me` 出现过一次 504，立即重跑 27/27 全通过（部署刚切换的瞬时网关超时）。
- 线上 UI（Playwright + 真实 Chrome，1440px）：`/settings/account?tab=developer` 显示
  `Users, roles & sign-in` 卡与 “Select all permissions”；12 模块 × 2 = 24 个复选框，0 已选时点击
  Select all 后 24 个全部勾选；浏览器 console 无错误。截图：`developer-api-tab-selected-all.png`。
- 品牌站：`https://orithos.com.au/api-docs` 已出现 “Which credential does this endpoint need?” 与
  identity 模块；`/api-docs/reference` 的 JS chunk 已包含 “Two Bearer credentials” 新介绍。
  CI：push `5a77609` 触发的既有 `Build and Push Docker Image` 运行成功，随后线上页面更新。
- 说明：没有创建/修改真实员工、角色或其它业务数据；写入面只用不存在的 id 验证已通过权限门。
