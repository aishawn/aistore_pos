package com.orithos.modules.workspace;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PosActivationSchedulerTest {
    private final PosActivationService service = mock(PosActivationService.class);
    private final PosActivationScheduler scheduler = new PosActivationScheduler(service, true);
    private final Instant now = Instant.parse("2026-10-01T10:00:00Z");
    private final PosActivationService.DueActivation due =
            new PosActivationService.DueActivation(3L, 7L, 9L, 1L);

    @Test
    void dueActivationRunsThroughTheSameExecutePath() {
        when(service.dueScheduled(now, 20)).thenReturn(List.of(due));
        when(service.execute(3L, 7L, 9L, 1L)).thenReturn(Map.of("status", "LIVE"));

        var result = scheduler.executeDue(now);

        assertEquals(1, result.due());
        assertEquals(1, result.live());
        assertEquals(0, result.failed());
        verify(service, never()).markScheduledFailed(anyLong(), any(), any());
    }

    @Test
    void blockedDueActivationBecomesFailedWithItsReasonAndIsNotRetriedHere() {
        when(service.dueScheduled(now, 20)).thenReturn(List.of(due));
        when(service.execute(3L, 7L, 9L, 1L)).thenThrow(new BusinessException(40900, "Stock has been refreshed."));

        var result = scheduler.executeDue(now);

        assertEquals(1, result.failed());
        verify(service).markScheduledFailed(3L, "ACTIVATION_BLOCKED", "Stock has been refreshed.");
    }

    @Test
    void unexpectedRuntimeFailureDoesNotLeakInternalDetailsIntoFailureReason() {
        when(service.dueScheduled(now, 20)).thenReturn(List.of(due));
        doThrow(new IllegalStateException("secret sql details"))
                .when(service).execute(eq(3L), eq(7L), eq(9L), eq(1L));

        var result = scheduler.executeDue(now);

        assertEquals(1, result.failed());
        verify(service).markScheduledFailed(eq(3L), eq("ACTIVATION_FAILED"),
                eq("Activation failed while checking or applying the final snapshot. The store was not switched; review the store data and create a new preview."));
    }

    @Test
    void disabledSchedulerDoesNotClaimOrExecute() {
        PosActivationScheduler disabled = new PosActivationScheduler(service, false);
        disabled.runDueActivations();
        verify(service, never()).dueScheduled(any(), anyInt());
    }
}
