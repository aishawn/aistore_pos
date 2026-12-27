package com.orithos.modules.workspace;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceWritePolicyTest {

    @Test
    void aiOnlyDeniesEveryPosLedgerWriteSurface() {
        String[][] writes = {
                {"POST", "/api/sales"},
                {"PUT", "/api/sales/12"},
                {"DELETE", "/api/sales/12"},
                {"POST", "/api/sell"},
                {"POST", "/api/products"},
                {"PUT", "/api/products/12"},
                {"PATCH", "/api/bulk-price-edit/prices"},
                {"POST", "/api/stocktakes"},
                {"POST", "/api/orders"},
                {"POST", "/api/orders/receive"},
                {"PUT", "/api/register-closures"},
                {"POST", "/api/replenishment/approvals"},
                {"POST", "/api/ai/commands/12/confirm"},
                {"POST", "/api/ai/retail/replenishment/drafts"},
                {"POST", "/api/replenishment/approvals"},
                {"POST", "/api/tenant/sample-data"},
                {"POST", "/api/settings/import"},
                {"POST", "/api/payment-methods"},
                {"PUT", "/api/tax-rates/1"},
                {"POST", "/api/suppliers"},
                {"POST", "/api/customers"}
        };
        for (String[] write : writes) {
            assertFalse(WorkspaceWritePolicy.allows(WorkspaceMode.AI_ONLY, write[0], write[1]),
                    write[0] + " " + write[1] + " must not be writable in AI_ONLY");
        }
    }

    @Test
    void aiOnlyAllowsTheDeliberateNonLedgerWrites() {
        String[][] writes = {
                {"POST", "/api/auth/login"},
                {"POST", "/api/auth/logout"},
                {"POST", "/api/auth/invite"},
                {"POST", "/api/users"},
                {"PUT", "/api/outlets/1"},
                {"POST", "/api/integrations/connectors/sources"},
                {"POST", "/api/integrations/connectors/sources/1/sync"},
                {"PUT", "/api/integrations/connectors/sources/1/products/ext/mapping"},
                {"PUT", "/api/integrations/shopfront-ai/credentials"},
                {"POST", "/api/integrations/shopfront-ai/test"},
                {"POST", "/api/integrations/shopfront-ai/sync-now"},
                {"POST", "/api/pos-activation/preview"},
                {"POST", "/api/pos-activation/12/execute"},
                {"POST", "/api/workspace/ai-only-preview"},
                {"POST", "/api/ai/forecast/stockout-loss"},
                {"POST", "/api/ai/assistant"},
                {"POST", "/api/ai/transcribe"},
                {"POST", "/api/ai/decisions/abc/feedback"},
                {"POST", "/api/ai/manager/daily-brief/refresh"},
                {"DELETE", "/api/ai/retail/marks/sku-1"}
        };
        for (String[] write : writes) {
            assertTrue(WorkspaceWritePolicy.allows(WorkspaceMode.AI_ONLY, write[0], write[1]),
                    write[0] + " " + write[1] + " should stay available in AI_ONLY");
        }
    }

    @Test
    void readsStayAvailableAndPosStoresKeepAllWrites() {
        for (String method : new String[]{"GET", "HEAD", "OPTIONS", "get"}) {
            assertTrue(WorkspaceWritePolicy.allows(WorkspaceMode.AI_ONLY, method, "/api/sales"));
        }
        for (String method : new String[]{"POST", "PUT", "PATCH", "DELETE"}) {
            assertTrue(WorkspaceWritePolicy.allows(WorkspaceMode.POS_ENABLED, method, "/api/sales"));
            assertTrue(WorkspaceWritePolicy.allows(WorkspaceMode.POS_ENABLED, method, "/api/ai/commands/1/confirm"));
        }
    }

    @Test
    void pathTricksCannotReachADeniedEndpointThroughAnAllowlistedPrefix() {
        String[] tricks = {
                "//API//Sales/",
                "/api/auth/../sales",
                "/api/auth/%2e%2e/sales",
                "/api/auth/..%2fsales",
                "/api/outlets/./../../sales",
                "/api/auth;/../sales",
                "/api/auth%2f..%2fsales"
        };
        for (String trick : tricks) {
            assertFalse(WorkspaceWritePolicy.allows(WorkspaceMode.AI_ONLY, "POST", trick),
                    "path trick must be denied: " + trick);
        }
    }
}
