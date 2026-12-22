package com.orithos.modules.ai.forecast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Publishes the store-sales forecast once per store date. The startup run is a
 * one-off catch-up so a deployment or restart does not leave that day
 * provisional until the next scheduled slot. Both paths are idempotent.
 */
@Component
public class StoreSalesForecastDailyFinalizer {
    private static final Logger log = LoggerFactory.getLogger(StoreSalesForecastDailyFinalizer.class);

    private final StoreSalesForecastFinalizationService finalization;
    private final boolean enabled;

    public StoreSalesForecastDailyFinalizer(StoreSalesForecastFinalizationService finalization,
                                             @Value("${app.ai.forecast.store-sales.daily.enabled:true}") boolean enabled) {
        this.finalization = finalization;
        this.enabled = enabled;
    }

    /**
     * After the previous store day has closed and its sales are available.
     * BusinessTimezoneService still defines "today" and "completeThrough" for
     * every publication; this cron is the Australian pilot-store wall clock.
     */
    @Scheduled(cron = "${app.ai.forecast.store-sales.daily.cron:0 15 4 * * *}", zone = "Australia/Melbourne")
    public void publishDaily() {
        if (!enabled) return;
        run("DAILY_SCHEDULE", "system:daily-schedule");
    }

    /** One-off after boot; the very long fixed delay is intentional. */
    @Scheduled(initialDelayString = "${app.ai.forecast.store-sales.daily.startup-delay-ms:60000}",
            fixedDelayString = "${app.ai.forecast.store-sales.daily.startup-repeat-delay-ms:315360000000}")
    public void catchUpAfterStartup() {
        if (!enabled) return;
        run("STARTUP_CATCHUP", "system:startup-catchup");
    }

    private void run(String trigger, String actor) {
        var results = finalization.finalizeEnabledStores(trigger, actor, false);
        long created = results.stream().flatMap(store -> store.horizons().stream())
                .filter(horizon -> "CREATED".equals(horizon.outcome())).count();
        long failed = results.stream().flatMap(store -> store.horizons().stream())
                .filter(horizon -> "FAILED".equals(horizon.outcome())).count();
        log.info("Store sales daily finalization run trigger={} stores={} created={} failed={}",
                trigger, results.size(), created, failed);
    }
}
