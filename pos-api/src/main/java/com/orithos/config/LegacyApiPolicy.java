package com.orithos.config;

import java.util.Set;

/**
 * Central decision for routes intentionally retired by the native-pos-only gate.
 *
 * <p>The request filter uses this at runtime, and the OpenAPI customizer uses the
 * same decision so the published document does not advertise endpoints that
 * answer HTTP 410.</p>
 */
final class LegacyApiPolicy {
    private static final Set<String> LEGACY_PREFIXES = Set.of(
            "/api/barcode-templates", "/api/bulk-price-edit", "/api/buying-periods",
            "/api/capped-pricing", "/api/classifications", "/api/customer-displays",
            "/api/customer-payments", "/api/customers", "/api/external-stocktakes",
            "/api/future-costs", "/api/future-prices", "/api/gift-cards", "/api/host",
            "/api/host-connections", "/api/kitchen-screens",
            "/api/mail-log", "/api/notifications", "/api/order-reviews", "/api/orders",
            "/api/outlets", "/api/payment-methods", "/api/price-lists", "/api/price-sets",
            "/api/product-backorders", "/api/products", "/api/promotion-categories",
            "/api/promotions", "/api/push-devices", "/api/quick-menu", "/api/receipts",
            "/api/register-closures", "/api/registers", "/api/reports", "/api/resources",
            "/api/sale-keys", "/api/sales", "/api/security-events", "/api/settings",
            "/api/shelf-tickets", "/api/statements", "/api/stock-list", "/api/stocktakes",
            "/api/suppliers", "/api/supply-chain", "/api/tax-rates", "/api/ticket-template-pages",
            "/api/ticket-templates", "/api/transferees", "/api/trashed-items", "/api/pos/v1",
            "/api/vendor-connections", "/api/webhooks");

    /**
     * Shopfront and sample-data handlers that still exist in the codebase but always answer
     * HTTP 410. They must not be advertised as callable operations.
     */
    private static final Set<String> ALWAYS_GONE_GETS = Set.of(
            "/api/integrations/shopfront/snapshot",
            "/api/integrations/shopfront/data",
            "/api/integrations/shopfront/match-status",
            "/api/integrations/shopfront/sales:native-day-totals",
            "/api/integrations/shopfront/sales:native-day-diff");
    private static final Set<String> ALWAYS_GONE_POSTS = Set.of(
            "/api/integrations/shopfront/products:split-aliases",
            "/api/integrations/shopfront/products:import-unmapped",
            "/api/integrations/shopfront/products:link-suppliers",
            "/api/integrations/shopfront/sales:promote-native",
            "/api/integrations/shopfront/purchase-orders:promote-native",
            "/api/integrations/shopfront/mirror:sync-sale-money",
            "/api/integrations/shopfront/mirror:copy",
            "/api/tenant/sample-data/purge");

    private LegacyApiPolicy() {
    }

    static boolean isRetired(String path, String method) {
        if ("GET".equalsIgnoreCase(method)
                && (ALWAYS_GONE_GETS.contains(path)
                || path.matches("/api/integrations/shopfront/import-runs/[0-9]+"))) {
            return true;
        }
        if ("POST".equalsIgnoreCase(method) && ALWAYS_GONE_POSTS.contains(path)) {
            return true;
        }
        // Orders now have vendor-scoped Orithos handlers and are the native
        // purchasing ledger. Keep unrelated Classic endpoints behind the gate.
        if (path.equals("/api/orders") || path.startsWith("/api/orders/")) {
            return false;
        }
        // Supplier CRUD, import, product links, and merge all derive vendor
        // scope from the authenticated user in SupplierController/Service.
        if (path.equals("/api/suppliers") || path.startsWith("/api/suppliers/")) {
            return false;
        }
        // Only scoped sales reads and the validated checkout workflow are live.
        // Legacy sale create/update endpoints accept client-authored ledger values.
        if (path.equals("/api/sales") || path.startsWith("/api/sales/")) {
            return !"GET".equalsIgnoreCase(method)
                    && !("POST".equalsIgnoreCase(method)
                    && (path.equals("/api/sales/quote") || path.equals("/api/sales/checkout")
                    || path.matches("/api/sales/[0-9]+/refunds")));
        }
        // These read endpoints are used by the native purchasing UI. Their
        // controllers scope results to the authenticated tenant; keep writes
        // and supplier detail endpoints behind the legacy gate until audited.
        if ("GET".equalsIgnoreCase(method)
                && (path.equals("/api/suppliers") || path.equals("/api/outlets"))) {
            return false;
        }
        // Orithos is the live catalogue for Demo/SKR after Shopfront sync.
        // ProductController scopes list/detail/writes to the authenticated outlet.
        if (path.equals("/api/products") || path.startsWith("/api/products/")) {
            return false;
        }
        // Brand / category / family / tag CRUD is outlet-scoped via ClassificationService.
        if (path.equals("/api/classifications") || path.startsWith("/api/classifications/")) {
            return false;
        }
        if (path.equals("/api/supply-chain/plan")
                || path.equals("/api/supply-chain/settings")
                || path.matches("/api/supply-chain/suppliers/[0-9]+/cart")) {
            return false;
        }
        if (path.equals("/api/retail/registers") || path.startsWith("/api/retail/registers/")) {
            return false;
        }
        // Orithos retail close writes register_closure rows; history/detail are outlet-scoped reads.
        if ("GET".equalsIgnoreCase(method)
                && (path.equals("/api/register-closures") || path.matches("/api/register-closures/[0-9]+"))) {
            return false;
        }
        if ("PUT".equalsIgnoreCase(method) && path.matches("/api/register-closures/[0-9]+/note")) {
            return false;
        }
        // Shopfront imports have dedicated token-authenticated handlers rather
        // than the legacy Classic API's general write surface.
        if (path.equals("/api/integrations/shopfront") || path.startsWith("/api/integrations/shopfront/")) {
            return false;
        }
        // Connector configuration uses authenticated store permissions and the
        // runner callbacks use their own service/run tokens, so they are not
        // part of the retired Classic integration bridge.
        if (path.equals("/api/integrations/connectors") || path.startsWith("/api/integrations/connectors/")) {
            return false;
        }
        // The AI-only Shopfront bridge is an active, permission-scoped controller
        // (GET view / save credentials / test / sync-now). Its service enforces
        // AI_ONLY, so the broad legacy-integration gate must not hide it with 410.
        if (path.equals("/api/integrations/shopfront-ai")
                || path.startsWith("/api/integrations/shopfront-ai/")) {
            return false;
        }
        // Outlet-scoped Orithos ledger reports are live; keep Classic/reference
        // reporting routes (POST /api/reports, saved-report CRUD, etc.) gated.
        if ("GET".equalsIgnoreCase(method)
                && (path.equals("/api/reports/native-overview")
                || path.equals("/api/reports/native-sales-history")
                || path.equals("/api/reports/profit-leaks")
                || path.equals("/api/reports/purchase")
                || path.equals("/api/reports/daily-sales")
                || path.equals("/api/reports/weekly-sales")
                || path.equals("/api/reports/last-week-sales")
                || path.equals("/api/reports/last-month-sales")
                || path.equals("/api/reports/this-month-sales"))) {
            return false;
        }
        // Customer directory / groups / price lists are native Orithos after
        // Shopfront sync. Controllers scope rows to the authenticated outlet.
        // Keep statements/export/payment side-paths gated until audited.
        if (path.equals("/api/tax-rates") || path.startsWith("/api/tax-rates/")) {
            return false;
        }
        if (path.equals("/api/buying-periods") || path.startsWith("/api/buying-periods/")) {
            return false;
        }
        // Orithos Settings 1:1 — company KV, catalogues, enterprise/push, import promote.
        // Controllers require authenticated vendor scope / settings.* permissions.
        if (path.equals("/api/settings") || path.startsWith("/api/settings/")) {
            return false;
        }
        if (path.equals("/api/payment-methods") || path.startsWith("/api/payment-methods/")) {
            return false;
        }
        if (path.equals("/api/outlets") || path.startsWith("/api/outlets/")) {
            return false;
        }
        if (("GET".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method))
                && path.matches("/api/registers/[0-9]+/payment-methods")) {
            return false;
        }
        if (path.equals("/api/registers") || path.startsWith("/api/registers/")) {
            return !(("GET".equalsIgnoreCase(method)
                    && (path.equals("/api/registers") || path.matches("/api/registers/[0-9]+")))
                    || ("POST".equalsIgnoreCase(method) && path.equals("/api/registers"))
                    || ("PUT".equalsIgnoreCase(method)
                    && (path.matches("/api/registers/[0-9]+")
                    || path.matches("/api/registers/[0-9]+/(invoice-number|surcharging)")))
                    || ("DELETE".equalsIgnoreCase(method) && path.matches("/api/registers/[0-9]+")));
        }
        if (path.equals("/api/receipts") || path.startsWith("/api/receipts/")
                || path.equals("/api/statements") || path.startsWith("/api/statements/")
                || path.equals("/api/sale-keys") || path.startsWith("/api/sale-keys/")
                || path.equals("/api/transferees") || path.startsWith("/api/transferees/")
                || path.equals("/api/customer-displays") || path.startsWith("/api/customer-displays/")
                || path.equals("/api/barcode-templates") || path.startsWith("/api/barcode-templates/")
                || path.equals("/api/price-sets") || path.startsWith("/api/price-sets/")
                || path.equals("/api/promotion-categories") || path.startsWith("/api/promotion-categories/")) {
            return false;
        }
        if (path.equals("/api/customers")
                || path.matches("/api/customers/[0-9]+")
                || path.matches("/api/customers/[0-9]+/(recent-sales|revisions)")
                || path.equals("/api/customers/statements/preview")
                || path.equals("/api/customers/export")
                || path.equals("/api/customers/groups")
                || path.matches("/api/customers/groups/[0-9]+")
                || path.matches("/api/customers/groups/[0-9]+/revisions")
                || path.equals("/api/price-lists")
                || path.matches("/api/price-lists/[0-9]+")) {
            return false;
        }
        if ("GET".equalsIgnoreCase(method)
                && (path.equals("/api/customer-payments")
                || path.matches("/api/customer-payments/[0-9]+")
                || path.matches("/api/customer-payments/[0-9]+/allocations"))) {
            return false;
        }
        if (path.equals("/api/integrations") || path.startsWith("/api/integrations/")) {
            return true;
        }
        // Native, tenant-scoped stock endpoints. The legacy stocktake list/CRUD and
        // external-stocktake import/export remain retired.
        if (isNativeStockList(path, method) || isNativeExpressStocktake(path, method)) {
            return false;
        }
        if (isNativePromotionRead(path, method)) {
            return false;
        }
        if (isNativeGiftCardRead(path, method)) {
            return false;
        }
        if (isNativeFuturePriceCostRead(path, method)) {
            return false;
        }
        if (isNativeKitchenScreenRead(path, method)) {
            return false;
        }
        if (isNativeWebhook(path, method)) {
            return false;
        }
        if (isNativeBulkPriceEdit(path, method)) {
            return false;
        }
        if (isNativeManagementRead(path, method)) {
            return false;
        }
        if ("GET".equalsIgnoreCase(method) && path.equals("/api/capped-pricing")) {
            return false;
        }
        return LEGACY_PREFIXES.stream().anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"));
    }

    private static boolean isNativeStockList(String path, String method) {
        if ("GET".equalsIgnoreCase(method)
                && (path.equals("/api/stock-list") || path.equals("/api/stock-list/export"))) {
            return true;
        }
        return "PATCH".equalsIgnoreCase(method) && path.matches("/api/stock-list/[0-9]+");
    }

    private static boolean isNativeExpressStocktake(String path, String method) {
        if ("POST".equalsIgnoreCase(method) && path.equals("/api/stocktakes/express")) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method)
                && path.matches("/api/stocktakes/[0-9]+/(express|product-search)")) {
            return true;
        }
        return "POST".equalsIgnoreCase(method) && path.matches("/api/stocktakes/[0-9]+/scan");
    }

    private static boolean isNativePromotionRead(String path, String method) {
        return "GET".equalsIgnoreCase(method)
                && (path.equals("/api/promotions") || path.matches("/api/promotions/[0-9]+"));
    }

    private static boolean isNativeGiftCardRead(String path, String method) {
        return "GET".equalsIgnoreCase(method)
                && (path.equals("/api/gift-cards")
                        || path.equals("/api/gift-cards/movements")
                        || path.equals("/api/gift-cards/export")
                        || path.equals("/api/gift-cards/import-template")
                        || path.matches("/api/gift-cards/[0-9]+"));
    }

    private static boolean isNativeFuturePriceCostRead(String path, String method) {
        return "GET".equalsIgnoreCase(method)
                && (path.equals("/api/future-prices") || path.equals("/api/future-costs"));
    }

    private static boolean isNativeKitchenScreenRead(String path, String method) {
        return "GET".equalsIgnoreCase(method)
                && (path.equals("/api/kitchen-screens")
                        || path.matches("/api/kitchen-screens/[0-9]+"));
    }

    private static boolean isNativeWebhook(String path, String method) {
        if ("POST".equalsIgnoreCase(method) && path.equals("/api/webhooks")) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method) && path.equals("/api/webhooks")) {
            return true;
        }
        if ("DELETE".equalsIgnoreCase(method) && path.matches("/api/webhooks/[0-9]+")) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method) && path.matches("/api/webhooks/[0-9]+/deliveries")) {
            return true;
        }
        return "POST".equalsIgnoreCase(method) && path.matches("/api/webhooks/[0-9]+/test");
    }

    private static boolean isNativeBulkPriceEdit(String path, String method) {
        if ("GET".equalsIgnoreCase(method) && path.equals("/api/bulk-price-edit")) {
            return true;
        }
        return "PATCH".equalsIgnoreCase(method) && path.equals("/api/bulk-price-edit/prices");
    }

    /**
     * Outlet-scoped read endpoints for management tools. Their list/detail handlers
     * derive the outlet from the authenticated principal; writes remain retired.
     */
    private static boolean isNativeManagementRead(String path, String method) {
        if (!"GET".equalsIgnoreCase(method)) {
            return false;
        }
        return path.matches("/api/(product-backorders|push-devices|shelf-tickets"
                + "|ticket-templates|ticket-template-pages|order-reviews)(/[0-9]+)?")
                || path.equals("/api/quick-menu");
    }
}
