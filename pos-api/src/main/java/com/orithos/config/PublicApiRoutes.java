package com.orithos.config;

import java.util.List;

/**
 * Routes that do not require a store-user Bearer token.
 *
 * <p>Service-token routes (Shopfront integration, connector runner, competitor automation and
 * EFTPOS callbacks) authenticate themselves inside their controllers. Keeping this list shared
 * between Spring Security and the OpenAPI publisher prevents the documentation from claiming a
 * Bearer requirement that the runtime does not have.</p>
 */
public final class PublicApiRoutes {
    private static final List<String> PERMIT_ALL = List.of(
            "/api/auth/login",
            "/api/auth/staff",
            "/api/auth/refresh",
            "/api/auth/forgot-password",
            "/api/auth/reset-password",
            "/api/auth/reset-token",
            "/api/auth/bootstrap",
            "/api/auth/token",
            "/api/auth/token/refresh",
            "/api/integrations/shopfront/**",
            "/api/integrations/connectors/runner/**",
            "/api/competition-prices/automation/**",
            "/api/public/**",
            "/api/eftpos/connector/**",
            "/api/openapi.json");

    private PublicApiRoutes() {
    }

    static List<String> permitAllPatterns() {
        return PERMIT_ALL;
    }

    public static boolean isPublic(String path) {
        return PERMIT_ALL.stream().anyMatch(pattern -> matches(pattern, path));
    }

    private static boolean matches(String pattern, String path) {
        if (pattern.endsWith("/**")) {
            String prefix = pattern.substring(0, pattern.length() - 3);
            return path.equals(prefix) || path.startsWith(prefix + "/");
        }
        return path.equals(pattern);
    }
}
