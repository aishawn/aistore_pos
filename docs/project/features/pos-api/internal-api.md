# 门店应用内部 API 检查（2026-12-18）

本页记录 Orithos POS 门店应用内部 API 的文档与功能覆盖检查。这里区分两件事：面向已登录门店应用的
内部 API，以及已退役的 `/api/pos/v1` 外部 API。内部 API 不是对外合作伙伴 API。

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
- **功能覆盖：覆盖门店日常主流程，但不是“全门店功能”且不是公开 API。** 同一份生产文档中 437 个
  操作可调用，覆盖认证/账户、商品、价格、库存、销售收银、班次/支付、客户、采购、报表、AI、集成、
  设置和平台管理。库存盘点、webhooks、礼品卡、促销、通知、票据模板、部分客户/供应链/报表写入等
  175 个操作仍被原生账本保护闸门关闭，不能通过 API 使用。
- **对外部集成：不提供。** `/api/pos/v1` 全部返回 HTTP 410，没有外部 API token 或资源读取契约；
  合作伙伴接入需 Orithos 单独签约和开通，当前应用 API 文档不构成对外承诺。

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
  JSON、专用用户获取访问令牌的步骤和 curl 示例。当前没有长期 API Key 发放。
- 新增后端单测覆盖 OpenAPI 元数据、退役操作过滤、模块标签和现有门禁行为；现有
  `LegacyApiWriteProtectionFilterTest` 保持通过。

## 当前 API 覆盖边界

可用的内部 API 业务域（按 OpenAPI 标签）：

- Auth & account、Catalog & inventory、Pricing & promotions、Sales & checkout
- Registers & payments、Customers & accounts、Purchasing & suppliers、Reports & analytics
- AI & insights、Integrations & sync、Settings & configuration、Platform & public

仍由门禁返回 410 的主要功能域（不是本次文档变更造成的，而是现有原生账本边界）：

- 库存盘点、库存列表/外部盘点导入、商品缺货、垃圾桶恢复
- webhooks、礼品卡、促销、通知/推送设备、票据模板/货架标签、厨房屏
- 未来成本/未来价格、限价、批量改价、快捷菜单、安全事件、邮件日志、资源锁
- 客户导出/对账单/合并/客户付款写入；部分供应链写入；部分报表与门店寄存器路由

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

- 仍保留的 426 个操作目前主要依赖生成式 schema；请求/响应字段的业务说明、枚举值和示例尚未逐项补齐。
- 175 个受门禁保护的功能域如果必须通过 API 提供，需要产品确定优先级并建设原生接口。
- 合作伙伴 API 是否恢复、开放哪些资源与 scope，需要单独的产品和安全决策；本轮没有创建对外 API。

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

## 后续方案

目标：把“文档可信、凭证可控、缺失接口可补齐”分阶段落地。旧接口不能因为文档里删掉了就重新
打开；任何写入能力都要经过原生实现、权限/租户范围、幂等、审计和验收。

### 阶段 0：文档准确性（本轮已完成）

- OpenAPI 只发布运行时真正可调用的操作；运行时门禁和文档共用同一判定，避免 410 路由继续出现。
- 修正 server URL、标题、版本、说明、安全方案、业务模块标签和生成式摘要。
- 文档页说明认证、响应信封、租户范围、当前模块和退役边界。

### 阶段 1：API 访问与协作

当前可用路径（已写入 Developer & API 页面）：

1. 管理员在 Settings → Users 创建专用门店用户，并在 Settings → Roles 分配最小权限。
2. 脚本调用 `POST /api/auth/token`，从 JSON 响应取得 `accessToken` 和 `refreshToken`；浏览器继续使用
   `POST /api/auth/login` 下发的 HttpOnly Cookie 会话。
3. 请求头使用 `Authorization: Bearer <accessToken>`；过期后用 `POST /api/auth/token/refresh` 换取新令牌，
   需要撤销时用 `POST /api/auth/token/logout`。
4. 访问令牌默认 24 小时（可用 `JWT_ACCESS_TOKEN_TTL_MINUTES` 配置）；刷新令牌默认 365 天。
5. 浏览器跨域调用还要求部署端把来源加入 `CORS_ALLOWED_ORIGINS`；服务端脚本调用不受浏览器 CORS 影响。

建议下一步：**scoped API Token（需 owner 确认后单独实施）**

- 目的：让同事或脚本不共享用户密码，可独立撤销，并按范围限制能力。
- 安全设计：高熵随机令牌，只保存哈希，页面只展示一次；绑定 user/vendor/outlet；继承活用户权限；
  提供只读/读写两种 scope；支持 30/90/365 天过期、`last_used_at`、`revoked_at` 和创建/撤销审计。
- 失效规则：用户删除、密码修改、角色变更或令牌撤销后立即失效；跨店请求返回 403；只读令牌拒绝写请求。
- 接口与 UI：Settings → Account → Developer & API 增加令牌列表、创建、撤销；后端提供创建/列表/撤销
  接口；OpenAPI 增加 `bearerAuth` 示例。
- 不采用的方案：把现有用户 JWT 直接延长有效期、把令牌写进前端代码、或复用旧 `/api/pos/v1` 的外部
  token 契约。

### 阶段 2：补齐最需要的原生 API 域

按业务需求排序，先做只读再做写入；每个域完成后再从门禁中移除对应退役路径：

**P0：库存盘点与库存列表**

- 盘点会话列表/详情、库存列表、盘点计数和完成前的只读视图。
- 先确认 UI 中仍引用 `GET /api/stocktakes*`、`GET /api/stock-list*` 的页面是否仍可达，避免为死页面
  建设 API。

**P1：Webhook / 礼品卡 / 促销**

- Webhook：注册、列表、停用、重试记录；需要签名、重放保护和投递审计。
- 礼品卡：查询、发放、核销/退款关联，必须绑定门店和审计。
- 促销：活动/类别读取优先，写入需要价格/折扣计算和幂等。

**P2：其余管理工具**

- 未来成本/未来价格、限价、批量改价、快捷菜单、厨房屏、货架标签、资源锁等。按实际客户需求排期，
  不为“接口数量完整”而恢复。

每个域的验收清单：权限、vendor/outlet 隔离、输入校验、幂等性（写入）、审计、错误码、后端单测、
前端调用点、OpenAPI 说明和线上只读回归。

### 阶段 3：文档深度

- 对高频接口补 `@Operation` / `@Parameter` / `@Schema` 业务说明、枚举、示例和错误响应。
- 在文档页增加错误码表、权限说明、常见请求示例和变更记录。
- 增加 OpenAPI 校验：不得出现退役操作、每个操作必须有标签、字段说明覆盖率可度量。

### 阶段 4：合作伙伴 API（仅在业务确认后）

如果确实要面向第三方开放 API，建议单独的 `/api/partner/v1`，不要复用门店内部会话令牌：

- API Key / OAuth2、scope、速率限制、配额、Webhook、沙箱、版本管理和废弃策略。
- 独立的数据最小化契约和审计；默认只读，写入按域审批。
- 先做商品/库存/销售只读试点，再评估写入；与内部 API 的发布节奏分离。
