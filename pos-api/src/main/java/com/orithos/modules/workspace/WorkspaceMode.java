package com.orithos.modules.workspace;

import java.util.Locale;

/**
 * Per-outlet data authority and product surface.
 *
 * <p>This is deliberately separate from commercial entitlement and from the
 * user's role: an AI-only owner is still an admin, but cannot write POS facts.</p>
 */
public enum WorkspaceMode {
    AI_ONLY,
    POS_ENABLED;

    public static WorkspaceMode parse(String raw) {
        if (raw == null || raw.isBlank()) return POS_ENABLED;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Unknown workspace mode: " + raw);
        }
    }
}
