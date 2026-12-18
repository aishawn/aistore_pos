package com.orithos.config;

import jakarta.servlet.ServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class LegacyApiWriteProtectionFilterTest {

    @Test
    void nativeAiInvoicePreviewPassesThrough() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ai/invoice/preview");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertSame(request, (ServletRequest) chain.getRequest());
    }

    @Test
    void nativeOrderReceiveRoutePassesThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders/receives/scan");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertSame(request, (ServletRequest) chain.getRequest());
    }

    @Test
    void nativeTenantScopedPurchaseOrdersPassThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertSame(request, (ServletRequest) chain.getRequest());
    }

    @Test
    void nativeSalesRoutesPassThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/sales"},
                {"GET", "/api/sales/42"},
                {"POST", "/api/sales/quote"},
                {"POST", "/api/sales/checkout"},
                {"POST", "/api/sales/42/refunds"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void nativeRegisterSessionRoutesPassThroughWhileClassicRegisterRoutesRemainRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/retail/registers"},
                {"GET", "/api/retail/registers/11/sessions/current"},
                {"POST", "/api/retail/registers/11/sessions"},
                {"POST", "/api/retail/registers/sessions/41/cash-movements"},
                {"POST", "/api/retail/registers/11/sessions/close"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"GET", "/api/registers"},
                {"GET", "/api/registers/11"},
                {"GET", "/api/registers/11/payment-methods"},
                {"POST", "/api/registers"},
                {"PUT", "/api/registers/11/payment-methods"},
                {"PUT", "/api/registers/11/surcharging"},
                {"PUT", "/api/registers/11/invoice-number"},
                {"DELETE", "/api/registers/11"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/registers/11/close"},
                {"POST", "/api/registers/11/movements"},
                {"POST", "/api/registers/11/payment-methods"},
                {"PATCH", "/api/registers/11"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }

        for (String[] route : new String[][]{
                {"GET", "/api/register-closures"},
                {"GET", "/api/register-closures/9"},
                {"PUT", "/api/register-closures/9/note"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void legacySaleWritesRemainRetiredInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"POST", "/api/sales"},
                {"PUT", "/api/sales/42"},
                {"PUT", "/api/sales/42/void"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertEquals(410, response.getStatus());
        }
    }

    @Test
    void odooBackedExternalPosApiReturnsGone() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/pos/v1/products");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(410, response.getStatus());
        org.junit.jupiter.api.Assertions.assertTrue(response.getContentAsString().contains("Odoo-backed POS API is retired"));
    }

    @Test
    void tenantScopedSupplierRoutesAndOutletReadsPassThrough() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/suppliers"},
                {"GET", "/api/suppliers/1"},
                {"POST", "/api/suppliers"},
                {"PUT", "/api/suppliers/1"},
                {"DELETE", "/api/suppliers/1"},
                {"POST", "/api/suppliers/import-products"},
                {"PUT", "/api/suppliers/1/products"},
                {"PUT", "/api/suppliers/1/merge"},
                {"GET", "/api/outlets"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void nativeProductRoutesPassThroughAfterCatalogueCutover() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{"/api/products", "/api/products/filter-options", "/api/products/12", "/api/products/12/prices"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (var route : new String[][]{
                {"POST", "/api/products"},
                {"PUT", "/api/products/12"},
                {"POST", "/api/products/import"}
        }) {
            MockHttpServletRequest write = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse writeResponse = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(write, writeResponse, chain);
            assertEquals(200, writeResponse.getStatus());
            assertSame(write, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void nativeClassificationRoutesPassThroughAfterShopfrontCutover() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (var route : new String[][]{
                {"GET", "/api/classifications/category"},
                {"GET", "/api/classifications/brand/mdb-references"},
                {"POST", "/api/classifications/category"},
                {"PUT", "/api/classifications/category/12"},
                {"DELETE", "/api/classifications/tag/3"},
                {"PUT", "/api/classifications/family/9/products"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void nativeSupplyPlanAndCartPassThroughWhileLegacySupplyWritesRemainRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (var route : new String[][]{
                {"GET", "/api/supply-chain/plan"},
                {"GET", "/api/supply-chain/settings"},
                {"POST", "/api/supply-chain/suppliers/12/cart"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        MockHttpServletRequest generate = new MockHttpServletRequest("POST", "/api/supply-chain/plan/generate");
        MockHttpServletResponse generateResponse = new MockHttpServletResponse();
        filter.doFilter(generate, generateResponse, new MockFilterChain());
        assertEquals(410, generateResponse.getStatus());
    }

    @Test
    void nativeReportCustomerAndPriceListRoutesPassThroughWhileSidePathsRemainRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{
                "/api/reports/native-overview",
                "/api/reports/native-sales-history",
                "/api/reports/purchase",
                "/api/customers",
                "/api/customers/42",
                "/api/customers/42/recent-sales",
                "/api/customers/statements/preview",
                "/api/customers/export",
                "/api/customers/groups",
                "/api/customers/groups/4",
                "/api/customers/groups/4/revisions",
                "/api/price-lists",
                "/api/price-lists/3",
                "/api/customer-payments",
                "/api/customer-payments/2",
                "/api/customer-payments/2/allocations"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus());
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (var route : new String[][]{
                {"POST", "/api/customers"},
                {"PUT", "/api/customers/42"},
                {"DELETE", "/api/customers/42"},
                {"POST", "/api/customers/groups"},
                {"POST", "/api/price-lists"},
                {"PUT", "/api/price-lists/3"}
        }) {
            MockHttpServletResponse writeResponse = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), writeResponse, new MockFilterChain());
            assertEquals(200, writeResponse.getStatus(), route[0] + " " + route[1]);
        }

        for (String path : new String[]{
                "/api/customers/42/payments"
        }) {
            MockHttpServletResponse legacyResponse = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", path), legacyResponse, new MockFilterChain());
            assertEquals(410, legacyResponse.getStatus(), path);
        }
    }

    @Test
    void nativeTaxRateRoutesPassThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (var route : new String[][]{
                {"GET", "/api/tax-rates"},
                {"GET", "/api/tax-rates/3"},
                {"POST", "/api/tax-rates"},
                {"PUT", "/api/tax-rates/3"},
                {"DELETE", "/api/tax-rates/3"},
                {"PUT", "/api/tax-rates/3/set-default"},
                {"PUT", "/api/tax-rates/3/merge"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void nativeSettingsRoutesPassThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (var route : new String[][]{
                {"GET", "/api/settings"},
                {"GET", "/api/settings/company"},
                {"PUT", "/api/settings/company"},
                {"GET", "/api/settings/enterprise"},
                {"PUT", "/api/settings/enterprise"},
                {"GET", "/api/settings/push"},
                {"PUT", "/api/settings/push"},
                {"POST", "/api/settings/import/promote"},
                {"GET", "/api/payment-methods"},
                {"POST", "/api/payment-methods"},
                {"GET", "/api/outlets"},
                {"POST", "/api/outlets"},
                {"GET", "/api/registers"},
                {"PUT", "/api/registers/3/surcharging"},
                {"GET", "/api/receipts"},
                {"GET", "/api/statements"},
                {"GET", "/api/sale-keys"},
                {"GET", "/api/transferees"},
                {"GET", "/api/customer-displays"},
                {"GET", "/api/barcode-templates"},
                {"GET", "/api/price-sets"},
                {"GET", "/api/promotion-categories"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void connectorRoutesPassThroughInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (var route : new String[][]{
                {"GET", "/api/integrations/connectors/adapters"},
                {"POST", "/api/integrations/connectors/sources"},
                {"PUT", "/api/integrations/connectors/sources/7"},
                {"POST", "/api/integrations/connectors/runner/claim"},
                {"POST", "/api/integrations/connectors/runner/runs/3/records"},
                {"POST", "/api/integrations/connectors/runner/runs/3/finish"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
    }

    @Test
    void appUserManagementRemainsAvailableInNativePosOnlyMode() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/users");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertSame(request, (ServletRequest) chain.getRequest());
    }

    @Test
    void alwaysGoneShopfrontAndSampleDataHandlersAreRetiredAtTheGate() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/integrations/shopfront/snapshot"},
                {"GET", "/api/integrations/shopfront/data"},
                {"GET", "/api/integrations/shopfront/match-status"},
                {"GET", "/api/integrations/shopfront/import-runs/7"},
                {"GET", "/api/integrations/shopfront/sales:native-day-totals"},
                {"GET", "/api/integrations/shopfront/sales:native-day-diff"},
                {"POST", "/api/integrations/shopfront/products:split-aliases"},
                {"POST", "/api/integrations/shopfront/products:import-unmapped"},
                {"POST", "/api/integrations/shopfront/products:link-suppliers"},
                {"POST", "/api/integrations/shopfront/sales:promote-native"},
                {"POST", "/api/integrations/shopfront/purchase-orders:promote-native"},
                {"POST", "/api/integrations/shopfront/mirror:sync-sale-money"},
                {"POST", "/api/integrations/shopfront/mirror:copy"},
                {"POST", "/api/tenant/sample-data/purge"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeStockListAndExpressStocktakePassThroughWhileLegacyStocktakeStaysRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/stock-list"},
                {"GET", "/api/stock-list/export"},
                {"PATCH", "/api/stock-list/12"},
                {"POST", "/api/stocktakes/express"},
                {"GET", "/api/stocktakes/12/express"},
                {"GET", "/api/stocktakes/12/product-search"},
                {"POST", "/api/stocktakes/12/scan"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"GET", "/api/stocktakes"},
                {"POST", "/api/stocktakes"},
                {"PUT", "/api/stocktakes/12"},
                {"PUT", "/api/stocktakes/12/complete"},
                {"POST", "/api/stocktakes/12/apply"},
                {"GET", "/api/external-stocktakes"},
                {"GET", "/api/external-stocktakes/export"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativePromotionReadsPassThroughWhilePromotionWritesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/promotions"},
                {"GET", "/api/promotions/12"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/promotions"},
                {"PUT", "/api/promotions/12"},
                {"DELETE", "/api/promotions/12"},
                {"PUT", "/api/promotions/12/activate"},
                {"POST", "/api/promotions/12/clone"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeGiftCardReadsPassThroughWhileWritesAndFileRoutesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/gift-cards"},
                {"GET", "/api/gift-cards/12"},
                {"GET", "/api/gift-cards/movements"},
                {"GET", "/api/gift-cards/export"},
                {"GET", "/api/gift-cards/import-template"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/gift-cards"},
                {"PUT", "/api/gift-cards/12"},
                {"POST", "/api/gift-cards/12/movements"},
                {"POST", "/api/gift-cards/import"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeWebhookManagementPassesThroughWhileLegacyWebhookRoutesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/webhooks"},
                {"POST", "/api/webhooks"},
                {"DELETE", "/api/webhooks/12"},
                {"GET", "/api/webhooks/12/deliveries"},
                {"POST", "/api/webhooks/12/test"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"GET", "/api/webhooks/12"},
                {"PUT", "/api/webhooks/12"},
                {"PUT", "/api/webhooks/12/activate"},
                {"PUT", "/api/webhooks/12/deactivate"},
                {"PUT", "/api/webhooks/12/regenerate-signature"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeBulkPriceEditPassesThroughWhileOtherBulkRoutesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String[] route : new String[][]{
                {"GET", "/api/bulk-price-edit"},
                {"PATCH", "/api/bulk-price-edit/prices"}
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest(route[0], route[1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), route[0] + " " + route[1]);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"GET", "/api/bulk-price-edit/prices"},
                {"POST", "/api/bulk-price-edit"},
                {"PATCH", "/api/bulk-price-edit/prices/1"},
                {"DELETE", "/api/bulk-price-edit"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeFuturePriceAndCostReadsPassThroughWhileWritesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{"/api/future-prices", "/api/future-costs"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), "GET " + path);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/future-prices"},
                {"DELETE", "/api/future-prices/12"},
                {"PUT", "/api/future-prices/12/apply"},
                {"POST", "/api/future-costs"},
                {"DELETE", "/api/future-costs/12"},
                {"PUT", "/api/future-costs/12/apply"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeKitchenScreenReadsPassThroughWhileWritesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{"/api/kitchen-screens", "/api/kitchen-screens/12"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), "GET " + path);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/kitchen-screens"},
                {"PUT", "/api/kitchen-screens/12"},
                {"DELETE", "/api/kitchen-screens/12"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeManagementReadsPassThroughWhileWritesStayRetired() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{
                "/api/product-backorders",
                "/api/product-backorders/12",
                "/api/quick-menu",
                "/api/push-devices",
                "/api/push-devices/12",
                "/api/shelf-tickets",
                "/api/shelf-tickets/12",
                "/api/ticket-templates",
                "/api/ticket-templates/12",
                "/api/ticket-template-pages",
                "/api/ticket-template-pages/12",
                "/api/order-reviews",
                "/api/order-reviews/12"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), "GET " + path);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/product-backorders"},
                {"PUT", "/api/product-backorders/12"},
                {"DELETE", "/api/product-backorders/12"},
                {"POST", "/api/quick-menu"},
                {"DELETE", "/api/quick-menu/12"},
                {"POST", "/api/push-devices"},
                {"PUT", "/api/push-devices/12"},
                {"DELETE", "/api/push-devices/12"},
                {"POST", "/api/shelf-tickets"},
                {"DELETE", "/api/shelf-tickets/12"},
                {"POST", "/api/ticket-templates"},
                {"PUT", "/api/ticket-templates/12"},
                {"DELETE", "/api/ticket-templates/12"},
                {"POST", "/api/ticket-template-pages"},
                {"PUT", "/api/ticket-template-pages/12"},
                {"DELETE", "/api/ticket-template-pages/12"},
                {"POST", "/api/order-reviews"},
                {"PUT", "/api/order-reviews/12"},
                {"DELETE", "/api/order-reviews/12"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }

    @Test
    void nativeDashboardReportAndCappedPricingReadsPassThrough() throws Exception {
        LegacyApiWriteProtectionFilter filter = new LegacyApiWriteProtectionFilter(true);
        for (String path : new String[]{
                "/api/reports/daily-sales",
                "/api/reports/weekly-sales",
                "/api/reports/last-week-sales",
                "/api/reports/last-month-sales",
                "/api/reports/this-month-sales",
                "/api/capped-pricing"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request, response, chain);
            assertEquals(200, response.getStatus(), "GET " + path);
            assertSame(request, (ServletRequest) chain.getRequest());
        }
        for (String[] route : new String[][]{
                {"POST", "/api/reports/daily-sales"},
                {"GET", "/api/reports"},
                {"GET", "/api/reports/12"},
                {"GET", "/api/reports/12/filter"},
                {"POST", "/api/reports"},
                {"POST", "/api/capped-pricing"},
                {"PATCH", "/api/capped-pricing/current-price"},
                {"POST", "/api/capped-pricing/import"}
        }) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(route[0], route[1]), response, new MockFilterChain());
            assertEquals(410, response.getStatus(), route[0] + " " + route[1]);
        }
    }
}
