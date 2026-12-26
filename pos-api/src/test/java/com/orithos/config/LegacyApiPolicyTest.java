package com.orithos.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyApiPolicyTest {

    @Test
    void allowsThePermissionScopedAiOnlyShopfrontBridge() {
        assertFalse(LegacyApiPolicy.isRetired("/api/integrations/shopfront-ai", "GET"));
        assertFalse(LegacyApiPolicy.isRetired("/api/integrations/shopfront-ai/credentials", "PUT"));
        assertFalse(LegacyApiPolicy.isRetired("/api/integrations/shopfront-ai/test", "POST"));
        assertFalse(LegacyApiPolicy.isRetired("/api/integrations/shopfront-ai/sync-now", "POST"));
    }

    @Test
    void keepsOtherLegacyIntegrationRoutesRetired() {
        assertTrue(LegacyApiPolicy.isRetired("/api/integrations/shopfront/data", "GET"));
        assertTrue(LegacyApiPolicy.isRetired("/api/integrations/legacy-unscoped", "GET"));
    }
}
