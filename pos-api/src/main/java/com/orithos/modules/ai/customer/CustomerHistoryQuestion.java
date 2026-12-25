package com.orithos.modules.ai.customer;

/** Narrow payment/revision history questions for a named customer. */
public record CustomerHistoryQuestion(Kind kind, String customerSearch, int limit) {
    public enum Kind { PAYMENTS, REVISIONS, LOYALTY_LEDGER_UNAVAILABLE }

    public CustomerHistoryQuestion {
        if (kind == null) throw new IllegalArgumentException("kind is required");
        customerSearch = customerSearch == null || customerSearch.isBlank() ? null : customerSearch.trim();
        limit = Math.max(1, Math.min(50, limit));
    }
}
