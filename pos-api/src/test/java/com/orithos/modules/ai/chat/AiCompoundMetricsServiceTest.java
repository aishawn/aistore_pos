package com.orithos.modules.ai.chat;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiCompoundMetricsServiceTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void unauthenticatedRequestFailsBeforeReadingChatRows() {
        AiChatHistoryMapper mapper = mock(AiChatHistoryMapper.class);

        BusinessException error = assertThrows(BusinessException.class,
                () -> new AiCompoundMetricsService(mapper).get(24));

        assertEquals(40100, error.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void nonAdminRequestFailsBeforeReadingChatRows() {
        AiChatHistoryMapper mapper = mock(AiChatHistoryMapper.class);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(8L, "cashier", false, 3L, 42L), null, Set.of()));

        BusinessException error = assertThrows(BusinessException.class,
                () -> new AiCompoundMetricsService(mapper).get(24));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void adminMetricsAreVendorScopedAndDeriveClampedRates() {
        AiChatHistoryMapper mapper = mock(AiChatHistoryMapper.class);
        AiCompoundMetricsRow row = new AiCompoundMetricsRow();
        row.setAssistantTurns(10);
        row.setCompoundTurns(4);
        row.setDecomposedParts(9);
        row.setAnsweredParts(7);
        row.setRenderedParts(5);
        when(mapper.summarizeCompound(eq(42L), any())).thenReturn(row);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(7L, "admin", true, 3L, 42L), null, Set.of()));

        AiCompoundMetricsResponse metrics = new AiCompoundMetricsService(mapper).get(24);

        assertEquals(24, metrics.hours());
        assertEquals(metrics.generatedAt().minusHours(24), metrics.since());
        assertEquals(10, metrics.assistantTurns());
        assertEquals(4, metrics.compoundTurns());
        assertEquals(40.0, metrics.compoundTurnSharePercent());
        assertEquals(77.78, metrics.partAnswerRatePercent());
        assertEquals(55.56, metrics.partRenderRatePercent());
        verify(mapper, times(1)).summarizeCompound(eq(42L), any());
    }

    @Test
    void forVendorClampsWindowAndZeroDenominatorsStayZero() {
        AiChatHistoryMapper mapper = mock(AiChatHistoryMapper.class);
        when(mapper.summarizeCompound(eq(42L), any())).thenReturn(null);
        AiCompoundMetricsService service = new AiCompoundMetricsService(mapper);

        AiCompoundMetricsResponse lower = service.forVendor(42L, 0);
        AiCompoundMetricsResponse upper = service.forVendor(42L, 999);

        assertEquals(1, lower.hours());
        assertEquals(168, upper.hours());
        assertEquals(0.0, lower.compoundTurnSharePercent());
        assertEquals(0.0, lower.partAnswerRatePercent());
        assertEquals(0.0, lower.partRenderRatePercent());
        verify(mapper, times(2)).summarizeCompound(eq(42L), any());
    }
}
