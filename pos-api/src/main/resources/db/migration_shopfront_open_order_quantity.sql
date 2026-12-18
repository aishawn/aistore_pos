-- Shopfront sometimes reports received units on a line whose ordered quantity is 0.
-- Normalize the still-open imported orders so ordered and received agree; closed
-- history is left exactly as imported.
UPDATE order_product op
   SET ordered_quantity = op.received_quantity
  FROM purchase_order po
 WHERE po.id = op.order_id
   AND po.outlet_id = op.outlet_id
   AND po.type = 'ORDER'
   AND po.entered_as = 'SHOPFRONT'
   AND po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')
   AND op.ordered_quantity = 0
   AND op.received_quantity > 0;
