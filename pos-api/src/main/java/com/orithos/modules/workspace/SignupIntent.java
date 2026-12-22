package com.orithos.modules.workspace;

import com.orithos.common.BusinessException;

import java.util.Locale;

/** Why a store is being created. Only the server maps this to a workspace mode. */
public enum SignupIntent {
    POS,
    AI;

    public static SignupIntent parse(String raw) {
        if (raw == null || raw.isBlank()) return POS;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(40001, "Unknown signup intent");
        }
    }

    public boolean isAiOnly() {
        return this == AI;
    }
}
