package com.orithos.modules.ai.replenishment;

import com.orithos.modules.ai.forecast.SkuDemandShadowModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Builds counterfactual replenishment rows after SKU shadow runs. Never writes purchase suggestions.
 */
@Component
public class ReplenishmentDecisionShadowScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReplenishmentDecisionShadowScheduler.class);
    private final ReplenishmentDecisionShadowService shadow;
    private final SkuDemandShadowModel skuModel;
    private final boolean enabled;

    public ReplenishmentDecisionShadowScheduler(ReplenishmentDecisionShadowService shadow,
            SkuDemandShadowModel skuModel,
            @Value("${app.ai.forecast.replenishment-shadow.enabled:true}") boolean enabled) {
        this.shadow = shadow;
        this.skuModel = skuModel;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${app.ai.forecast.replenishment-shadow.cron:0 40 4 * * *}", zone = "Australia/Melbourne")
    public void publishDailyCounterfactual() {
        if (!enabled) return;
        runAll("DAILY_SCHEDULE");
    }

    @Scheduled(initialDelayString = "${app.ai.forecast.replenishment-shadow.startup-delay-ms:120000}",
            fixedDelayString = "${app.ai.forecast.replenishment-shadow.startup-repeat-delay-ms:315360000000}")
    public void catchUpAfterStartup() {
        if (!enabled) return;
        runAll("STARTUP_CATCHUP");
    }

    private void runAll(String trigger) {
        for (Long outletId : skuModel.outletIds()) {
            try {
                var outcomes = shadow.backfillForOutlet(outletId);
                log.info("Replenishment shadow {} outletId={} runs={}", trigger, outletId, outcomes.size());
            } catch (RuntimeException error) {
                log.warn("Replenishment shadow scheduler failed trigger={} outletId={} causeType={}",
                        trigger, outletId, error.getClass().getSimpleName());
            }
        }
    }
}