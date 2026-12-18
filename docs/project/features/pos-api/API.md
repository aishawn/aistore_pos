# Orithos POS API

**Status: retired.** The former `/api/pos/v1` external API depended on Odoo for resource reads, quotes, sales, inventory, and purchase operations. Requests to its old base path now return HTTP `410 Gone` with a migration message.

Use the authenticated, tenant-scoped Orithos store APIs documented in the application OpenAPI document. No Odoo fallback is available.

## Internal application API

The store application API is a separate interface from the retired partner API. It is used by the signed-in
Orithos POS web application (and controlled services), is tenant-scoped from the authenticated user, and
returns the `{ code, message, data }` envelope. Direct clients use the access token issued by
`POST /api/auth/token` as a Bearer token. Browser sign-in continues to use `POST /api/auth/login`,
which sets HttpOnly session cookies through the Next.js BFF and does not return tokens in the JSON body.

For long-running integrations, create a scoped store API token in
`Settings → Account → Developer & API` (or `POST /api/api-tokens` with a signed-in user that has
`settings.integrations`). Send the one-time `orithos_sk_...` value as
`Authorization: Bearer orithos_sk_...`. API tokens are bound to one store and outlet, carry module
`read`/`write` scopes, expire, and can be revoked immediately. Each token defaults to 120 requests per
minute and 10,000 requests per day; exhausted limits return HTTP 429 with `Retry-After`. Token
management, account/staff/platform routes and administrator-only operations require a signed-in user
session rather than an API token. See [internal-api.md](internal-api.md) for the scope catalog and audit
model.

The stock domain now exposes tenant-scoped `GET /api/stock-list`, `GET /api/stock-list/export`,
`PATCH /api/stock-list/{id}` and the Express stocktake routes (`POST /api/stocktakes/express`,
`GET /api/stocktakes/{id}/express`, `GET /api/stocktakes/{id}/product-search`,
`POST /api/stocktakes/{id}/scan`). The active store UI uses `/api/products` and
`/api/products/{id}/inventory` for the main stocktake workflow. Legacy stocktake list/CRUD and
external-stocktake import/export remain retired until a separate native design is implemented.

Bulk price editing is available through `GET /api/bulk-price-edit` and
`PATCH /api/bulk-price-edit/prices`. Store sessions need `stock.products.view` /
`stock.products.edit`; API tokens use `pricing:read` / `pricing:write`. The query and write are
limited to the authenticated vendor and outlet, and successful changes are recorded in product
revisions. Other legacy bulk-price-edit routes remain retired.

Product catalog writes (create, update, delete, prices, barcodes, tags, suppliers, and competition
prices) are validated against the authenticated vendor and outlet. Inventory adjust/list/set
endpoints also use the current outlet, and barcode availability plus tag/supplier associations are
validated against that outlet. Product list `stockQuantity` still aggregates across the vendor's
outlets.

Promotion definitions are available read-only through `GET /api/promotions` and
`GET /api/promotions/{id}` with the `pricing:read` token scope. Promotion categories are available
through `/api/promotion-categories`; reads require `settings.view`, writes require `settings.store`,
and both are scoped to the current vendor and outlet. Promotion writes (create, update, delete,
activate/deactivate, clone) remain retired until pricing/discount calculation and idempotency are
designed.

Gift card queries and movements are available through `GET /api/gift-cards`,
`GET /api/gift-cards/{id}`, and `GET /api/gift-cards/movements` with the `customers:read` token
scope and the `customers.gift_cards` store permission. The queries are bound to the authenticated
vendor and outlet. Gift card issuance, redemption/refund linkage, import and export remain retired
until their amount, idempotency, and audit rules are designed.

Webhook registration, listing, deactivation, delivery audit, and a test event are available through
`/api/webhooks`; store admins need `settings.integrations`, while API tokens use
`integrations:read`/`integrations:write`. Signing secrets are encrypted at rest and shown only once.
Current events are `product.created`, `product.updated`, `product.deleted`, `inventory.adjusted`,
`inventory.replaced`, `sale.completed`, `refund.completed`, and `webhook.test`; other business events
are not wired yet. Legacy webhook update and activation routes remain retired.

The generated OpenAPI document now defines the shared `ApiError` envelope, standard error
responses, rate-limit headers, and field-level descriptions/examples for the main store models.
Remaining generated schemas continue to be documented incrementally.

The public developer entry point is the brand site at <https://orithos.com.au/api-docs>; the POS
`/api-docs` route now redirects there. Each store's `/openapi.json` remains the live generated OpenAPI
document. Spring controller routes that the native-pos-only gate answers with HTTP 410 are excluded from
the generated document. Self-serve scoped API tokens are available through this application API; contracted
partner SLAs, onboarding and higher-volume quotas remain separate. See
[internal-api.md](internal-api.md) for the current coverage inventory and remaining gaps.
