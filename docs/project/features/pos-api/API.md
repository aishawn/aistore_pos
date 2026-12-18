# Orithos POS API

**Status: retired.** The former `/api/pos/v1` external API depended on Odoo for resource reads, quotes, sales, inventory, and purchase operations. Requests to its old base path now return HTTP `410 Gone` with a migration message.

Use the authenticated, tenant-scoped Orithos store APIs documented in the application OpenAPI document. No Odoo fallback is available.

## Internal application API

The store application API is a separate interface from the retired partner API. It is used by the signed-in
Orithos POS web application (and controlled services), is tenant-scoped from the authenticated user, and
returns the `{ code, message, data }` envelope. Direct clients use the access token issued by
`POST /api/auth/login` as a Bearer token.

The store's `/api-docs` page is the human entry point; `/openapi.json` is the live generated OpenAPI
document. Spring controller routes that the native-pos-only gate answers with HTTP 410 are excluded from
the generated document. Partner integrations remain separate and are provisioned by Orithos; they are not
issued through this application API. See [internal-api.md](internal-api.md) for the current coverage
inventory and remaining gaps.
