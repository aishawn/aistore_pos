package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Filters for GET /api/products (mirrors the live `products(...)` query args). */
@Data
public class ProductQuery {
    private String name;
    private Long categoryId;
    /** Comma-separated category ids for multi-select. */
    private String categoryIds;
    private Long brandId;
    /** Comma-separated brand ids for multi-select (Shopfront brands: [ID]). */
    private String brandIds;
    private Long familyId;
    /** Comma-separated family ids for multi-select. */
    private String familyIds;
    /** When true, only products with no brand assigned. */
    private Boolean withoutBrand;
    /** Exclude products already assigned to this brand (show unassigned + other brands). */
    private Long excludeBrandId;
    private Long supplierId;
    /** Comma-separated supplier ids for multi-select. */
    private String supplierIds;
    /** Exclude products already linked to this supplier. */
    private Long excludeSupplierId;
    private Long tagId;
    /** Comma-separated tag ids for multi-select. */
    private String tagIds;
    private String type;
    /** Comma-separated product types for multi-select. */
    private String types;
    private Long taxRateId;
    /** Comma-separated retail tax rate ids for multi-select. */
    private String taxRateIds;
    private Long costTaxRateId;
    /** Comma-separated purchase tax rate ids for multi-select. */
    private String costTaxRateIds;
    private String status;
    /** Comma-separated status values for multi-select (ACTIVE,NOT_SELLING,NOT_PURCHASING,NOT_ACTIVE). */
    private String statuses;
    /**
     * Inventory report stock filter (Shopfront report-type semantics):
     * on-hand (quantity > 0) | all | not-zero | only-zero | no-inventory
     */
    private String inventoryLevel;
    /** When set, filters Vii gift-card products (Shopfront {@code INTEGRATED} type). */
    private Boolean viiGiftCard;
    /**
     * Shopfront catalogue view (Products page, not the inventory report): restrict rows to
     * the outlet's Shopfront-confirmed catalogue so legacy parser leftovers stay hidden.
     */
    private Boolean catalogueOnly;
    /**
     * Derived server-side: catalogueOnly was requested and the outlet actually holds
     * confirmed rows (QA/legacy outlets seeded without Shopfront confirmation stay unfiltered).
     */
    @Schema(hidden = true)
    private boolean catalogueConfirmedOnly;
    private int page = 1;
    private int size = 10;
    /** Explicit row offset for callers that page by offset instead of page number. */
    private Integer offsetOverride;
    /**
     * Catalogue sort field. Default {@code name} matches Shopfront Products
     * (symbol → digit → letter). {@code created_at} keeps newest-first.
     */
    private String sortBy = "name";
    /** {@code asc} (default) or {@code desc}. */
    private String sortDirection = "asc";
    @Schema(hidden = true)
    private Long vendorId;
    @Schema(hidden = true)
    private Long outletId;

    @Schema(hidden = true)
    public int getOffset() {
        if (offsetOverride != null && offsetOverride >= 0) {
            return offsetOverride;
        }
        return Math.max(0, (page - 1) * size);
    }

    @Schema(hidden = true)
    public List<String> getStatusList() {
        return splitCsv(statuses);
    }

    @Schema(hidden = true)
    public List<Long> getBrandIdList() {
        return splitIdCsv(brandIds);
    }

    @Schema(hidden = true)
    public List<Long> getCategoryIdList() {
        return splitIdCsv(categoryIds);
    }

    @Schema(hidden = true)
    public List<Long> getFamilyIdList() {
        return splitIdCsv(familyIds);
    }

    @Schema(hidden = true)
    public List<Long> getSupplierIdList() {
        return splitIdCsv(supplierIds);
    }

    @Schema(hidden = true)
    public List<Long> getTagIdList() {
        return splitIdCsv(tagIds);
    }

    @Schema(hidden = true)
    public List<String> getTypeList() {
        return splitCsv(types);
    }

    @Schema(hidden = true)
    public List<Long> getTaxRateIdList() {
        return splitIdCsv(taxRateIds);
    }

    @Schema(hidden = true)
    public List<Long> getCostTaxRateIdList() {
        return splitIdCsv(costTaxRateIds);
    }

    /** Trim search text; status keywords (e.g. "inactive") become a status filter. */
    public void normalize() {
        name = blankToNull(name);
        if (name != null) {
            name = name.replaceAll("\\s+", " ");
        }
        if (name != null && (statuses == null || statuses.isBlank()) && blankToNull(status) == null) {
            String statusKeyword = matchStatusKeyword(name);
            if (statusKeyword != null) {
                status = statusKeyword;
                name = null;
            }
        }
        sortBy = normalizeSortBy(sortBy);
        sortDirection = normalizeSortDirection(sortDirection);
    }

    static String normalizeSortBy(String raw) {
        if (raw == null || raw.isBlank()) {
            return "name";
        }
        return switch (raw.trim().toLowerCase()) {
            case "created_at", "created", "newest" -> "created_at";
            case "name", "product", "title" -> "name";
            default -> "name";
        };
    }

    static String normalizeSortDirection(String raw) {
        if (raw == null || raw.isBlank()) {
            return "asc";
        }
        return "desc".equalsIgnoreCase(raw.trim()) ? "desc" : "asc";
    }

    /** Maps a search term to a product status when it is an exact status keyword. */
    static String matchStatusKeyword(String term) {
        if (term == null) {
            return null;
        }
        return switch (term.trim().toLowerCase()) {
            case "inactive", "not active", "not_active" -> "NOT_ACTIVE";
            case "active" -> "ACTIVE";
            case "not selling", "not_selling" -> "NOT_SELLING";
            case "not purchasing", "not_purchasing" -> "NOT_PURCHASING";
            case "archived" -> "NOT_ACTIVE";
            default -> null;
        };
    }

    private static List<String> splitCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static List<Long> splitIdCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(value -> {
                    try {
                        return Long.parseLong(value);
                    } catch (NumberFormatException ignored) {
                        return null;
                    }
                })
                .filter(id -> id != null && id > 0)
                .toList();
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
