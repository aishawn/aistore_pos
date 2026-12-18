package com.orithos.modules.apikey;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiScopeCatalogTest {

    @Test
    void resolvesActiveStoreApiSegments() {
        List<String> activeSegments = List.of(
                "ai", "barcode-templates", "buying-periods", "classifications",
                "competition-prices", "customer-displays", "customer-payments", "customers",
                "eftpos", "integrations", "invoice-scans", "orders", "outlets",
                "payment-methods", "price-lists", "price-sets", "products",
                "promotion-categories", "receipts", "register-closures", "registers",
                "replenishment", "reports", "retail", "sale-keys", "sales", "sell",
                "settings", "statements", "suppliers", "supply-chain", "sync-health",
                "tax-rates", "transferees");

        for (String segment : activeSegments) {
            Optional<String> module = ApiScopeCatalog.moduleForPath("/api/" + segment + "/example");
            assertTrue(module.isPresent(), "No API token scope for /api/" + segment);
        }
    }

    @Test
    void resolvesOnlyTheFirstPathSegment() {
        assertEquals(Optional.of("catalog"), ApiScopeCatalog.moduleForPath("/api/products/42"));
        assertEquals(Optional.of("catalog"), ApiScopeCatalog.moduleForPath("/api/classifications/7"));
        assertEquals(Optional.of("inventory"), ApiScopeCatalog.moduleForPath("/api/replenishment"));
        assertEquals(Optional.of("reports"), ApiScopeCatalog.moduleForPath("/api/reports/native-overview"));
        assertEquals(Optional.empty(), ApiScopeCatalog.moduleForPath("/api/not-a-real-module"));
        assertEquals(Optional.empty(), ApiScopeCatalog.moduleForPath("/api"));
    }

    @Test
    void userAndPlatformSurfacesAreSessionOnly() {
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/auth/me"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/users/1"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/roles"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/api-tokens"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/platform/metrics"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/products"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/settings/store"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/orders/1"));
    }

    @Test
    void writeScopeIncludesReadsButReadDoesNotIncludeWrites() {
        assertTrue(ApiScopeCatalog.allows(Set.of("catalog:read"), "catalog", false));
        assertFalse(ApiScopeCatalog.allows(Set.of("catalog:read"), "catalog", true));
        assertTrue(ApiScopeCatalog.allows(Set.of("catalog:write"), "catalog", false));
        assertTrue(ApiScopeCatalog.allows(Set.of("catalog:write"), "catalog", true));
        assertFalse(ApiScopeCatalog.allows(Set.of("catalog:write"), "sales", true));
        assertFalse(ApiScopeCatalog.allows(Set.of(), "catalog", false));
    }

    @Test
    void scopeCatalogIsClosedAndValidated() {
        assertEquals(22, ApiScopeCatalog.allScopeNames().size());
        assertTrue(ApiScopeCatalog.isValidScope("catalog:read"));
        assertTrue(ApiScopeCatalog.isValidScope("settings:write"));
        assertFalse(ApiScopeCatalog.isValidScope("catalog:admin"));
        assertFalse(ApiScopeCatalog.isValidScope("unknown:read"));
        assertEquals("sales:write", ApiScopeCatalog.scopeName("sales", true));
        assertEquals("sales:read", ApiScopeCatalog.scopeName("sales", false));
        assertTrue(ApiScopeCatalog.isWriteMethod("POST"));
        assertTrue(ApiScopeCatalog.isWriteMethod("DELETE"));
        assertFalse(ApiScopeCatalog.isWriteMethod("GET"));
        assertFalse(ApiScopeCatalog.isWriteMethod("HEAD"));
    }
}
