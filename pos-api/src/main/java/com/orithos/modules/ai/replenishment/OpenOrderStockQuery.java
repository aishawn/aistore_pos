package com.orithos.modules.ai.replenishment;

/**
 * Shared "stock on the way" calculation for replenishment and risk reads.
 *
 * <p>product_inventory.on_order is not maintained by purchasing, so callers must
 * sum open supplier purchase orders instead. Shopfront-imported lines store
 * stocking units; native Orithos order lines store cases. Mixing those units
 * either hides incoming stock or overstates it by the pack size.
 */
public final class OpenOrderStockQuery {
    public static final String CTE = """
            open_orders AS (
                SELECT op.outlet_id, op.product_id,
                       SUM(CASE
                           WHEN UPPER(COALESCE(po.entered_as, '')) = 'SHOPFRONT'
                               THEN GREATEST(COALESCE(op.ordered_quantity, 0)
                                   - COALESCE(op.received_quantity, 0), 0)
                           ELSE GREATEST(COALESCE(op.ordered_quantity, 0)
                                   - COALESCE(op.received_quantity, 0), 0)
                                * CASE WHEN op.case_quantity > 0 THEN op.case_quantity ELSE 1 END
                       END) AS on_order
                FROM order_product op
                JOIN purchase_order po ON po.id = op.order_id AND po.outlet_id = op.outlet_id
                WHERE po.type = 'ORDER'
                  AND po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')
                  AND op.product_id IS NOT NULL
                GROUP BY op.outlet_id, op.product_id
            )
            """;

    private OpenOrderStockQuery() { }
}
