# 门店应用内部 API 检查（2026-12-18）

本页记录 Orithos POS 门店应用内部 API 的文档与功能覆盖检查。这里区分两件事：面向已登录门店应用的
内部 API，以及已退役的 `/api/pos/v1` 外部 API。内部 API 不是对外合作伙伴 API。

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
- 新增后端单测覆盖 OpenAPI 元数据、退役操作过滤、模块标签和现有门禁行为；现有
  `LegacyApiWriteProtectionFilterTest` 保持通过。

## 当前 API 覆盖边界

可用的内部 API 业务域（按 OpenAPI 标签）：

- Auth & account、Catalog & inventory、Pricing & promotions、Sales & checkout
- Registers & payments、Customers & gift cards、Purchasing & suppliers、Reports & analytics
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

- 仍保留的 437 个操作目前主要依赖生成式 schema；请求/响应字段的业务说明、枚举值和示例尚未逐项补齐。
- 175 个受门禁保护的功能域如果必须通过 API 提供，需要产品确定优先级并建设原生接口。
- 合作伙伴 API 是否恢复、开放哪些资源与 scope，需要单独的产品和安全决策；本轮没有创建对外 API。
