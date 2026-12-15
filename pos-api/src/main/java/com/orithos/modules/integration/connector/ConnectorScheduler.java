package com.orithos.modules.integration.connector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Queues due sources and recovers runner leases; it never scrapes in-process. */
@Component
public class ConnectorScheduler {
    private static final Logger log = LoggerFactory.getLogger(ConnectorScheduler.class);

    private final ConnectorService service;
    private final ConnectorTenantExecutor tenants;
    private final boolean enabled;

    public ConnectorScheduler(ConnectorService service, ConnectorTenantExecutor tenants,
                              @Value("${CONNECTOR_SCHEDULER_ENABLED:true}") boolean enabled) {
        this.service = service;
        this.tenants = tenants;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${CONNECTOR_SCHEDULER_DELAY_MS:30000}",
            initialDelayString = "${CONNECTOR_SCHEDULER_INITIAL_DELAY_MS:15000}")
    public void enqueueDueSources() {
        if (!enabled) return;
        try {
            tenants.forEachVendor(vendorId -> {
                try {
                    service.enqueueScheduledForVendor(vendorId);
                } catch (RuntimeException error) {
                    log.warn("Connector schedule failed vendorId={} exceptionType={}",
                            vendorId, error.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException error) {
            log.warn("Connector schedule iteration failed exceptionType={}", error.getClass().getSimpleName());
        }
    }
}
