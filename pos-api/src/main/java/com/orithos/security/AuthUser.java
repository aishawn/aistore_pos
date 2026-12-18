package com.orithos.security;

import java.util.Set;

/** Authenticated principal stored in the SecurityContext. */
public record AuthUser(Long id, String username, boolean admin, Long outletId, Long vendorId,
                       String sessionId, Long apiTokenId, Set<String> apiTokenScopes) {
    public AuthUser(Long id, String username, boolean admin, Long outletId, Long vendorId) {
        this(id, username, admin, outletId, vendorId, null, null, Set.of());
    }

    public AuthUser(Long id, String username, boolean admin, Long outletId, Long vendorId,
                    String sessionId) {
        this(id, username, admin, outletId, vendorId, sessionId, null, Set.of());
    }

    /** True when the request was authenticated with a long-lived scoped API token. */
    public boolean apiToken() {
        return apiTokenId != null;
    }
}
