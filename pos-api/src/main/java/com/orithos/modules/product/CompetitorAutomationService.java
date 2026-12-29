package com.orithos.modules.product;

import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Service-to-service entry point for the daily competitor price collector.
 *
 * <p>Every write is scoped to one outlet and one approved AUTOMATION_ALLOWED source,
 * carries the run id, and lands as PENDING_REVIEW. Automation never verifies its own
 * observations and never touches a product price.</p>
 */
@Service
public class CompetitorAutomationService {
    private static final List<String> RUN_STATUSES = List.of("RUNNING", "OK", "PARTIAL", "BLOCKED", "FAILED");
    private static final List<String> PRICE_TYPES = List.of("STANDARD", "PROMOTION", "MULTIBUY", "MEMBER", "CLEARANCE");
    private static final List<String> TAX_BASES = List.of("INCLUDES_GST", "EXCLUDES_GST", "UNKNOWN");
    private static final List<String> MATCH_METHODS = List.of("EAN", "ATTRIBUTE", "ATTRIBUTE_INFERRED", "MANUAL");
    private static final List<String> LOOKUP_RESULTS = List.of("MATCHED", "NOT_FOUND", "UNMATCHED");

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezones;
    private final CompetitorReferenceService references;
    /** Rank (by 28-day units) that still counts as a daily "hot" SKU. */
    private final int hotTier;
    /** Rank that still counts as a "core" SKU refreshed every few days. */
    private final int coreTier;
    private final int hotStaleDays;
    private final int coreStaleDays;
    private final int tailStaleDays;
    /** How long a product the site does not match is kept out of the due list. */
    private final int lookupRetryDays;

    public CompetitorAutomationService(JdbcTemplate jdbc, BusinessTimezoneService timezones,
                                       CompetitorReferenceService references,
                                       @Value("${app.competitor.tier.hot:40}") int hotTier,
                                       @Value("${app.competitor.tier.core:400}") int coreTier,
                                       @Value("${app.competitor.stale-days.hot:3}") int hotStaleDays,
                                       @Value("${app.competitor.stale-days.core:7}") int coreStaleDays,
                                       @Value("${app.competitor.stale-days.tail:14}") int tailStaleDays,
                                       @Value("${app.competitor.lookup-retry-days:7}") int lookupRetryDays) {
        this.jdbc = jdbc;
        this.timezones = timezones;
        this.references = references;
        this.hotTier = Math.max(1, hotTier);
        this.coreTier = Math.max(this.hotTier, coreTier);
        this.hotStaleDays = Math.max(1, hotStaleDays);
        this.coreStaleDays = Math.max(this.hotStaleDays, coreStaleDays);
        this.tailStaleDays = Math.max(this.coreStaleDays, tailStaleDays);
        this.lookupRetryDays = Math.max(0, lookupRetryDays);
    }

    public Map<String, Object> watchlist(long outletId, int limit) {
        return watchlist(outletId, limit, "watchlist", null);
    }

    /**
     * @param mode              {@code watchlist} keeps the original "top N by units" view;
     *                          {@code work} additionally reports, per product, which
     *                          approved sources are due for a refresh under the tier ladder,
     *                          and drops products that are fully up to date.
     * @param maxAgeDaysOverride when &gt; 0, replaces the per-tier staleness window.
     */
    public Map<String, Object> watchlist(long outletId, int limit, String mode, Integer maxAgeDaysOverride) {
        OutletContext outlet = outlet(outletId);
        boolean workMode = mode != null && "work".equalsIgnoreCase(mode.trim());
        int wanted = Math.max(1, Math.min(limit, workMode ? 3000 : 200));
        // The due filter can drop rows, so read a wider window than we return.
        int fetch = workMode ? Math.min(3000, wanted * 3) : wanted;
        List<Map<String, Object>> products = loadProducts(outletId, outlet.zone().getId(), fetch);

        List<Long> ids = products.stream().map(row -> ((Number) row.get("productId")).longValue()).toList();
        Map<Long, List<Map<String, Object>>> tiers = priceTiers(outletId, ids);
        Map<Long, List<String>> barcodes = barcodes(outletId, ids);
        Map<Long, Map<Long, LocalDateTime>> lastSeen = lastObserved(outletId, ids);
        List<Map<String, Object>> sources = automationSources(outlet);
        List<Map<String, Object>> eligible = sources.stream()
                .filter(source -> "AUTOMATION_ALLOWED".equals(source.get("accessMode")))
                .filter(source -> Boolean.TRUE.equals(source.get("enabled")))
                .filter(source -> source.get("postcode") != null && !String.valueOf(source.get("postcode")).isBlank())
                .filter(source -> source.get("fulfillment") != null)
                .toList();
        int override = maxAgeDaysOverride == null ? 0 : maxAgeDaysOverride;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        // A SKU the site returned offers for but which never matched, or a family the site
        // confirmed it does not stock, keeps its whole family "due" on every sweep. Park
        // both outcomes for a few days instead; blocked or failed searches are not written
        // as NOT_FOUND by the collector, so they remain retryable.
        Map<Long, Set<Long>> parkedLookup = recentLookup(outletId, ids, now);

        int rank = 0;
        for (Map<String, Object> product : products) {
            rank++;
            long id = ((Number) product.get("productId")).longValue();
            String name = (String) product.get("name");
            String queryName = CompetitorNameKeys.queryName(name);
            Object volume = product.get("volumeMl");
            String tier = rank <= hotTier ? "T0" : rank <= coreTier ? "T1" : "T2";
            int staleDays = override > 0 ? override : switch (tier) {
                case "T0" -> hotStaleDays;
                case "T1" -> coreStaleDays;
                default -> tailStaleDays;
            };

            product.put("prices", tiers.getOrDefault(id, List.of()));
            product.put("barcodes", barcodes.getOrDefault(id, List.of()));
            product.put("rank", rank);
            product.put("tier", tier);
            product.put("queryName", queryName);
            product.put("familyKey", CompetitorNameKeys.familyKey(name));
            // Without a volume the SKU cannot match by attribute. It stays in the
            // list so the family is still swept and the gap is visible, not silent.
            product.put("matchable", volume != null && ((Number) volume).intValue() > 0);
            product.put("staleAfterDays", staleDays);

            Map<Long, LocalDateTime> seen = lastSeen.getOrDefault(id, Map.of());
            Set<Long> parked = parkedLookup.getOrDefault(id, Set.of());
            List<Map<String, Object>> due = new ArrayList<>();
            List<Long> suppressed = new ArrayList<>();
            LocalDateTime latest = null;
            for (Map<String, Object> source : eligible) {
                long sourceId = ((Number) source.get("sourceId")).longValue();
                LocalDateTime last = seen.get(sourceId);
                if (last != null && (latest == null || last.isAfter(latest))) latest = last;
                if (parked.contains(sourceId)) { suppressed.add(sourceId); continue; }
                boolean isDue = last == null || !last.plusDays(staleDays).isAfter(now);
                if (!isDue) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sourceId", sourceId);
                row.put("sourceKey", source.get("sourceKey"));
                row.put("lastObservedAt", last == null ? null : last.toString());
                row.put("overdueDays", last == null ? null : ChronoUnit.DAYS.between(last, now));
                due.add(row);
            }
            product.put("due", due);
            product.put("lastObservedAt", latest == null ? null : latest.toString());
            product.put("suppressed", suppressed);
        }

        if (workMode) {
            products = products.stream()
                    .filter(product -> !((List<?>) product.get("due")).isEmpty())
                    .limit(wanted)
                    .toList();
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("outletId", outletId);
        response.put("vendorId", outlet.vendorId());
        response.put("timezone", outlet.zone().getId());
        response.put("generatedAt", Instant.now().toString());
        response.put("mode", workMode ? "work" : "watchlist");
        response.put("topN", wanted);
        response.put("tiers", Map.of("hot", hotTier, "core", coreTier));
        response.put("stalenessDays", Map.of("T0", hotStaleDays, "T1", coreStaleDays, "T2", tailStaleDays));
        response.put("sources", sources);
        response.put("items", products);
        return response;
    }

    private List<Map<String, Object>> loadProducts(long outletId, String timezone, int limit) {
        String sql = """
                WITH sold AS (
                    SELECT si.product_id, SUM(si.quantity) AS units
                    FROM sale s
                    JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                      AND s.linked_sale_id IS NULL
                      AND COALESCE(s.business_date, s.local_sold_at::date)
                          >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - 28
                    GROUP BY si.product_id
                )
                SELECT p.id, p.name, p.volume_ml, p.abv, p.vintage, p.case_quantity,
                       COALESCE(sold.units, 0) AS units,
                       COALESCE(pc.landed_cost, pc.average_cost, pc.cost, p.cost) AS unit_cost
                FROM product p
                LEFT JOIN sold ON sold.product_id = p.id
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                ORDER BY units DESC, p.name, p.id
                LIMIT ?
                """;
        return jdbc.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productId", rs.getLong("id"));
            row.put("name", rs.getString("name"));
            row.put("volumeMl", rs.getObject("volume_ml") == null ? null : rs.getInt("volume_ml"));
            row.put("abv", rs.getObject("abv") == null ? null : rs.getDouble("abv"));
            row.put("vintage", rs.getString("vintage"));
            row.put("caseQuantity", rs.getObject("case_quantity") == null ? null : rs.getDouble("case_quantity"));
            row.put("units28d", rs.getDouble("units"));
            row.put("unitCost", rs.getObject("unit_cost") == null ? null : rs.getDouble("unit_cost"));
            return row;
        }, outletId, timezone, outletId, limit);
    }

    /** Recent UNMATCHED and confirmed NOT_FOUND lookups, which should not be searched daily. */
    private Map<Long, Set<Long>> recentLookup(long outletId, List<Long> ids, LocalDateTime now) {
        Map<Long, Set<Long>> result = new LinkedHashMap<>();
        if (ids.isEmpty() || lookupRetryDays <= 0) return result;
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(ids);
        jdbc.query("SELECT product_id, source_id, result, checked_at FROM competitor_price_lookup "
                        + "WHERE outlet_id = ? AND result IN ('UNMATCHED', 'NOT_FOUND') AND product_id IN ("
                        + placeholders + ")",
                (RowCallbackHandler) rs -> {
                    Timestamp checked = rs.getTimestamp("checked_at");
                    LocalDateTime checkedAt = checked == null ? null : checked.toLocalDateTime();
                    if (!lookupStopsRetry(rs.getString("result"), checkedAt, now, lookupRetryDays)) return;
                    result.computeIfAbsent(rs.getLong("product_id"), key -> new HashSet<>())
                            .add(rs.getLong("source_id"));
                }, args.toArray());
        return result;
    }

    /**
     * A priced-but-unmatched family and a site-confirmed empty family both stop retrying
     * for the retry window. Other lookup outcomes (matched, or an in-progress search) do not
     * suppress due work.
     */
    static boolean lookupStopsRetry(String result, LocalDateTime checkedAt, LocalDateTime now, int retryDays) {
        return ("UNMATCHED".equals(result) || "NOT_FOUND".equals(result))
                && parkedForRetry(checkedAt, now, retryDays);
    }

    /**
     * True when a failed match is recent enough that retrying it would just re-search the
     * same family again. After the window it is retried, so a fixed product or a site
     * change is picked up without manual intervention.
     */
    static boolean parkedForRetry(LocalDateTime checkedAt, LocalDateTime now, int retryDays) {
        return retryDays > 0 && checkedAt != null && checkedAt.isAfter(now.minusDays(retryDays));
    }

    private Map<Long, Map<Long, LocalDateTime>> lastObserved(long outletId, List<Long> ids) {
        Map<Long, Map<Long, LocalDateTime>> result = new LinkedHashMap<>();
        if (ids.isEmpty()) return result;
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(ids);
        jdbc.query("SELECT product_id, source_id, max(observed_at) AS last_at "
                        + "FROM competitor_price_observation WHERE outlet_id = ? AND product_id IN ("
                        + placeholders + ") GROUP BY product_id, source_id",
                (RowCallbackHandler) rs -> {
                    Timestamp last = rs.getTimestamp("last_at");
                    result.computeIfAbsent(rs.getLong("product_id"), key -> new LinkedHashMap<>())
                            .put(rs.getLong("source_id"), last == null ? null : last.toLocalDateTime());
                }, args.toArray());
        return result;
    }

    public long startRun(long outletId, long sourceId) {
        OutletContext outlet = outlet(outletId);
        SourceConfig source = sourceConfig(outlet, sourceId);
        if (!"AUTOMATION_ALLOWED".equals(source.accessMode())) {
            throw new BusinessException(40300, "Source is not approved for automated capture.");
        }
        LocalDate runDate = LocalDate.now(outlet.zone());
        Long id = jdbc.queryForObject("""
                INSERT INTO competitor_price_run (vendor_id, outlet_id, source_id, run_date)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (vendor_id, outlet_id, source_id, run_date) DO UPDATE SET
                    started_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'), finished_at = NULL,
                    status = 'RUNNING', products_targeted = 0, families_targeted = 0,
                    requests_issued = 0, observations_inserted = 0,
                    observations_skipped = 0, error_code = NULL, notes = NULL, egress_ip = NULL
                RETURNING id
                """, Long.class, outlet.vendorId(), outletId, sourceId, runDate);
        return id == null ? 0 : id;
    }

    public void finishRun(long outletId, long runId, String status, int productsTargeted,
                          int observationsInserted, int observationsSkipped, String errorCode,
                          String notes, String egressIp) {
        finishRun(outletId, runId, status, productsTargeted, 0, 0, observationsInserted,
                observationsSkipped, errorCode, notes, egressIp);
    }

    public void finishRun(long outletId, long runId, String status, int productsTargeted,
                          int familiesTargeted, int requestsIssued, int observationsInserted,
                          int observationsSkipped, String errorCode, String notes, String egressIp) {
        String normalized = status == null ? "FAILED" : status.trim().toUpperCase();
        if (!RUN_STATUSES.contains(normalized)) {
            throw new BusinessException(40000, "Unknown run status.");
        }
        int updated = jdbc.update("""
                UPDATE competitor_price_run
                SET finished_at = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'), status = ?,
                    products_targeted = ?, families_targeted = ?, requests_issued = ?,
                    observations_inserted = ?, observations_skipped = ?,
                    error_code = ?, notes = ?, egress_ip = ?
                WHERE id = ? AND outlet_id = ?
                """, normalized, Math.max(0, productsTargeted), Math.max(0, familiesTargeted),
                Math.max(0, requestsIssued), Math.max(0, observationsInserted),
                Math.max(0, observationsSkipped), trimToNull(errorCode, 64), trimToNull(notes, 1024),
                trimToNull(egressIp, 64), runId, outletId);
        if (updated == 0) throw new BusinessException(40410, "Competitor price run not found.");
    }

    @Transactional
    public Map<String, Object> ingest(long outletId, long runId, long sourceId,
                                      List<AutomatedObservation> observations, String egressIp) {
        OutletContext outlet = outlet(outletId);
        SourceConfig source = sourceConfig(outlet, sourceId);
        if (!"AUTOMATION_ALLOWED".equals(source.accessMode())) {
            throw new BusinessException(40300, "Source is not approved for automated capture.");
        }
        requireRunningRun(outletId, runId, sourceId);
        if (observations == null || observations.isEmpty()) {
            return Map.of("inserted", 0, "skipped", 0, "egressIp", egressIp == null ? "" : egressIp);
        }
        if (observations.size() > 500) {
            throw new BusinessException(40000, "Too many observations in one batch (max 500).");
        }

        Map<Long, Boolean> owned = ownedProducts(outletId, observations.stream()
                .map(AutomatedObservation::productId).filter(java.util.Objects::nonNull).distinct().toList());

        int inserted = 0;
        int skipped = 0;
        Instant now = Instant.now();
        for (AutomatedObservation row : observations) {
            String invalid = validate(row, owned, now);
            if (invalid != null) {
                skipped++;
                continue;
            }
            BigDecimal unitPrice = CompetitorPriceController.calculateUnitPrice(
                    row.observedPrice(), row.volumeMl(), row.packSize() == null ? 1 : row.packSize());
            LocalDateTime observedAt = row.observedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
            int changed = jdbc.update("""
                    INSERT INTO competitor_price_observation
                      (vendor_id, outlet_id, product_id, source_id, competitor_product_name, barcode,
                       volume_ml, vintage, pack_size, price_type, price_tax_basis, observed_price,
                       member_price, unit_price, unit_price_basis, promotion_terms, promotion_starts_at,
                       promotion_ends_at, postcode, fulfillment, source_url, evidence_url, capture_method,
                       match_method, match_confidence, review_status, observed_at, observed_timezone,
                       created_by, run_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                            'AUTOMATED_BROWSER', ?, ?, 'PENDING_REVIEW', ?, ?, NULL, ?)
                    ON CONFLICT (run_id, product_id, price_type, pack_size) WHERE run_id IS NOT NULL
                    DO NOTHING
                    """,
                    outlet.vendorId(), outletId, row.productId(), sourceId,
                    trimToNull(row.competitorProductName(), 512), trimToNull(row.barcode(), 64),
                    row.volumeMl(), trimToNull(row.vintage(), 16),
                    row.packSize() == null ? 1 : row.packSize(),
                    row.priceType() == null ? "STANDARD" : row.priceType().toUpperCase(),
                    row.priceTaxBasis() == null ? "INCLUDES_GST" : row.priceTaxBasis().toUpperCase(),
                    row.observedPrice(), row.memberPrice(), unitPrice,
                    row.volumeMl() != null && row.volumeMl() > 0 ? "PER_LITRE" : "PER_UNIT",
                    trimToNull(row.promotionTerms(), 512),
                    toUtc(row.promotionStartsAt()), toUtc(row.promotionEndsAt()),
                    source.postcode(), source.fulfillment(),
                    row.sourceUrl().trim(), row.evidenceUrl().trim(),
                    row.matchMethod() == null ? "ATTRIBUTE" : row.matchMethod().toUpperCase(),
                    row.matchConfidence(), observedAt,
                    row.observedTimezone() == null ? outlet.zone().getId() : row.observedTimezone(),
                    runId);
            if (changed > 0) inserted++;
            else skipped++;
        }
        return Map.of("inserted", inserted, "skipped", skipped,
                "egressIp", egressIp == null ? "" : egressIp);
    }

    public List<Map<String, Object>> reference(long outletId, List<Long> productIds) {
        OutletContext outlet = outlet(outletId);
        return references.forProducts(outlet.vendorId(), outletId, productIds);
    }

    /**
     * Records what the last deliberate check found for a product/source pair, so "not sold
     * here" stops looking the same as "not collected yet".
     */
    @Transactional
    public Map<String, Object> recordLookups(long outletId, long runId, long sourceId, List<LookupRow> rows) {
        OutletContext outlet = outlet(outletId);
        SourceConfig source = sourceConfig(outlet, sourceId);
        if (!"AUTOMATION_ALLOWED".equals(source.accessMode())) {
            throw new BusinessException(40300, "Source is not approved for automated capture.");
        }
        requireRunningRun(outletId, runId, sourceId);
        if (rows == null || rows.isEmpty()) return Map.of("recorded", 0);
        if (rows.size() > 1000) {
            throw new BusinessException(40000, "Too many lookups in one batch (max 1000).");
        }
        Map<Long, Boolean> owned = ownedProducts(outletId, rows.stream()
                .map(LookupRow::productId).filter(java.util.Objects::nonNull).toList());
        int recorded = 0;
        for (LookupRow row : rows) {
            if (row == null || row.productId() == null || !owned.containsKey(row.productId())) continue;
            String result = row.result() == null ? null : row.result().trim().toUpperCase();
            if (!LOOKUP_RESULTS.contains(result)) continue;
            jdbc.update("""
                    INSERT INTO competitor_price_lookup
                      (vendor_id, outlet_id, source_id, product_id, family_key, result, checked_at, last_run_id)
                    VALUES (?, ?, ?, ?, ?, ?, (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'), ?)
                    ON CONFLICT (outlet_id, source_id, product_id) DO UPDATE SET
                      family_key = EXCLUDED.family_key, result = EXCLUDED.result,
                      checked_at = EXCLUDED.checked_at, last_run_id = EXCLUDED.last_run_id,
                      updated_at = CURRENT_TIMESTAMP
                    """, outlet.vendorId(), outletId, sourceId, row.productId(),
                    trimToNull(row.familyKey(), 160), result, runId);
            recorded++;
        }
        return Map.of("recorded", recorded);
    }

    private void requireRunningRun(long outletId, long runId, long sourceId) {
        List<Map<String, Object>> runRows = jdbc.query(
                "SELECT source_id, status FROM competitor_price_run WHERE id = ? AND outlet_id = ?",
                (rs, rowNum) -> Map.<String, Object>of(
                        "source_id", rs.getLong("source_id"), "status", rs.getString("status")),
                runId, outletId);
        if (runRows.isEmpty()) throw new BusinessException(40410, "Competitor price run not found.");
        Map<String, Object> run = runRows.get(0);
        if (((Number) run.get("source_id")).longValue() != sourceId) {
            throw new BusinessException(40000, "Run does not belong to this source.");
        }
        if (!"RUNNING".equals(run.get("status"))) {
            throw new BusinessException(40900, "Run is not accepting observations.");
        }
    }

    private Map<Long, Boolean> ownedProducts(long outletId, List<Long> productIds) {
        Map<Long, Boolean> owned = new LinkedHashMap<>();
        if (productIds.isEmpty()) return owned;
        String placeholders = String.join(",", Collections.nCopies(productIds.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(productIds);
        jdbc.query("SELECT id FROM product WHERE outlet_id = ? AND deleted_at IS NULL AND id IN ("
                        + placeholders + ")", (RowCallbackHandler) rs -> owned.put(rs.getLong("id"), true),
                args.toArray());
        return owned;
    }

    private String validate(AutomatedObservation row, Map<Long, Boolean> owned, Instant now) {
        if (row == null || row.productId() == null || !owned.containsKey(row.productId())) return "product";
        if (row.observedPrice() == null || row.observedPrice().signum() <= 0) return "price";
        if (row.volumeMl() != null && row.volumeMl() <= 0) return "volume";
        if (row.packSize() != null && row.packSize() <= 0) return "pack";
        if (row.priceType() != null && !PRICE_TYPES.contains(row.priceType().toUpperCase())) return "priceType";
        if (row.priceTaxBasis() != null && !TAX_BASES.contains(row.priceTaxBasis().toUpperCase())) return "taxBasis";
        if (row.matchMethod() != null && !MATCH_METHODS.contains(row.matchMethod().toUpperCase())) return "matchMethod";
        if (row.matchConfidence() != null
                && (row.matchConfidence().compareTo(BigDecimal.ZERO) < 0
                    || row.matchConfidence().compareTo(BigDecimal.ONE) > 0)) return "confidence";
        if (row.observedAt() == null) return "observedAt";
        if (row.observedAt().toInstant().isAfter(now.plusSeconds(600))) return "future";
        if (!httpUrl(row.sourceUrl())) return "sourceUrl";
        if (!httpUrl(row.evidenceUrl())) return "evidenceUrl";
        if (row.competitorProductName() == null || row.competitorProductName().isBlank()) return "name";
        return null;
    }

    private Map<Long, List<Map<String, Object>>> priceTiers(long outletId, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(ids);
        Map<Long, List<Map<String, Object>>> tiers = new LinkedHashMap<>();
        jdbc.query("SELECT product_id, quantity, price FROM product_price WHERE outlet_id = ? AND product_id IN ("
                        + placeholders + ") ORDER BY product_id, quantity",
                (RowCallbackHandler) rs -> {
                    Map<String, Object> tier = new LinkedHashMap<>();
                    tier.put("qty", rs.getDouble("quantity"));
                    tier.put("price", rs.getDouble("price"));
                    tiers.computeIfAbsent(rs.getLong("product_id"), key -> new ArrayList<>()).add(tier);
                }, args.toArray());
        return tiers;
    }

    private Map<Long, List<String>> barcodes(long outletId, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(outletId);
        args.addAll(ids);
        Map<Long, List<String>> codes = new LinkedHashMap<>();
        jdbc.query("SELECT product_id, code FROM product_barcode WHERE outlet_id = ? AND product_id IN ("
                + placeholders + ")", (RowCallbackHandler) rs -> codes.computeIfAbsent(rs.getLong("product_id"),
                key -> new ArrayList<>()).add(rs.getString("code")), args.toArray());
        return codes;
    }

    private List<Map<String, Object>> automationSources(OutletContext outlet) {
        return jdbc.query("""
                SELECT s.id, s.source_key, s.name, s.base_url, vp.access_mode,
                       s.source_class, s.collection_mode, vp.rate_limit_terms,
                       c.postcode, c.fulfillment, COALESCE(c.refresh_days, 7) AS refresh_days,
                       COALESCE(c.daily_request_budget, 150) AS daily_request_budget,
                       COALESCE(c.min_gap_seconds, 60) AS min_gap_seconds,
                       COALESCE(c.enabled, 0) AS enabled,
                       (SELECT max(r.run_date) FROM competitor_price_run r
                         WHERE r.vendor_id = o.vendor_id AND r.outlet_id = o.id AND r.source_id = s.id) AS last_run_date
                FROM competitor_price_source s
                JOIN outlet o ON o.id = ? AND o.deleted_at IS NULL
                LEFT JOIN vendor_competitor_source_permission vp
                  ON vp.source_id = s.id AND vp.vendor_id = o.vendor_id
                LEFT JOIN outlet_competitor_source c
                  ON c.source_id = s.id AND c.vendor_id = o.vendor_id AND c.outlet_id = o.id
                WHERE s.enabled = 1 AND (s.vendor_id IS NULL OR s.vendor_id = o.vendor_id)
                ORDER BY s.name
                """, (rs, rowNum) -> {
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("sourceId", rs.getLong("id"));
            source.put("sourceKey", rs.getString("source_key"));
            source.put("name", rs.getString("name"));
            source.put("baseUrl", rs.getString("base_url"));
            source.put("accessMode", rs.getString("access_mode"));
            source.put("postcode", rs.getString("postcode"));
            source.put("fulfillment", rs.getString("fulfillment"));
            source.put("refreshDays", rs.getInt("refresh_days"));
            source.put("sourceClass", rs.getString("source_class"));
            source.put("collectionMode", rs.getString("collection_mode"));
            source.put("rateLimitTerms", rs.getString("rate_limit_terms"));
            source.put("dailyRequestBudget", rs.getInt("daily_request_budget"));
            source.put("minGapSeconds", rs.getInt("min_gap_seconds"));
            source.put("enabled", rs.getInt("enabled") == 1);
            source.put("lastRunDate", rs.getDate("last_run_date") == null ? null
                    : rs.getDate("last_run_date").toLocalDate().toString());
            return source;
        }, outlet.id());
    }

    private SourceConfig sourceConfig(OutletContext outlet, long sourceId) {
        List<SourceConfig> rows = jdbc.query("""
                SELECT s.id, s.source_key, vp.access_mode, c.postcode, c.fulfillment,
                       COALESCE(c.enabled, 0) AS enabled
                FROM competitor_price_source s
                LEFT JOIN vendor_competitor_source_permission vp
                  ON vp.source_id = s.id AND vp.vendor_id = ?
                LEFT JOIN outlet_competitor_source c
                  ON c.source_id = s.id AND c.vendor_id = ? AND c.outlet_id = ?
                WHERE s.id = ? AND s.enabled = 1 AND (s.vendor_id IS NULL OR s.vendor_id = ?)
                """, (rs, rowNum) -> new SourceConfig(rs.getLong("id"), rs.getString("source_key"),
                rs.getString("access_mode"), rs.getString("postcode"), rs.getString("fulfillment"),
                rs.getInt("enabled") == 1),
                outlet.vendorId(), outlet.vendorId(), outlet.id(), sourceId, outlet.vendorId());
        if (rows.isEmpty()) throw new BusinessException(40410, "Competitor source not found.");
        SourceConfig config = rows.get(0);
        if (!"AUTOMATION_ALLOWED".equals(config.accessMode()) || !config.enabled()
                || config.postcode() == null || config.postcode().isBlank()
                || config.fulfillment() == null) {
            throw new BusinessException(40300, "Enable this source for the outlet with a postcode and fulfilment before automated capture.");
        }
        return config;
    }

    private OutletContext outlet(long outletId) {
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT id, vendor_id FROM outlet WHERE id = ? AND deleted_at IS NULL",
                (rs, rowNum) -> Map.<String, Object>of("id", rs.getLong("id"), "vendorId", rs.getLong("vendor_id")),
                outletId);
        if (rows.isEmpty()) throw new BusinessException(40410, "Outlet not found.");
        long vendorId = ((Number) rows.get(0).get("vendorId")).longValue();
        return new OutletContext(outletId, vendorId, timezones.zoneForVendor(vendorId));
    }

    private static LocalDateTime toUtc(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private static boolean httpUrl(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value.trim());
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static String trimToNull(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    public record AutomatedObservation(
            @Schema(description = "Store product identifier matched by automation.", example = "42")
            Long productId,
            @Schema(description = "Product name shown by the competitor.", example = "Example Shiraz 750mL")
            String competitorProductName,
            @Schema(description = "Barcode recorded for the competitor product, when available.",
                    example = "9300000000000")
            String barcode,
            @Schema(description = "Pack volume in millilitres.", example = "750")
            Integer volumeMl,
            @Schema(description = "Vintage label shown by the competitor.", example = "2023")
            String vintage,
            @Schema(description = "Number of sellable units in the observed pack.", example = "1")
            Integer packSize,
            @Schema(description = "Observed price type: STANDARD, PROMOTION, MULTIBUY, MEMBER or CLEARANCE.",
                    example = "STANDARD")
            String priceType,
            @Schema(description = "Whether the observed price includes GST: INCLUDES_GST, EXCLUDES_GST or UNKNOWN.",
                    example = "INCLUDES_GST")
            String priceTaxBasis,
            @Schema(description = "Observed shelf or online price for the pack.", example = "24.99")
            BigDecimal observedPrice,
            @Schema(description = "Member-only price recorded with the observation, when available.",
                    example = "21.99")
            BigDecimal memberPrice,
            @Schema(description = "Conditions attached to a promotion, member or clearance price.")
            String promotionTerms,
            @Schema(description = "Promotion start timestamp with offset.", example = "2026-12-01T00:00:00Z")
            OffsetDateTime promotionStartsAt,
            @Schema(description = "Promotion end timestamp with offset.", example = "2026-12-31T00:00:00Z")
            OffsetDateTime promotionEndsAt,
            @Schema(description = "URL of the competitor product page.", example = "https://example.com/product")
            String sourceUrl,
            @Schema(description = "URL of the evidence captured for the observation.",
                    example = "https://example.com/evidence")
            String evidenceUrl,
            @Schema(description = "How the competitor product was matched: EAN, ATTRIBUTE or MANUAL.",
                    example = "ATTRIBUTE")
            String matchMethod,
            @Schema(description = "Product-match confidence between 0 and 1.", example = "0.95")
            BigDecimal matchConfidence,
            @Schema(description = "Observation timestamp with offset.", example = "2026-12-18T01:02:03Z")
            OffsetDateTime observedAt,
            @Schema(description = "IANA timezone in which the observation was recorded.",
                    example = "Australia/Melbourne")
            String observedTimezone) {
    }

    private record OutletContext(long id, long vendorId, ZoneId zone) {
    }

    public record LookupRow(
            @Schema(description = "Store product identifier.", example = "42")
            Long productId,
            @Schema(description = "Product family key used for matching.")
            String familyKey,
            @Schema(description = "Lookup result status.", example = "MATCHED")
            String result) {
    }

    private record SourceConfig(long id, String sourceKey, String accessMode, String postcode,
                                String fulfillment, boolean enabled) {
    }
}
