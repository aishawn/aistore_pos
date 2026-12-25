package com.orithos.modules.ai.customer;

import java.math.BigDecimal;

/** A customer-list filter that is actually implemented (or safely omitted). */
public record CustomerFilterQuestion(
        Kind kind,
        BigDecimal threshold,
        boolean inclusive,
        int days,
        String value,
        CustomerDirectoryQuestion.Period period,
        int limit,
        boolean countOnly
) {
    public enum Kind {
        BIRTHDAY_THIS_MONTH, BIRTHDAY_NEXT_MONTH,
        OWING_ABOVE, OWING_BELOW, POINTS_ABOVE, POINTS_BELOW,
        INACTIVE_DAYS, NEVER_PURCHASED,
        CREATED_IN_PERIOD, GROUP_NAME, MARKETING_OPTED_IN
    }

    public CustomerFilterQuestion {
        if (kind == null) throw new IllegalArgumentException("kind is required");
        value = value == null || value.isBlank() ? null : value.trim();
        limit = Math.max(1, Math.min(50, limit));
    }
}
