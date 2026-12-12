-- Replenishment reads open purchase orders to derive stock on the way.
--
-- product_inventory.on_order is not maintained by the purchasing flows, so both
-- the daily snapshot and the replenishment query derive on_order from orders that
-- are still open. These indexes keep that lookup cheap per product.
CREATE INDEX IF NOT EXISTS idx_order_product_outlet_product
  ON order_product (outlet_id, product_id);

CREATE INDEX IF NOT EXISTS idx_purchase_order_outlet_status
  ON purchase_order (outlet_id, status);
