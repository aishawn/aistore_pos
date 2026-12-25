package com.orithos.modules.ai.customer;

/** A typed customer/product activity question. It never carries SQL. */
public record CustomerActivityQuestion(
        Kind kind,
        String productTerm,
        String customerSearch,
        Metric metric,
        CustomerDirectoryQuestion.Period period,
        int limit
) {
    public enum Kind { CUSTOMERS_BY_PRODUCT, TOP_BUYERS_BY_PRODUCT, CUSTOMER_PURCHASE_HISTORY }

    public enum Metric { UNITS, SPEND, ORDERS }

    public CustomerActivityQuestion {
        if (kind == null) throw new IllegalArgumentException("kind is required");
        productTerm = productTerm == null || productTerm.isBlank() ? null : productTerm.trim();
        customerSearch = customerSearch == null || customerSearch.isBlank() ? null : customerSearch.trim();
        metric = metric == null ? Metric.UNITS : metric;
        limit = Math.max(1, Math.min(50, limit));
    }
}
