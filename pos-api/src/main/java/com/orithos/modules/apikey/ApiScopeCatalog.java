package com.orithos.modules.apikey;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Coarse module scopes for long-lived store API tokens.
 *
 * <p>Each module has a {@code read} and a {@code write} scope. A write scope also
 * permits reads for that module. The runtime filter resolves the first path
 * segment after {@code /api/} to a module, so every active controller must be
 * listed here or it is denied by default.</p>
 */
public final class ApiScopeCatalog {

    public record Module(
            @Schema(description = "Module key used in scope names.", example = "catalog")
            String key,
            @Schema(description = "Human-readable module label.")
            String label,
            @Schema(description = "Module description.")
            String description) {
    }

    public record ScopeGroup(
            @Schema(description = "Module key used in scope names.", example = "catalog")
            String key,
            @Schema(description = "Human-readable module label.")
            String label,
            @Schema(description = "Module description.")
            String description,
            @Schema(description = "Scope granting read access to this module.", example = "catalog:read")
            String readScope,
            @Schema(description = "Scope granting write access to this module; write includes read.",
                    example = "catalog:write")
            String writeScope) {
    }

    private static final List<Module> MODULES = List.of(
            new Module("catalog", "Catalog", "Products, classifications and product data."),
            new Module("inventory", "Inventory", "Stock lists, stocktakes, backorders and replenishment."),
            new Module("pricing", "Pricing & promotions", "Price lists, taxes, promotions and competitor prices."),
            new Module("sales", "Sales", "Sell screen, checkout quotes, sales and refunds."),
            new Module("registers", "Registers & payments", "Registers, closures, payment methods and EFTPOS."),
            new Module("customers", "Customers", "Customers, account payments and statements."),
            new Module("purchasing", "Purchasing", "Suppliers, purchase orders and supply-chain plans."),
            new Module("reports", "Reports", "Store sales, purchasing and profit reports."),
            new Module("ai", "AI & insights", "Assistant, forecasts, invoice scans and recommendations."),
            new Module("integrations", "Integrations", "Shopfront sync, connectors, webhooks and sync health."),
            new Module("settings", "Settings", "Store settings, receipt templates, devices and displays."));

    private static final Map<String, String> MODULE_BY_SEGMENT = moduleSegments();

    /**
     * Store-user surfaces that are deliberately not available to API tokens.
     * Account, staff, platform and token administration need a signed-in user
     * and step-up protections that a long-lived key should not bypass.
     */
    private static final Set<String> SESSION_ONLY_SEGMENTS = Set.of(
            "account", "admin", "api-tokens", "auth", "permissions", "platform",
            "pos", "public", "roles", "tenant", "users");

    private ApiScopeCatalog() {
    }

    public static List<Module> modules() {
        return MODULES;
    }

    public static List<ScopeGroup> groups() {
        List<ScopeGroup> groups = new ArrayList<>(MODULES.size());
        for (Module module : MODULES) {
            groups.add(new ScopeGroup(module.key(), module.label(), module.description(),
                    readScope(module.key()), writeScope(module.key())));
        }
        return List.copyOf(groups);
    }

    public static String readScope(String module) {
        return module + ":read";
    }

    public static String writeScope(String module) {
        return module + ":write";
    }

    public static String scopeName(String module, boolean write) {
        return write ? writeScope(module) : readScope(module);
    }

    public static Set<String> allScopeNames() {
        Set<String> scopes = new LinkedHashSet<>();
        for (Module module : MODULES) {
            scopes.add(readScope(module.key()));
            scopes.add(writeScope(module.key()));
        }
        return Set.copyOf(scopes);
    }

    public static boolean isValidScope(String scope) {
        return scope != null && allScopeNames().contains(scope);
    }

    public static boolean isWriteMethod(String method) {
        if (method == null) {
            return true;
        }
        String normalized = method.toUpperCase(Locale.ROOT);
        return !("GET".equals(normalized) || "HEAD".equals(normalized) || "OPTIONS".equals(normalized));
    }

    /** Returns the module for the path, or empty when no token scope is defined. */
    public static java.util.Optional<String> moduleForPath(String path) {
        String segment = firstSegment(path);
        if (segment == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.ofNullable(MODULE_BY_SEGMENT.get(segment));
    }

    /** True for paths that require a signed-in store user rather than an API token. */
    public static boolean isSessionOnlyPath(String path) {
        String segment = firstSegment(path);
        return segment != null && SESSION_ONLY_SEGMENTS.contains(segment);
    }

    public static boolean allows(Set<String> tokenScopes, String module, boolean write) {
        if (tokenScopes == null || module == null) {
            return false;
        }
        if (tokenScopes.contains(writeScope(module))) {
            return true;
        }
        return !write && tokenScopes.contains(readScope(module));
    }

    private static String firstSegment(String path) {
        if (path == null || !path.startsWith("/api/")) {
            return null;
        }
        String rest = path.substring("/api/".length());
        int slash = rest.indexOf('/');
        String segment = slash >= 0 ? rest.substring(0, slash) : rest;
        return segment.isBlank() ? null : segment;
    }

    private static Map<String, String> moduleSegments() {
        Map<String, String> map = new LinkedHashMap<>();
        assign(map, "catalog", "products", "classifications");
        assign(map, "inventory", "product-backorders", "stock-list", "stocktakes",
                "external-stocktakes", "replenishment");
        assign(map, "pricing", "bulk-price-edit", "buying-periods", "capped-pricing",
                "competition-prices", "future-costs", "future-prices", "price-lists",
                "price-sets", "promotion-categories", "promotions", "tax-rates");
        assign(map, "sales", "sales", "sell");
        assign(map, "registers", "eftpos", "payment-methods", "register-closures",
                "registers", "retail", "sale-keys");
        assign(map, "customers", "customer-payments", "customers", "gift-cards", "statements");
        assign(map, "purchasing", "order-reviews", "orders", "suppliers", "supply-chain");
        assign(map, "reports", "reports");
        assign(map, "ai", "ai", "invoice-scans");
        assign(map, "integrations", "host", "host-connections", "integrations",
                "sync-health", "vendor-connections", "webhooks");
        assign(map, "settings", "barcode-templates", "customer-displays", "kitchen-screens",
                "mail-log", "notifications", "outlets", "push-devices", "quick-menu",
                "receipts", "resources", "security-events", "settings", "shelf-tickets",
                "ticket-template-pages", "ticket-templates", "transferees");
        return Map.copyOf(map);
    }

    private static void assign(Map<String, String> map, String module, String... segments) {
        for (String segment : segments) {
            if (map.put(segment, module) != null) {
                throw new IllegalStateException("API segment assigned to more than one module: " + segment);
            }
        }
    }
}
