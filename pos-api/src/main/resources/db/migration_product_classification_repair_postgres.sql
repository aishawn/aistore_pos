-- Repair legacy product classification links that cross outlet (tenant) boundaries.
-- The retail catalogue is outlet-scoped. Products must reference classification
-- rows owned by the same outlet. Existing bad links came from historical imports
-- that copied product rows without remapping their category/tag ids.

-- 1. Ensure the product's outlet has a same-name category, then move the product.
INSERT INTO category (name, outlet_id)
SELECT DISTINCT c.name, p.outlet_id
FROM product p
JOIN category c ON c.id = p.category_id
WHERE p.deleted_at IS NULL
  AND c.outlet_id <> p.outlet_id
  AND NOT EXISTS (
      SELECT 1 FROM category target
      WHERE target.outlet_id = p.outlet_id
        AND lower(btrim(target.name)) = lower(btrim(c.name))
        AND target.deleted_at IS NULL
  );

UPDATE product p
SET category_id = target.id
FROM category c, category target
WHERE p.category_id = c.id
  AND p.deleted_at IS NULL
  AND c.outlet_id <> p.outlet_id
  AND target.outlet_id = p.outlet_id
  AND lower(btrim(target.name)) = lower(btrim(c.name))
  AND target.deleted_at IS NULL;

-- 2. Ensure the product's outlet has a same-name tag, then remap product_tag.
INSERT INTO tag (name, outlet_id)
SELECT DISTINCT t.name, p.outlet_id
FROM product_tag pt
JOIN product p ON p.id = pt.product_id AND p.deleted_at IS NULL
JOIN tag t ON t.id = pt.tag_id
WHERE t.outlet_id <> p.outlet_id
  AND NOT EXISTS (
      SELECT 1 FROM tag target
      WHERE target.outlet_id = p.outlet_id
        AND lower(btrim(target.name)) = lower(btrim(t.name))
        AND target.deleted_at IS NULL
  );

INSERT INTO product_tag (product_id, tag_id, outlet_id)
SELECT DISTINCT pt.product_id, target.id, p.outlet_id
FROM product_tag pt
JOIN product p ON p.id = pt.product_id AND p.deleted_at IS NULL
JOIN tag t ON t.id = pt.tag_id
JOIN LATERAL (
    SELECT x.id
    FROM tag x
    WHERE x.outlet_id = p.outlet_id
      AND lower(btrim(x.name)) = lower(btrim(t.name))
      AND x.deleted_at IS NULL
    ORDER BY x.id
    LIMIT 1
) target ON TRUE
WHERE t.outlet_id <> p.outlet_id
ON CONFLICT (product_id, tag_id) DO NOTHING;

DELETE FROM product_tag pt
USING product p, tag t
WHERE pt.product_id = p.id
  AND pt.tag_id = t.id
  AND t.outlet_id <> p.outlet_id;

-- 3. Fix the known source spelling retained by historical catalogue imports.
UPDATE category
SET name = 'CONFECTIONERY'
WHERE upper(btrim(name)) = 'CONFECTIONRY';
