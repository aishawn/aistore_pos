package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QueryAgentBudgetServiceTest {
    private static final AiTenantContext TENANT = new AiTenantContext(55L, 87L, 1L, "test");

    @Test
    void estimateIncludesPromptAndWorstCaseCompletion() {
        assertEquals(1400, QueryAgentBudgetService.estimateTokens("a".repeat(4000), 400));
        assertEquals(1, QueryAgentBudgetService.estimateTokens(null, -1));
    }

    @Test
    void reservesFiveScopedBucketsAndReturnsTheRedisDecision() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        QueryAgentProperties properties = new QueryAgentProperties();
        QueryAgentBudgetService service = new QueryAgentBudgetService(redis, properties);
        when(redis.execute(any(), anyList(), any(Object[].class))).thenReturn(1L);

        assertEquals(1, service.reserve(TENANT, 1400));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<String>> keys = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(redis).execute(any(), keys.capture(), any(Object[].class));
        assertEquals(6, keys.getValue().size());
        assertTrue(keys.getValue().stream().anyMatch(key ->
                key.startsWith("ai:query-agent:token:vendor:55:")));
        assertTrue(keys.getValue().stream().anyMatch(key ->
                key.startsWith("ai:query-agent:req:outlet:87:")));
        assertTrue(keys.getValue().stream().anyMatch(key ->
                key.startsWith("ai:query-agent:req:user:55:1:")));
        assertTrue(keys.getValue().stream().anyMatch(key ->
                key.startsWith("ai:query-agent:token:user:55:1:")));
    }

    @Test
    void reportsRateAndDailyLimitsSeparately() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        QueryAgentBudgetService service = new QueryAgentBudgetService(redis, new QueryAgentProperties());
        when(redis.execute(any(), anyList(), any(Object[].class))).thenReturn(-1L, -2L);

        assertEquals(-1, service.reserve(TENANT, 1400));
        assertEquals(-2, service.reserve(TENANT, 1400));
    }

    @Test
    void redisFailureOrNullFailsClosed() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        QueryAgentBudgetService service = new QueryAgentBudgetService(redis, new QueryAgentProperties());
        when(redis.execute(any(), anyList(), any(Object[].class)))
                .thenThrow(new IllegalStateException("down"))
                .thenReturn(null);

        assertThrows(IllegalStateException.class, () -> service.reserve(TENANT, 1400));
        assertThrows(IllegalStateException.class, () -> service.reserve(TENANT, 1400));
    }
}
