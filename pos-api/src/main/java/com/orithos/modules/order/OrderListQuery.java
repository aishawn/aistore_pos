package com.orithos.modules.order;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Filter + pagination parameters for GET /api/orders (Orders page Filter button). */
@Data
public class OrderListQuery {
    /** Maximum accepted keyword length; longer input is truncated instead of rejected. */
    static final int MAX_KEYWORD_LENGTH = 120;
    /** Maximum number of whitespace-separated terms; extra words are ignored to bound query cost. */
    static final int MAX_KEYWORD_TERMS = 8;

    /** Raw status from client; OUTSTANDING is expanded to {@link #outstanding}. */
    private String status;
    private boolean outstanding;
    private String type;
    private Long supplierId;
    /** Transferee id (stored in purchase_order.to_id). */
    private Long transferorId;
    /** Outlet id (stored in purchase_order.to_id). */
    private Long outletId;
    private String invoiceNumber;
    private String reference;
    private LocalDate orderDate;
    private LocalDate orderDateFrom;
    private LocalDate orderDateTo;
    private LocalDate dueDate;
    private Long createdById;
    private Long sentById;
    private Long receivedById;
    private Long productId;
    /**
     * Free-text search across invoice number, reference, notes, partner names and order lines.
     * Whitespace separates terms; every term must match at least one of those fields.
     */
    private String keyword;
    /** Search terms derived from {@link #keyword} by {@link #normalize()}. */
    private List<String> keywordTerms = List.of();
    /** Tenant scope is populated from the authenticated principal, never from request input. */
    private Long vendorId;
    private int page = 1;
    private int size = 10;

    public int getOffset() {
        return Math.max(0, (page - 1) * size);
    }

    /** Normalise blank strings and map OUTSTANDING to the outstanding flag. */
    public void normalize() {
        status = blankToNull(status);
        type = blankToNull(type);
        invoiceNumber = blankToNull(invoiceNumber);
        reference = blankToNull(reference);
        keyword = truncate(blankToNull(keyword), MAX_KEYWORD_LENGTH);
        keywordTerms = splitKeywordTerms(keyword);

        if ("OUTSTANDING".equalsIgnoreCase(status)) {
            outstanding = true;
            status = null;
        }

        if (page < 1) {
            page = 1;
        }
        if (size < 1) {
            size = 20;
        } else if (size > 200) {
            size = 200;
        }
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength).trim();
    }

    /**
     * Split a free-text keyword into search terms. Terms are kept verbatim (including SQL
     * wildcard characters, which the mapper treats as literal text).
     */
    static List<String> splitKeywordTerms(String keyword) {
        String normalized = blankToNull(keyword);
        if (normalized == null) {
            return List.of();
        }
        List<String> terms = new ArrayList<>();
        for (String term : normalized.split("\\s+")) {
            if (term.isEmpty()) {
                continue;
            }
            terms.add(term);
            if (terms.size() == MAX_KEYWORD_TERMS) {
                break;
            }
        }
        return List.copyOf(terms);
    }
}
