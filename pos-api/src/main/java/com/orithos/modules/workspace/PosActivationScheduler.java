package com.orithos.modules.workspace;

import com.orithos.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Executes scheduled cutovers due now. The actual switch still goes through
 * PosActivationService.execute and therefore the same single transaction and
 * validation as a manual activation. A blocked attempt becomes FAILED with a
 * reason; it is never retried automatically on stale data.
 */
@Component
public class PosActivationScheduler {
    private static final Logger log = LoggerFactory.getLogger(PosActivationScheduler.class);
    private final PosActivationService service;
    private final boolean enabled;

    public PosActivationScheduler(PosActivationService service,
                                  @Value("${POS_ACTIVATION_SCHEDULER_ENABLED:true}") boolean enabled) {
        this.service = service;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${POS_ACTIVATION_SCHEDULER_DELAY_MS:30000}",
            initialDelayString = "${POS_ACTIVATION_SCHEDULER_INITIAL_DELAY_MS:20000}")
    public void runDueActivations() {
        if (enabled) executeDue(Instant.now());
    }

    /** Visible for tests and for explicit local verification without sleeping. */
    public Result executeDue(Instant now) {
        List<PosActivationService.DueActivation> due = service.dueScheduled(now, 20);
        int live = 0;
        int failed = 0;
        for (PosActivationService.DueActivation activation : due) {
            try {
                service.execute(activation.id(), activation.vendorId(), activation.outletId(), activation.createdBy());
                live++;
            } catch (BusinessException error) {
                failed++;
                service.markScheduledFailed(activation.id(), "ACTIVATION_BLOCKED", error.getMessage());
                log.warn("Scheduled activation blocked activationId={} outletId={} message={}",
                        activation.id(), activation.outletId(), error.getMessage());
            } catch (RuntimeException error) {
                failed++;
                service.markScheduledFailed(activation.id(), "ACTIVATION_FAILED",
                        "Activation failed while checking or applying the final snapshot. The store was not switched; review the store data and create a new preview.");
                log.error("Scheduled activation failed activationId={} outletId={} exceptionType={}",
                        activation.id(), activation.outletId(), error.getClass().getSimpleName());
            }
        }
        return new Result(due.size(), live, failed);
    }

    public record Result(int due, int live, int failed) {}
}
