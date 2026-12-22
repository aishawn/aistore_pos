package com.orithos.modules.integration.shopfrontai;

import com.orithos.modules.integration.connector.ConnectorTenantExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the reused Shopfront crawler for per-tenant AI-only connections. */
@Component
public class ShopfrontAiScheduler {
    private static final Logger log = LoggerFactory.getLogger(ShopfrontAiScheduler.class);
    private final ShopfrontAiSyncService sync;
    private final ConnectorTenantExecutor tenants;
    private final boolean enabled;

    public ShopfrontAiScheduler(ShopfrontAiSyncService sync, ConnectorTenantExecutor tenants,
                                @Value("${SHOPFRONT_AI_SCHEDULER_ENABLED:true}") boolean enabled) {
        this.sync = sync;
        this.tenants = tenants;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${SHOPFRONT_AI_SCHEDULER_DELAY_MS:30000}",
            initialDelayString = "${SHOPFRONT_AI_SCHEDULER_INITIAL_DELAY_MS:20000}")
    public void tick() {
        if (!enabled) return;
        try {
            tenants.forEachVendor(vendorId -> {
                try {
                    sync.tickForVendor(vendorId);
                } catch (RuntimeException error) {
                    log.warn("Shopfront AI scheduler failed vendorId={} exceptionType={}",
                            vendorId, error.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException error) {
            log.warn("Shopfront AI scheduler iteration failed exceptionType={}",
                    error.getClass().getSimpleName());
        }
    }
}
