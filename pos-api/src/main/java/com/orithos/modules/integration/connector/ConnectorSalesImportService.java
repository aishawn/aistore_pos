package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Promotes staged connector sales into the canonical Orithos sale facts read by
 * the existing AI engines.
 *
 * <p>This is deliberately narrower than a checkout import: only AI-only
 * outlets may use it, it never creates register sessions, payments or stock
 * movements, and it only accepts a complete staged sale whose every line maps
 * to a confirmed Orithos product. Unmapped sales are excluded and counted, not
 * guessed. Re-running is an idempotent upsert by (outlet, connector, external
 * sale id).</p>
 */
@Service
public class ConnectorSalesImportService {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final DateTimeFormatter SPACE_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter SPACE_DATE_TIME_MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezone;

    public ConnectorSalesImportService(JdbcTemplate jdbc, BusinessTimezoneService timezone) {
        this.jdbc = jdbc;
        this.timezone = timezone;
    }

    @Transactional
    public Map<String, Object> importSales(long sourceId, long vendorId, long outletId, Long userId) {
        Source source = requireSource(sourceId, vendorId, outletId);
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        if (!"AI_ONLY".equals(mode)) {
            throw new BusinessException(40900,
                    "External sales can only be promoted while the store is AI-only. Its existing POS is the system of record.");
        }
        Long runId = latestCompleteSalesRun(sourceId);
        if (runId == null) {
            throw new BusinessException(40900, "No complete sales synchronisation is available for this source.");
        }

        Map<String, Long> productLinks = new LinkedHashMap<>();
        jdbc.query("""
                SELECT l.external_product_id, l.product_id
                  FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id
                   AND p.outlet_id = ? AND p.deleted_at IS NULL
                 WHERE l.source_id = ?
                """, rs -> {
            productLinks.put(rs.getString("external_product_id"), rs.getLong("product_id"));
        }, outletId, sourceId);

        Map<String, List<StagedLine>> linesBySale = new LinkedHashMap<>();
        jdbc.query("""
                SELECT sale_external_id, line_key, external_product_id, name, quantity,
                       unit_price, line_total, tax
                  FROM connector_sale_line
                 WHERE source_id = ?
                 ORDER BY sale_external_id, line_key
                """, rs -> {
            linesBySale.computeIfAbsent(rs.getString("sale_external_id"), ignored -> new ArrayList<>())
                    .add(new StagedLine(
                            rs.getString("line_key"),
                            rs.getString("external_product_id"),
                            rs.getString("name"),
                            rs.getBigDecimal("quantity"),
                            rs.getBigDecimal("unit_price"),
                            rs.getBigDecimal("line_total"),
                            rs.getBigDecimal("tax")));
        }, sourceId);

        ZoneId zone = timezone.zoneForVendor(vendorId);
        String sourceSystem = sourceSystem(sourceId);
        List<StagedSale> sales = jdbc.query("""
                SELECT external_id, occurred_at_raw, status, total, tax, currency
                  FROM connector_sale
                 WHERE source_id = ?
                 ORDER BY COALESCE(occurred_at_raw, ''), external_id
                """, (rs, rowNum) -> new StagedSale(
                rs.getString("external_id"),
                rs.getString("occurred_at_raw"),
                rs.getString("status"),
                rs.getBigDecimal("total"),
                rs.getBigDecimal("tax"),
                rs.getString("currency")), sourceId);

        int matched = 0;
        int applied = 0;
        int unmatched = 0;
        int skipped = 0;
        int created = 0;
        int updated = 0;
        int retracted = 0;
        for (StagedSale sale : sales) {
            ImportDecision decision = decide(sale, linesBySale.get(sale.externalId()), productLinks, zone);
            if (decision.status() == DecisionStatus.UNMATCHED) {
                matched++;
                unmatched++;
                if (retractExisting(outletId, sourceSystem, sale.externalId())) retracted++;
                continue;
            }
            if (decision.status() == DecisionStatus.SKIPPED) {
                skipped++;
                if (retractExisting(outletId, sourceSystem, sale.externalId())) retracted++;
                continue;
            }
            matched++;
            ValidSale valid = decision.sale();
            Long existing = findExistingSaleId(outletId, sourceSystem, valid.externalId());
            if (existing == null) {
                long id = insertSale(outletId, sourceSystem, valid);
                insertLines(id, outletId, valid);
                created++;
            } else {
                updateSale(existing, outletId, sourceSystem, valid);
                jdbc.update("DELETE FROM sale_item WHERE sale_id = ? AND outlet_id = ?", existing, outletId);
                insertLines(existing, outletId, valid);
                updated++;
            }
            applied++;
        }

        Instant now = Instant.now();
        Long importId = jdbc.queryForObject("""
                INSERT INTO connector_import_run (source_id, vendor_id, outlet_id, dataset, source_run_id,
                    status, matched, applied, unmatched, skipped, created_by, created_at, finished_at)
                VALUES (?, ?, ?, 'sales', ?, 'COMPLETED', ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, sourceId, vendorId, outletId, runId, matched, applied, unmatched, skipped,
                userId, Timestamp.from(now), Timestamp.from(now));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", importId);
        result.put("sourceId", sourceId);
        result.put("vendorId", vendorId);
        result.put("outletId", outletId);
        result.put("dataset", "sales");
        result.put("status", "COMPLETED");
        result.put("matched", matched);
        result.put("applied", applied);
        result.put("unmatched", unmatched);
        result.put("skipped", skipped);
        result.put("created", created);
        result.put("updated", updated);
        result.put("retracted", retracted);
        result.put("sourceRunId", runId);
        result.put("createdAt", now);
        result.put("finishedAt", now);
        return result;
    }

    private Source requireSource(long sourceId, long vendorId, long outletId) {
        List<Source> rows = jdbc.query("""
                SELECT id, vendor_id, outlet_id FROM connector_source
                 WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, (rs, rowNum) -> new Source(
                rs.getLong("id"), rs.getLong("vendor_id"), rs.getLong("outlet_id")),
                sourceId, vendorId, outletId);
        if (rows.isEmpty()) throw new BusinessException(40400, "Connector source not found for this store.");
        return rows.getFirst();
    }

    private Long latestCompleteSalesRun(long sourceId) {
        List<Long> runs = jdbc.query("""
                SELECT r.id FROM connector_run r
                 WHERE r.source_id = ? AND r.status IN ('SUCCEEDED', 'PARTIAL')
                   AND r.summary IS NOT NULL
                   AND r.summary -> 'sales' ->> 'complete' = 'true'
                 ORDER BY r.id DESC LIMIT 1
                """, (rs, rowNum) -> rs.getLong("id"), sourceId);
        return runs.isEmpty() ? null : runs.getFirst();
    }

    private static String sourceSystem(long sourceId) {
        return "connector:" + sourceId;
    }

    /**
     * A sale is imported only when its status, time, total, currency and ALL
     * lines are usable and mapped. Mapping at line granularity is what prevents
     * partial demand being counted as if it were the whole sale.
     */
    ImportDecision decide(StagedSale sale, List<StagedLine> lines, Map<String, Long> productLinks, ZoneId zone) {
        if (sale.externalId() == null || sale.externalId().isBlank() || sale.externalId().length() > 160) {
            return ImportDecision.skipped();
        }
        String status = mapStatus(sale.status());
        if (status == null) return ImportDecision.skipped();
        SoldAt soldAt = parseOccurredAt(sale.occurredAtRaw(), zone);
        if (soldAt == null) return ImportDecision.skipped();
        if (sale.total() == null) return ImportDecision.skipped();
        if (sale.total().signum() < 0 && !"REFUNDED".equals(status)) return ImportDecision.skipped();
        String currency = sale.currency() == null ? null : sale.currency().trim().toUpperCase(Locale.ROOT);
        if (currency != null && !currency.isBlank() && !"AUD".equals(currency)) return ImportDecision.skipped();
        if (lines == null || lines.isEmpty()) return ImportDecision.skipped();

        boolean allMapped = true;
        boolean hasQuantity = false;
        BigDecimal totalQuantity = ZERO;
        for (StagedLine line : lines) {
            if (line.quantity() == null) return ImportDecision.skipped();
            if (line.quantity().signum() != 0) hasQuantity = true;
            // Native Shopfront imports store units as a positive count and
            // express refunds through negative line totals/quantities.
            totalQuantity = totalQuantity.add(line.quantity().abs());
        }
        if (!hasQuantity) return ImportDecision.skipped();

        List<ValidLine> mapped = new ArrayList<>();
        for (StagedLine line : lines) {
            Long productId = line.externalProductId() == null ? null : productLinks.get(line.externalProductId());
            if (productId == null) {
                allMapped = false;
                continue;
            }
            BigDecimal quantity = line.quantity().setScale(4, RoundingMode.HALF_UP);
            BigDecimal lineTotal = line.lineTotal() == null ? ZERO : money(line.lineTotal());
            BigDecimal unitPrice = line.unitPrice() == null
                    ? (quantity.signum() == 0 ? ZERO : lineTotal.divide(quantity, 4, RoundingMode.HALF_UP))
                    : line.unitPrice().setScale(4, RoundingMode.HALF_UP);
            mapped.add(new ValidLine(line.lineKey(), productId, line.name(), quantity, unitPrice, lineTotal,
                    line.tax() == null ? null : money(line.tax())));
        }
        if (!allMapped) return ImportDecision.unmatched();

        return ImportDecision.ok(new ValidSale(
                sale.externalId(), status, soldAt,
                money(sale.total()),
                sale.tax() == null ? null : money(sale.tax()),
                totalQuantity.setScale(0, RoundingMode.HALF_UP).intValue(),
                mapped));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    static String mapStatus(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "COMPLETED", "COMPLETE", "PAID", "CLOSED", "SETTLED", "FINALISED", "FINALIZED",
                    "CAPTURED", "DONE" -> "COMPLETED";
            case "INCOMPLETE" -> "INCOMPLETE";
            case "PARKED", "OPEN", "SAVED" -> "PARKED";
            case "REFUNDED" -> "REFUNDED";
            case "VOID", "VOIDED", "CANCELLED", "CANCELED" -> "VOIDED";
            default -> null;
        };
    }

    static SoldAt parseOccurredAt(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        try {
            Instant instant = Instant.parse(value);
            return fromInstant(instant, zone);
        } catch (DateTimeParseException ignored) {}
        try {
            ZonedDateTime zoned = ZonedDateTime.parse(value);
            return fromInstant(zoned.toInstant(), zone);
        } catch (DateTimeParseException ignored) {}
        try {
            OffsetDateTime offset = OffsetDateTime.parse(value);
            return fromInstant(offset.toInstant(), zone);
        } catch (DateTimeParseException ignored) {}
        LocalDateTime local = null;
        try {
            local = LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            try {
                local = LocalDateTime.parse(value, SPACE_DATE_TIME);
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    local = LocalDateTime.parse(value, SPACE_DATE_TIME_MINUTE);
                } catch (DateTimeParseException ignoredTwice) {}
            }
        }
        if (local != null) {
            ZonedDateTime zoned = local.atZone(zone);
            return new SoldAt(zoned.toLocalDate(), local, zoned.toInstant());
        }
        try {
            LocalDate date = LocalDate.parse(value);
            LocalDateTime start = date.atStartOfDay();
            ZonedDateTime zoned = start.atZone(zone);
            return new SoldAt(date, start, zoned.toInstant());
        } catch (DateTimeParseException ignored) {}
        return null;
    }

    private static SoldAt fromInstant(Instant instant, ZoneId zone) {
        ZonedDateTime zoned = instant.atZone(zone);
        return new SoldAt(zoned.toLocalDate(), zoned.toLocalDateTime(), instant);
    }

    private Long findExistingSaleId(long outletId, String sourceSystem, String externalId) {
        List<Long> ids = jdbc.query(
                "SELECT id FROM sale WHERE outlet_id = ? AND source_system = ? AND external_id = ? LIMIT 2",
                (rs, rowNum) -> rs.getLong(1), outletId, sourceSystem, externalId);
        if (ids.size() > 1) throw new IllegalStateException("Duplicate imported sale identity: " + externalId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    /**
     * Removes stale promoted facts when the latest staged source row is no
     * longer importable. Leaving the old COMPLETED sale behind would silently
     * overstate revenue and demand after a refund, void or unmapped product.
     */
    private boolean retractExisting(long outletId, String sourceSystem, String externalId) {
        if (externalId == null || externalId.isBlank() || externalId.length() > 160) return false;
        List<Long> ids = jdbc.query(
                "SELECT id FROM sale WHERE outlet_id = ? AND source_system = ? AND external_id = ? AND status <> 'VOIDED'",
                (rs, rowNum) -> rs.getLong(1), outletId, sourceSystem, externalId);
        if (ids.isEmpty()) return false;
        for (Long id : ids) {
            jdbc.update("""
                    UPDATE sale SET status = 'VOIDED', total_quantity = 0, total_price = 0, total_tax = 0,
                           outstanding = 0, total_change = 0, cashout = 0, updated_at = CURRENT_TIMESTAMP
                     WHERE id = ? AND outlet_id = ? AND source_system = ?
                    """, id, outletId, sourceSystem);
            jdbc.update("DELETE FROM sale_item WHERE sale_id = ? AND outlet_id = ?", id, outletId);
        }
        return true;
    }

    private long insertSale(long outletId, String sourceSystem, ValidSale sale) {
        return jdbc.queryForObject("""
                INSERT INTO sale (outlet_id, status, total_quantity, total_price, total_tax,
                                  outstanding, total_change, cashout, business_date, local_sold_at,
                                  created_at, updated_at, source_system, external_id)
                VALUES (?, ?, ?, ?, ?, 0, 0, 0, ?, ?, ?, CURRENT_TIMESTAMP, ?, ?)
                RETURNING id
                """, Long.class, outletId, sale.status(), sale.totalQuantity(), sale.totalPrice(), sale.totalTax(),
                Date.valueOf(sale.soldAt().businessDate()), Timestamp.valueOf(sale.soldAt().localSoldAt()),
                Timestamp.from(sale.soldAt().instant()), sourceSystem, sale.externalId());
    }

    private void updateSale(long saleId, long outletId, String sourceSystem, ValidSale sale) {
        jdbc.update("""
                UPDATE sale SET status = ?, total_quantity = ?, total_price = ?, total_tax = ?,
                       outstanding = 0, total_change = 0, cashout = 0,
                       business_date = ?, local_sold_at = ?, created_at = COALESCE(?, created_at),
                       updated_at = CURRENT_TIMESTAMP
                 WHERE id = ? AND outlet_id = ? AND source_system = ?
                """, sale.status(), sale.totalQuantity(), sale.totalPrice(), sale.totalTax(),
                Date.valueOf(sale.soldAt().businessDate()), Timestamp.valueOf(sale.soldAt().localSoldAt()),
                Timestamp.from(sale.soldAt().instant()), saleId, outletId, sourceSystem);
    }

    private void insertLines(long saleId, long outletId, ValidSale sale) {
        for (ValidLine line : sale.lines()) {
            jdbc.update("""
                    INSERT INTO sale_item (sale_id, product_id, outlet_id, quantity, base_price, total_price,
                                           tax, note, external_line_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, saleId, line.productId(), outletId, line.quantity(), line.unitPrice(), line.lineTotal(),
                    line.tax(), line.name() == null ? null : truncate(line.name(), 255),
                    truncate(line.lineKey(), 64));
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record Source(long id, long vendorId, long outletId) {}
    record SoldAt(LocalDate businessDate, LocalDateTime localSoldAt, Instant instant) {}
    record StagedSale(String externalId, String occurredAtRaw, String status, BigDecimal total,
                      BigDecimal tax, String currency) {}
    record StagedLine(String lineKey, String externalProductId, String name, BigDecimal quantity,
                      BigDecimal unitPrice, BigDecimal lineTotal, BigDecimal tax) {}
    record ValidLine(String lineKey, Long productId, String name, BigDecimal quantity,
                     BigDecimal unitPrice, BigDecimal lineTotal, BigDecimal tax) {}
    record ValidSale(String externalId, String status, SoldAt soldAt, BigDecimal totalPrice,
                     BigDecimal totalTax, int totalQuantity, List<ValidLine> lines) {}
    enum DecisionStatus { OK, UNMATCHED, SKIPPED }
    record ImportDecision(DecisionStatus status, ValidSale sale) {
        static ImportDecision ok(ValidSale sale) { return new ImportDecision(DecisionStatus.OK, sale); }
        static ImportDecision unmatched() { return new ImportDecision(DecisionStatus.UNMATCHED, null); }
        static ImportDecision skipped() { return new ImportDecision(DecisionStatus.SKIPPED, null); }
    }
}
