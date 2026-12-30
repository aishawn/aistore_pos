package com.orithos.modules.ai.sommelier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Keeps the sommelier catalogue warm for active outlets shortly after startup
 * and then periodically, so the first recommendation question after a deploy
 * does not have to wait for the full-outlet catalogue read. Each run only
 * touches the service cache: a fresh snapshot is returned without any work, a
 * stale snapshot triggers the single-flight background refresh, and only an
 * absent snapshot performs the read on the scheduler thread.
 */
@Component
public class SommelierCatalogWarmupScheduler {
    private static final Logger log = LoggerFactory.getLogger(SommelierCatalogWarmupScheduler.class);

    private final JdbcTemplate jdbc;
    private final SommelierCatalogService catalog;
    private final boolean enabled;

    public SommelierCatalogWarmupScheduler(JdbcTemplate jdbc, SommelierCatalogService catalog,
                                           @Value("${app.ai.sommelier.warmup.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.enabled = enabled;
    }

    @Scheduled(initialDelayString = "${app.ai.sommelier.warmup.initial-delay-ms:20000}",
            fixedDelayString = "${app.ai.sommelier.warmup.refresh-ms:60000}")
    public void warmActiveOutlets() {
        if (!enabled) return;
        List<Long> outletIds;
        try {
            outletIds = jdbc.queryForList("""
                    SELECT o.id FROM outlet o
                    WHERE o.deleted_at IS NULL AND o.vendor_id IS NOT NULL
                    ORDER BY o.id
                    """, Long.class);
        } catch (RuntimeException failure) {
            log.warn("Sommelier catalogue warmup skipped: outlet lookup failed exceptionType={}",
                    failure.getClass().getSimpleName());
            return;
        }
        for (Long outletId : outletIds) {
            if (outletId == null || outletId <= 0) continue;
            try {
                catalog.listWines(outletId);
            } catch (RuntimeException failure) {
                log.warn("Sommelier catalogue warmup failed outletId={} exceptionType={}",
                        outletId, failure.getClass().getSimpleName());
            }
        }
    }
}
