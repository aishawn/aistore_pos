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
    void staffSurfacesUseTheIdentityModule() {
        for (String segment : List.of("users", "roles", "permissions", "auth", "account")) {
            assertEquals(Optional.of("identity"),
                    ApiScopeCatalog.moduleForPath("/api/" + segment + "/example"));
        }
    }

    @Test
    void platformAndTokenAdministrationStaySessionOnly() {
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/api-tokens"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/platform/metrics"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/admin/tenants"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/tenant/sample-data/status"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/users/1"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/roles"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/auth/me"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/account/stores"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/products"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/settings/store"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/orders/1"));
    }

    @Test
    void signInLifecyclePathsStaySessionOnly() {
        for (String path : List.of(
                "/api/auth/change-password", "/api/auth/logout",
                "/api/auth/token/logout", "/api/auth/work-context")) {
            assertTrue(ApiScopeCatalog.isSessionOnlyPath(path), path);
        }
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/auth/me"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/auth/invite"));
        assertFalse(ApiScopeCatalog.isSessionOnlyPath("/api/users"));
    }

    @Test
    void normalisesDecoratedPathsBeforeClassifyingThem() {
        assertEquals("identity", ApiScopeCatalog.moduleForPath("/api/%61uth/me").orElseThrow());
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/auth/work-context;v=1"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/auth/./work-context"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api//auth/work-context/"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/auth/work-context?x=1"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/auth/work%2Dcontext"));
        assertTrue(ApiScopeCatalog.isSessionOnlyPath("/api/API-TOKENS".toLowerCase()));
        assertEquals("/api/users/42", ApiScopeCatalog.normalizePath("/api/users/42/"));
        assertEquals("/api/auth/me", ApiScopeCatalog.normalizePath("/api/auth/other/../me"));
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
        assertEquals(24, ApiScopeCatalog.allScopeNames().size());
        assertTrue(ApiScopeCatalog.isValidScope("identity:read"));
        assertTrue(ApiScopeCatalog.isValidScope("identity:write"));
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
