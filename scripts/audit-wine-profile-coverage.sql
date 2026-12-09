-- Read-only audit of wine profile coverage for one outlet.
-- Nothing here writes, updates, or locks business data.
--
-- Usage (read-only session):
--   psql "$POSTGRESQL_URL" -v outlet=87 -f scripts/audit-wine-profile-coverage.sql
--
-- `outlet` is the Orithos outlet_id (SKR = 87). Override with -v outlet=NN.

\if :{?outlet}
\else
  \set outlet 87
\endif

\echo '=== 1. Catalogue fields filled (active products) ==='
SELECT
    COUNT(*)                                                                   AS active_products,
    COUNT(*) FILTER (WHERE NULLIF(btrim(p.region), '')  IS NOT NULL)           AS with_region,
    COUNT(*) FILTER (WHERE NULLIF(btrim(p.vintage), '') IS NOT NULL)           AS with_vintage,
    COUNT(*) FILTER (WHERE p.abv IS NOT NULL)                                  AS with_abv,
    COUNT(*) FILTER (WHERE p.volume_ml IS NOT NULL)                            AS with_volume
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

\echo '=== 4. Top sellers missing region/vintage/abv (fill these first) ==='
SELECT p.id,
       p.name,
       p.region,
       p.vintage,
       p.abv,
       COALESCE(wp.source, '(none)') AS profile_source
FROM product p
LEFT JOIN product_wine_profile wp ON wp.product_id = p.id
WHERE p.outlet_id = :outlet
  AND p.status = 'ACTIVE'
  AND p.deleted_at IS NULL
  AND (p.region IS NULL OR NULLIF(btrim(p.vintage), '') IS NULL OR p.abv IS NULL)
ORDER BY p.name
LIMIT 50;

\echo '=== 5. Feedback signal collected so far (write-only today) ==='
SELECT reaction, COUNT(*) AS events, COUNT(DISTINCT product_id) AS products
FROM ai_sommelier_feedback
WHERE outlet_id = :outlet
GROUP BY reaction
ORDER BY events DESC;
