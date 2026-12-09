-- Read-only audit of wine profile coverage for one outlet.
-- Nothing here writes, updates, or locks business data.
--
-- Two ways to run:
--   psql "$POSTGRESQL_URL" -v outlet=87 -f scripts/audit-wine-profile-coverage.sql
--   python scripts/audit-wine-profile-coverage.py --outlet 87
--
-- `outlet` is the Orithos outlet_id (SKR = 87, Demo = 1). Override with -v outlet=NN.
-- Product ABV / region / vintage come from the POS catalogue. The wine profile
-- table is the serving table the sommelier reads; if it has no rows, every
-- recommendation is inferred from the product name alone.

\if :{?outlet}
\else
  \set outlet 87
\endif

\echo '=== 0. Outlets in this database ==='
SELECT o.id AS outlet_id, o.vendor_id, o.name
FROM outlet o
ORDER BY o.id;

\echo '=== 1. Catalogue fields filled (active products) ==='
SELECT
    COUNT(*)                                                                   AS active_products,
    COUNT(*) FILTER (WHERE NULLIF(btrim(p.region), '')  IS NOT NULL)           AS with_region,
    COUNT(*) FILTER (WHERE NULLIF(btrim(p.vintage), '') IS NOT NULL)           AS with_vintage,
    COUNT(*) FILTER (WHERE p.abv IS NOT NULL)                                  AS with_abv,
    COUNT(*) FILTER (WHERE p.volume_ml IS NOT NULL)                            AS with_volume,
    COUNT(*) FILTER (WHERE NULLIF(btrim(p.description), '') IS NOT NULL)       AS with_description
FROM product p
WHERE p.outlet_id = :outlet
  AND p.status = 'ACTIVE'
  AND p.deleted_at IS NULL;

\echo '=== 2. Wine profile rows by source (the serving table) ==='
SELECT COALESCE(wp.source, '(no profile row)') AS profile_source,
       COUNT(*)                                AS products
FROM product p
LEFT JOIN product_wine_profile wp ON wp.product_id = p.id
WHERE p.outlet_id = :outlet
  AND p.status = 'ACTIVE'
  AND p.deleted_at IS NULL
GROUP BY 1
ORDER BY products DESC;

\echo '=== 3. Taste dimensions actually present (not inferred defaults) ==='
SELECT
    COUNT(*) FILTER (WHERE wp.dryness   IS NOT NULL) AS with_dryness,
    COUNT(*) FILTER (WHERE wp.body      IS NOT NULL) AS with_body,
    COUNT(*) FILTER (WHERE wp.tannin    IS NOT NULL) AS with_tannin,
    COUNT(*) FILTER (WHERE wp.oak       IS NOT NULL) AS with_oak,
    COUNT(*) FILTER (WHERE wp.varietal  IS NOT NULL) AS with_varietal,
    COUNT(*) FILTER (WHERE jsonb_array_length(COALESCE(wp.food_tags, '[]'::jsonb)) > 0) AS with_food_tags
FROM product p
JOIN product_wine_profile wp ON wp.product_id = p.id
WHERE p.outlet_id = :outlet
  AND p.status = 'ACTIVE'
  AND p.deleted_at IS NULL;

\echo '=== 4. Wine-like population (same name/category keywords the sommelier uses) ==='
WITH wine_like AS (
    SELECT p.id, p.name, p.region, p.vintage, p.abv, p.description
    FROM product p
    LEFT JOIN category c ON c.id = p.category_id
    LEFT JOIN family f ON f.id = p.family_id
    WHERE p.outlet_id = :outlet
      AND p.status = 'ACTIVE'
      AND p.deleted_at IS NULL
      AND (
        LOWER(COALESCE(f.name, '')) LIKE '%wine%'
        OR LOWER(COALESCE(c.name, '')) LIKE '%wine%'
        OR LOWER(p.name) LIKE '%wine%'
        OR p.name ~* '(shiraz|syrah|cabernet|pinot|chardonnay|merlot|sauvignon|prosecco|champagne|riesling|malbec|grenache|tempranillo|moscato|sparkling|brut|rose|sangiovese|semillon|vermentino|gruner|albarino|nebbiolo|viognier)'
      )
)
SELECT COUNT(*)                                                          AS wine_like_products,
       COUNT(*) FILTER (WHERE p.abv IS NOT NULL)                         AS with_abv,
       COUNT(*) FILTER (WHERE NULLIF(btrim(p.region), '') IS NOT NULL)   AS with_region,
       COUNT(*) FILTER (WHERE NULLIF(btrim(p.vintage), '') IS NOT NULL)  AS with_vintage,
       COUNT(*) FILTER (WHERE NULLIF(btrim(p.description), '') IS NOT NULL) AS with_description
FROM wine_like p;

\echo '=== 5. Top 90-day wine sellers missing region/vintage/abv (fill these first) ==='
SELECT p.id,
       p.name,
       p.region,
       p.vintage,
       p.abv,
       COALESCE(wp.source, '(none)')     AS profile_source,
       SUM(si.quantity)::numeric(12, 0)  AS units_90d
FROM sale_item si
JOIN sale s       ON s.id = si.sale_id
JOIN product p    ON p.id = si.product_id
LEFT JOIN category c ON c.id = p.category_id
LEFT JOIN family f   ON f.id = p.family_id
LEFT JOIN product_wine_profile wp ON wp.product_id = p.id
WHERE s.outlet_id = :outlet
  AND s.business_date >= CURRENT_DATE - INTERVAL '90 days'
  AND COALESCE(s.status, '') NOT IN ('VOIDED', 'PARKED', 'CANCELLED')
  AND p.deleted_at IS NULL
  AND (
    LOWER(COALESCE(f.name, '')) LIKE '%wine%'
    OR LOWER(COALESCE(c.name, '')) LIKE '%wine%'
    OR LOWER(p.name) LIKE '%wine%'
    OR p.name ~* '(shiraz|syrah|cabernet|pinot|chardonnay|merlot|sauvignon|prosecco|champagne|riesling|malbec|grenache|tempranillo|moscato|sparkling|brut|rose|sangiovese|semillon|vermentino|gruner|albarino|nebbiolo|viognier)'
  )
  AND (p.region IS NULL OR NULLIF(btrim(p.vintage), '') IS NULL OR p.abv IS NULL)
GROUP BY p.id, p.name, p.region, p.vintage, p.abv, wp.source
ORDER BY units_90d DESC, p.name
LIMIT 30;

\echo '=== 6. Feedback signal collected so far (write-only today) ==='
SELECT reaction, COUNT(*) AS events, COUNT(DISTINCT product_id) AS products
FROM ai_sommelier_feedback
WHERE outlet_id = :outlet
GROUP BY reaction
ORDER BY events DESC;
