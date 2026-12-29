package com.orithos.modules.ai.replenishment;

import com.orithos.common.BusinessTimezoneService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;

@Service
public class InventoryDailySnapshotService {
    private static final Logger log = LoggerFactory.getLogger(InventoryDailySnapshotService.class);
    private static final LocalTime CAPTURE_AFTER = LocalTime.of(23, 45);
    public static final int RETENTION_DAYS = 400;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;
    private final TransactionTemplate transactionTemplate;

    public InventoryDailySnapshotService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                                         TransactionTemplate transactionTemplate) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
        this.transactionTemplate = transactionTemplate;
    }

    public void captureDueOutlets() {
        List<Outlet> outlets = jdbc.query("""
                SELECT id, vendor_id FROM outlet WHERE deleted_at IS NULL ORDER BY id
                """, (rs, rowNum) -> new Outlet(rs.getLong("id"), rs.getLong("vendor_id")));
        for (Outlet outlet : outlets) {
            var zone = businessTimezone.zoneForVendor(outlet.vendorId());
            ZonedDateTime localNow = ZonedDateTime.now(zone);
            if (!shouldCaptureAt(localNow.toLocalTime())) continue;
            try {
                captureOutlet(outlet.id(), localNow.toLocalDate());
            } catch (RuntimeException error) {
                log.warn("Inventory daily snapshot failed outletId={} businessDate={} errorType={}",
                        outlet.id(), localNow.toLocalDate(), error.getClass().getSimpleName());
            }
        }
    }

    public boolean captureOutlet(long outletId, LocalDate businessDate) {
        return Boolean.TRUE.equals(transactionTemplate.execute(
                status -> captureOutletInTransaction(outletId, businessDate)));
    }

    private boolean captureOutletInTransaction(long outletId, LocalDate businessDate) {
        int expected = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product p
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE' AND p.track_inventory = 1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, Integer.class, outletId);
        List<Long> captureIds = jdbc.query("""
                INSERT INTO inventory_snapshot_capture
                    (outlet_id, business_date, expected_products, capture_status)
                VALUES (?, ?, ?, 'CAPTURING')
                ON CONFLICT (outlet_id, business_date) DO NOTHING
                RETURNING id
                """, (rs, rowNum) -> rs.getLong(1), outletId, businessDate, expected);
        if (captureIds.isEmpty()) return false;

        // A tracked product without an inventory row has no recorded stock. Treat it
        // as zero so one or two catalogue rows do not keep every daily capture PARTIAL.
        //
        // on_order is derived from the open purchase orders rather than copied from
        // product_inventory.on_order: that column is never maintained, which made every
        // snapshot report zero stock on the way and kept the AI re-suggesting ordered SKUs.
        int recorded = jdbc.update("""
                WITH open_orders AS (
                    SELECT op.outlet_id, op.product_id,
                           SUM(GREATEST(op.ordered_quantity - COALESCE(op.received_quantity, 0), 0)) AS on_order
                    FROM order_product op
                    JOIN purchase_order po ON po.id = op.order_id AND po.outlet_id = op.outlet_id
                    WHERE po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')
                    GROUP BY op.outlet_id, op.product_id
                )
                INSERT INTO inventory_daily_snapshot
                    (outlet_id, product_id, business_date, quantity, on_order, captured_at)
                SELECT p.outlet_id, p.id, ?, GREATEST(COALESCE(pi.quantity, 0), 0), COALESCE(open_orders.on_order, 0), CURRENT_TIMESTAMP
                FROM product p
                LEFT JOIN product_inventory pi ON pi.product_id = p.id AND pi.outlet_id = p.outlet_id
                LEFT JOIN open_orders ON open_orders.product_id = p.id AND open_orders.outlet_id = p.outlet_id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL
                  AND p.status = 'ACTIVE' AND p.track_inventory = 1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                ON CONFLICT (outlet_id, product_id, business_date) DO NOTHING
                """, businessDate, outletId);
        Integer quantityProducts = jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_daily_snapshot
                WHERE outlet_id = ? AND business_date = ? AND quantity IS NOT NULL
                """, Integer.class, outletId, businessDate);
        String status = expected > 0 && recorded == expected && quantityProducts == expected
                ? "COMPLETE" : expected == 0 ? "EMPTY" : "PARTIAL";
        jdbc.update("""
                UPDATE inventory_snapshot_capture
                SET recorded_products = ?, quantity_products = ?, capture_status = ?
                WHERE id = ?
                """, recorded, quantityProducts, status, captureIds.getFirst());

        LocalDate retentionCutoff = businessDate.minusDays(RETENTION_DAYS);
        jdbc.update("DELETE FROM inventory_daily_snapshot WHERE outlet_id = ? AND business_date < ?",
                outletId, retentionCutoff);
        jdbc.update("DELETE FROM inventory_snapshot_capture WHERE outlet_id = ? AND business_date < ?",
                outletId, retentionCutoff);
        log.info("Inventory daily snapshot completed outletId={} businessDate={} status={} recorded={} expected={} withQuantity={}",
                outletId, businessDate, status, recorded, expected, quantityProducts);
        return true;
    }

    static boolean shouldCaptureAt(LocalTime localTime) {
        return !localTime.isBefore(CAPTURE_AFTER);
    }

    private record Outlet(long id, long vendorId) { }
}
