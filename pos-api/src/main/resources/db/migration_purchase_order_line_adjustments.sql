-- Shopfront's order-line Total (inc) includes fees, freight, payment fees and
-- rebates in addition to base cost. fees/freight/rebate already exist; payment
-- fees need their own column so they are preserved rather than folded into
-- another adjustment bucket.
ALTER TABLE order_product
    ADD COLUMN IF NOT EXISTS payment_fees NUMERIC(20,8) NULL;
