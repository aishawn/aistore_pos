package com.orithos.config;

import io.swagger.v3.oas.models.tags.Tag;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Curated documentation metadata for the generated internal OpenAPI document. */
final class ApiDocumentation {
    record ApiTag(String name, String description) {
    }

    static final String TITLE = "Orithos POS API";
    static final String VERSION = "1.0.0";
    static final String DESCRIPTION = """
            Internal API for the Orithos POS store application.

            Authentication: direct API clients call POST /api/auth/token with a store user's credentials
            and receive `accessToken` and `refreshToken` in the JSON envelope. Send
            `Authorization: Bearer <accessToken>` on each request and refresh with
            POST /api/auth/token/refresh. The web application's POST /api/auth/login route goes through
            the Next.js BFF and sets HttpOnly session cookies instead of returning tokens in the body.
            Public routes and service-token integration callbacks use their own credentials; operations
            marked with an empty security requirement do not accept the store-user Bearer token.

            Scope and permissions: store operations derive the vendor and outlet scope from the
            authenticated user. Role permissions still apply; a valid token does not grant access to
            another store's data.

            Response envelope: JSON responses use `{ code, message, data }`. A `code` of 0 means success.
            Business failures can return HTTP 200 with a non-zero `code`, so callers must check both the
            HTTP status and the envelope code. Paged results use `{ items, total, page, size }`.

            Retired APIs: Classic POS routes outside the native Orithos ledger return HTTP 410 and are
            excluded from this document. The former Odoo-backed external /api/pos/v1 API is retired.
            Partner integrations are provisioned separately by Orithos.
            """;

    static final List<ApiTag> TAGS = List.of(
            new ApiTag("Auth & account",
                    "API token issuance, sign-in, token refresh, account-to-store access, users, roles, and permissions."),
            new ApiTag("Catalog & inventory",
                    "Products, classifications, supplier product offers, inventory levels, adjustments, and inventory history."),
            new ApiTag("Pricing & promotions",
                    "Price lists, price sets, tax rates, buying periods, competitor prices, and promotion categories."),
            new ApiTag("Sales & checkout",
                    "Sell screen, checkout quotes, sales history, refunds, and receipt expiry review."),
            new ApiTag("Registers & payments",
                    "Register sessions, closures, payment methods, EFTPOS connectors, and sale keys."),
            new ApiTag("Customers & accounts",
                    "Customers, customer groups, account payment history, and statements."),
            new ApiTag("Purchasing & suppliers",
                    "Suppliers, purchase orders, receiving, and supply-chain planning."),
            new ApiTag("Reports & analytics",
                    "Store sales, purchasing, and profit reports."),
            new ApiTag("AI & insights",
                    "Assistant, forecasts, replenishment, invoice capture, retail shadow, and wine guidance."),
            new ApiTag("Integrations & sync",
                    "Shopfront sync, data-source connectors, and sync health. Service callbacks use dedicated integration tokens."),
            new ApiTag("Settings & configuration",
                    "Store, company, push and import settings, receipts, label templates, displays, and outlets."),
            new ApiTag("Platform & public",
                    "Store provisioning, platform operations and audit, public sign-up, and runtime version."));

    private static final Map<String, ApiTag> CONTROLLER_TAGS = buildControllerTags();

    private ApiDocumentation() {
    }

    static List<Tag> swaggerTags() {
        return TAGS.stream().map(tag -> new Tag().name(tag.name()).description(tag.description())).toList();
    }

    static ApiTag tagFor(Class<?> controllerType) {
        if (controllerType != null) {
            ApiTag mapped = CONTROLLER_TAGS.get(controllerType.getSimpleName());
            if (mapped != null) {
                return mapped;
            }
            String fallback = controllerType.getSimpleName().replaceFirst("Controller$", "");
            if (!fallback.isBlank()) {
                return new ApiTag(humanize(fallback), null);
            }
        }
        return new ApiTag("Other", null);
    }

    static String humanize(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return "";
        }
        String spaced = identifier
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replace('_', ' ');
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1).toLowerCase(Locale.ROOT);
    }

    private static Map<String, ApiTag> buildControllerTags() {
        Map<String, ApiTag> map = new HashMap<>();
        assign(map, "Auth & account",
                "AuthController", "AccountStoresController", "UserController", "RoleController");
        assign(map, "Catalog & inventory",
                "ProductController", "ClassificationController", "ShopfrontProductOfferController",
                "StocktakeController", "StockListController", "ExternalStocktakeController",
                "ProductBackorderController", "TrashedItemController");
        assign(map, "Pricing & promotions",
                "PriceListController", "PriceSetController", "TaxRateController", "BuyingPeriodController",
                "PromotionController", "PromotionCategoryController", "CompetitorPriceController",
                "CompetitorAutomationController", "CappedPriceController", "BulkPriceEditController",
                "FuturePriceController", "FutureCostController");
        assign(map, "Sales & checkout",
                "SellController", "SaleController", "ReceiptExpiryReviewController");
        assign(map, "Registers & payments",
                "RetailRegisterController", "RegisterController", "RegisterClosureController",
                "RegisterPaymentMethodController", "RetailPaymentMethodController", "PaymentMethodController",
                "RetailEftposController", "EftposConnectorController", "SaleKeysController");
        assign(map, "Customers & accounts",
                "CustomerController", "CustomerPaymentController", "GiftCardController", "StatementController");
        assign(map, "Purchasing & suppliers",
                "SupplierController", "OrderController", "OrderReviewController", "SupplyChainController");
        assign(map, "Reports & analytics", "ReportController");
        assign(map, "AI & insights",
                "AiAssistantController", "AiAssistantReadOnlyReportController", "AiCommandController",
                "AiConfigController", "AiDecisionController", "AiInvoicePreviewController",
                "AiManagerDailyBriefController", "ForecastController", "ForecastRiskController",
                "GroceryRecommendController", "InvoiceScanIngestController", "InvoiceScanSessionController",
                "ReplenishmentWorkspaceController", "RetailShadowController", "RetailShadowMarksController",
                "SommelierController", "WineCatalogueController", "WineKnowledgeController");
        assign(map, "Integrations & sync",
                "ShopfrontIntegrationController", "SettingsImportController", "ConnectorController",
                "ConnectorRunnerController", "SyncHealthController", "IntegrationController",
                "HostConnectionController", "HostSyncController", "VendorConnectionController",
                "WebhookController");
        assign(map, "Settings & configuration",
                "SettingController", "EnterpriseSettingsController", "PushSettingsController",
                "SettingsPromoteController", "BarcodeTemplateController", "TransfereeController",
                "TicketTemplateController", "TicketTemplatePageController", "OutletController",
                "ReceiptController", "ShelfTicketController", "KitchenScreenController",
                "CustomerDisplayController", "NotificationController", "PushDeviceController",
                "MailLogController", "SecurityEventController", "ResourceLockController",
                "QuickMenuController");
        assign(map, "Platform & public",
                "AdminTenantController", "PlatformAdminAuditController", "PlatformAiMetricsController",
                "PlatformAlertController", "PlatformCompetitorSourceController", "PlatformDemoSandboxController",
                "PlatformFailureEventController", "PlatformOperationsController", "PublicSignupController",
                "BuildIdentityController", "TenantSampleDataController");
        return Map.copyOf(map);
    }

    private static void assign(Map<String, ApiTag> map, String tagName, String... controllers) {
        ApiTag tag = TAGS.stream()
                .filter(candidate -> candidate.name().equals(tagName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unknown API documentation tag: " + tagName));
        for (String controller : controllers) {
            ApiTag previous = map.put(controller, tag);
            if (previous != null) {
                throw new IllegalStateException("Controller assigned to more than one API tag: " + controller);
            }
        }
    }
}
