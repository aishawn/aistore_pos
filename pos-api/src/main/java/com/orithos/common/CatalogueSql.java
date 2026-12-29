package com.orithos.common;

/**
 * Shared SQL predicate for the current, Shopfront-confirmed catalogue.
 *
 * <p>For outlets that have at least one confirmed Shopfront catalogue row, only
 * confirmed rows are current/sellable. Legacy and demo outlets without a
 * confirmed catalogue keep their existing behaviour.</p>
 */
public final class CatalogueSql {
    private CatalogueSql() {
    }

    public static final String CURRENT_PRODUCT =
            "(p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS ("
                    + "SELECT 1 FROM product catalogue_scope "
                    + "WHERE catalogue_scope.outlet_id = p.outlet_id "
                    + "AND catalogue_scope.deleted_at IS NULL "
                    + "AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))";
}
