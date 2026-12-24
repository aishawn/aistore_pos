package com.orithos.tenant;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Lifecycle and status boundary for the bundled sample dataset.
 *
 * <p>Seeding happens once, when signup asks for sample data. The tenant then
 * owns those rows: ordinary create/edit/delete operations are allowed. A reset
 * is an explicit, confirmed admin action which rebuilds only the first outlet
 * from the same bundled snapshot.</p>
 */
@Service
public class TenantSampleDataService {

    private static final Logger log = LoggerFactory.getLogger(TenantSampleDataService.class);
    public static final String RESET_CONFIRM_PHRASE = "RESET SAMPLE";

    private final JdbcTemplate jdbc;
    private final VendorMapper vendorMapper;
    private final SampleDataSeeder seeder;
    private final ObjectMapper objectMapper;
    private final DemoSampleRefreshPolicy demoRefreshPolicy;
    /** One background lane so sample prep never makes signup wait on a multi-second bulk load. */
    private final ExecutorService seedExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "tenant-sample-seed");
        thread.setDaemon(true);
        return thread;
    });

    public TenantSampleDataService(JdbcTemplate jdbc, VendorMapper vendorMapper,
                                   SampleDataSeeder seeder, ObjectMapper objectMapper,
                                   DemoSampleRefreshPolicy demoRefreshPolicy) {
        this.jdbc = jdbc;
        this.vendorMapper = vendorMapper;
        this.seeder = seeder;
        this.objectMapper = objectMapper;
        this.demoRefreshPolicy = demoRefreshPolicy;
    }

    /**
     * Called by public signup after the new store has committed. Records a
     * durable QUEUED status and returns immediately; the bulk load runs on the
     * dedicated background lane. Never throws into signup.
     */
    public Map<String, Object> enqueueSeedForNewTenant(long vendorId, long outletId, long ownerId) {
        try {
            SampleDataSeeder.SnapshotInfo info = seeder.snapshotInfo();
            jdbc.update("INSERT INTO tenant_sample_seed (vendor_id, outlet_id, status, dataset_key, dataset_version, "
                            + "source_store_key, seeded_at, seeded_by, stats_json, last_error, updated_at) "
                            + "VALUES (?, ?, 'QUEUED', ?, ?, ?, NULL, ?, NULL, NULL, CURRENT_TIMESTAMP) "
                            + "ON CONFLICT (vendor_id) DO UPDATE SET outlet_id=EXCLUDED.outlet_id, status='QUEUED', "
                            + "dataset_key=EXCLUDED.dataset_key, dataset_version=EXCLUDED.dataset_version, "
                            + "source_store_key=EXCLUDED.source_store_key, seeded_at=NULL, "
                            + "seeded_by=EXCLUDED.seeded_by, stats_json=NULL, last_error=NULL, "
                            + "updated_at=CURRENT_TIMESTAMP",
                    vendorId, outletId, info.datasetKey(), info.datasetVersion(), info.sourceStoreKey(), ownerId);
            seedExecutor.execute(() -> runSeed(vendorId, outletId, ownerId));
            return status(vendorId);
        } catch (Exception e) {
            log.error("Could not enqueue sample data seed for vendor {} outlet {}: {}", vendorId, outletId, rootMessage(e));
            try {
                seeder.recordFailure(vendorId, outletId, rootMessage(e));
            } catch (Exception recordFailure) {
                log.error("Could not record sample seed failure for vendor {}: {}", vendorId, rootMessage(recordFailure));
            }
            return status(vendorId);
        }
    }

    /** Used by admin provisioning where callers explicitly want a synchronous result. */
    public Map<String, Object> seedNewTenant(long vendorId, long outletId, long ownerId) {
        try {
            seeder.seedNewTenant(vendorId, outletId, ownerId);
            return status(vendorId);
        } catch (Exception e) {
            log.error("Sample data seed failed for vendor {} outlet {}: {}", vendorId, outletId, rootMessage(e));
            try {
                seeder.recordFailure(vendorId, outletId, rootMessage(e));
            } catch (Exception recordFailure) {
                log.error("Could not record sample seed failure for vendor {}: {}", vendorId, rootMessage(recordFailure));
            }
            return status(vendorId);
        }
    }

    private void runSeed(long vendorId, long outletId, long ownerId) {
        try {
            int claimed = jdbc.update("UPDATE tenant_sample_seed SET status='RUNNING', last_error=NULL, "
                    + "updated_at=CURRENT_TIMESTAMP WHERE vendor_id=? AND status='QUEUED'", vendorId);
            if (claimed == 0) return;
            seeder.seedNewTenant(vendorId, outletId, ownerId);
        } catch (Throwable e) {
            log.error("Background sample data seed failed for vendor {} outlet {}: {}",
                    vendorId, outletId, rootMessage(e));
            try {
                seeder.recordFailure(vendorId, outletId, rootMessage(e));
            } catch (Exception recordFailure) {
                log.error("Could not record sample seed failure for vendor {}: {}", vendorId, rootMessage(recordFailure));
            }
        }
    }

    /** A process restart may interrupt an in-process seed. Re-queue those rows on readiness. */
    @EventListener(ApplicationReadyEvent.class)
    public void resumePendingSeeds() {
        try {
            List<Map<String, Object>> pending = jdbc.queryForList(
                    "SELECT vendor_id, outlet_id, seeded_by FROM tenant_sample_seed WHERE status IN ('QUEUED', 'RUNNING')");
            for (Map<String, Object> row : pending) {
                long vendorId = ((Number) row.get("vendor_id")).longValue();
                long outletId = ((Number) row.get("outlet_id")).longValue();
                long ownerId = row.get("seeded_by") instanceof Number n ? n.longValue() : 0L;
                jdbc.update("UPDATE tenant_sample_seed SET status='QUEUED', updated_at=CURRENT_TIMESTAMP "
                        + "WHERE vendor_id=? AND status IN ('QUEUED', 'RUNNING')", vendorId);
                seedExecutor.execute(() -> runSeed(vendorId, outletId, ownerId));
            }
        } catch (Exception e) {
            log.warn("Could not resume pending sample seeds: {}", rootMessage(e));
        }
    }

    @PreDestroy
    public void shutdownSeedExecutor() {
        seedExecutor.shutdownNow();
        try {
            seedExecutor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public Map<String, Object> status(long vendorId) {
        Vendor vendor = vendorMapper.findById(vendorId);
        if (vendor == null) throw new BusinessException(40410, "Store not found");

        String mode = normalizeMode(vendor.getInitialDataMode());
        List<Map<String, Object>> seedRows = jdbc.queryForList(
                "SELECT outlet_id, status, dataset_key, dataset_version, source_store_key, seeded_at, seeded_by, "
                        + "stats_json, last_error, updated_at FROM tenant_sample_seed WHERE vendor_id = ?", vendorId);
        Map<String, Object> seed = seedRows.isEmpty() ? null : seedRows.getFirst();
        String seedStatus = seed == null ? null : String.valueOf(seed.get("status")).toUpperCase(Locale.ROOT);
        Long seedOutletId = seed == null || seed.get("outlet_id") == null
                ? vendor.getOutletId() : number(seed.get("outlet_id"));

        String state;
        if ("sample".equals(mode)) {
            state = switch (seedStatus == null ? "" : seedStatus) {
                case "SEEDED" -> "active";
                case "FAILED" -> "failed";
                case "QUEUED" -> "queued";
                case "RUNNING" -> "running";
                default -> "not_seeded";
            };
        } else if ("import".equals(mode)) {
            state = "import_pending";
        } else {
            state = "empty";
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("initialDataMode", mode);
        body.put("state", state);
        body.put("dummyDataRequested", Boolean.TRUE.equals(vendor.getDummyDataRequested()));
        body.put("sampleDataClearedAt", vendor.getSampleDataClearedAt());
        body.put("canReset", "sample".equals(mode) && seed != null
                && !"QUEUED".equals(seedStatus) && !"RUNNING".equals(seedStatus));
        body.put("confirmPhrase", RESET_CONFIRM_PHRASE);
        body.put("outletId", seedOutletId);
        boolean autoRefresh = "sample".equals(mode) && demoRefreshPolicy.appliesTo(vendor.getSubdomain());
        body.put("autoRefresh", autoRefresh);
        body.put("autoRefreshLabel", autoRefresh ? demoRefreshPolicy.label() : null);

        if (seed != null) {
            body.put("datasetKey", seed.get("dataset_key"));
            body.put("datasetVersion", seed.get("dataset_version"));
            body.put("sourceStoreKey", seed.get("source_store_key"));
            body.put("seededAt", localDateTime(seed.get("seeded_at")));
            body.put("seededBy", seed.get("seeded_by"));
            body.put("lastError", seed.get("last_error"));
            body.put("stats", parseStats(seed.get("stats_json")));
        }
        if (seedOutletId != null) {
            Map<String, Object> current = jdbc.queryForMap(
                    "SELECT (SELECT COUNT(*) FROM product WHERE outlet_id = ?) AS products, "
                            + "(SELECT COUNT(*) FROM sale WHERE outlet_id = ?) AS sales, "
                            + "(SELECT COUNT(*) FROM customer WHERE outlet_id = ?) AS customers, "
                            + "(SELECT COUNT(*) FROM supplier WHERE outlet_id = ?) AS suppliers",
                    seedOutletId, seedOutletId, seedOutletId, seedOutletId);
            Map<String, Object> counts = new LinkedHashMap<>();
            counts.put("products", number(current.get("products")));
            counts.put("sales", number(current.get("sales")));
            counts.put("customers", number(current.get("customers")));
            counts.put("suppliers", number(current.get("suppliers")));
            body.put("currentCounts", counts);
        }
        return body;
    }

    /**
     * Rebuild the sample tenant's first outlet from the bundled snapshot.
     * All changes in that outlet (including user-created rows) are discarded.
     */
    public Map<String, Object> resetSample(long vendorId, long actorUserId) {
        Vendor vendor = vendorMapper.findById(vendorId);
        if (vendor == null) throw new BusinessException(40410, "Store not found");
        String mode = normalizeMode(vendor.getInitialDataMode());
        if (!"sample".equals(mode)) {
            throw new BusinessException(40001, "This store was not created with sample data.");
        }
        List<Long> outletIds = jdbc.queryForList(
                "SELECT outlet_id FROM tenant_sample_seed WHERE vendor_id = ?", Long.class, vendorId);
        if (outletIds.isEmpty()) {
            throw new BusinessException(40001, "Sample data was never created for this store and cannot be reset.");
        }
        String seedStatus = jdbc.queryForObject(
                "SELECT status FROM tenant_sample_seed WHERE vendor_id = ?", String.class, vendorId);
        if ("QUEUED".equals(seedStatus) || "RUNNING".equals(seedStatus)) {
            throw new BusinessException(40910, "Sample data is still being prepared. Please wait for it to finish.");
        }
        try {
            seeder.resetToBaseline(vendorId, outletIds.getFirst(), actorUserId);
            return status(vendorId);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Sample reset failed for vendor {}: {}", vendorId, rootMessage(e));
            throw new BusinessException(50001,
                    "Could not restore sample data. The previous store data was kept; check server logs for the blocker.");
        }
    }

    /**
     * Scheduler entry point for a configured shared demo store. The original
     * seed owner is kept as the sales owner so a refresh does not transfer the
     * sample sales to a system account.
     */
    public Map<String, Object> refreshDesignatedDemo(long vendorId) {
        Vendor vendor = vendorMapper.findById(vendorId);
        if (vendor == null || !demoRefreshPolicy.appliesTo(vendor.getSubdomain())) {
            throw new BusinessException(40001, "This store is not a designated auto-refreshing demo.");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT seeded_by FROM tenant_sample_seed WHERE vendor_id = ?", vendorId);
        if (rows.isEmpty()) {
            throw new BusinessException(40001, "Sample data was never created for this store.");
        }
        Object original = rows.getFirst().get("seeded_by");
        long ownerId = original instanceof Number n ? n.longValue() : 0L;
        return resetSample(vendorId, ownerId);
    }

    private Map<String, Object> parseStats(Object statsJson) {
        if (statsJson == null) return null;
        try {
            return objectMapper.readValue(String.valueOf(statsJson),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            log.warn("Could not parse stored sample stats: {}", rootMessage(e));
            return null;
        }
    }

    private static LocalDateTime localDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp ts) return ts.toLocalDateTime();
        if (value instanceof LocalDateTime ldt) return ldt;
        return null;
    }

    private static Long number(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String normalizeMode(String raw) {
        if (raw == null || raw.isBlank()) return "empty";
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
