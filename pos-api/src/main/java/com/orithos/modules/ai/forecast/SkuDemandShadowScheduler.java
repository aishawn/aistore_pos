package com.orithos.modules.ai.forecast;

import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/** Runs the read-only SKU v2 shadow once each store day; never touches replenishment. */
@Component
public class SkuDemandShadowScheduler {
    private static final Logger log = LoggerFactory.getLogger(SkuDemandShadowScheduler.class);
    private final SkuDemandShadowService shadow;
    private final SkuDemandShadowModel model;
    private final JdbcTemplate jdbc;
    private final boolean enabled;

    public SkuDemandShadowScheduler(SkuDemandShadowService shadow, SkuDemandShadowModel model,
                                    JdbcTemplate jdbc,
                                    @Value("${app.ai.forecast.sku-shadow.enabled:true}") boolean enabled) {
        this.shadow = shadow;
        this.model = model;
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${app.ai.forecast.sku-shadow.cron:0 35 4 * * *}", zone = "Australia/Melbourne")
    public void publishDailyShadow() {
        if (!enabled) return;
        runAll("DAILY_SCHEDULE");
    }

    /** One-off catch-up after boot, idempotent through the run unique key. */
    @Scheduled(initialDelayString = "${app.ai.forecast.sku-shadow.startup-delay-ms:90000}",
            fixedDelayString = "${app.ai.forecast.sku-shadow.startup-repeat-delay-ms:315360000000}")
    public void catchUpAfterStartup() {
        if (!enabled) return;
        runAll("STARTUP_CATCHUP");
    }

    private void runAll(String trigger) {
        for (Long outletId : model.outletIds()) {
            try {
                List<StoreRow> store = jdbc.query("""
                        SELECT id, vendor_id FROM outlet WHERE id = ? AND deleted_at IS NULL
                        """, (rs, n) -> new StoreRow(rs.getLong("id"), rs.getLong("vendor_id")), outletId);
                if (store.isEmpty()) continue;
                StoreRow row = store.getFirst();
                TenantContext tenant = new TenantContext(row.vendorId(), 0L, row.outletId(),
                        List.of(row.outletId()), java.util.Set.of());
                var results = shadow.runSupportedHorizons(tenant);
                log.info("SKU shadow {} outletId={} results={}", trigger, outletId,
                        results.stream().map(r -> r.horizonDays() + ":" + r.status()).toList());
            } catch (RuntimeException error) {
                log.warn("SKU shadow scheduler failed trigger={} outletId={} causeType={}",
                        trigger, outletId, error.getClass().getSimpleName());
            }
        }
    }

    private record StoreRow(long outletId, long vendorId) { }
}
