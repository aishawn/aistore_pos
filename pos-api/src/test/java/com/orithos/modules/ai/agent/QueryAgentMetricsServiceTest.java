package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QueryAgentMetricsServiceTest {
    private static final AiTenantContext TENANT = new AiTenantContext(55L, 87L, 1L, "test");

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void recordsOnlyControlledStatusReasonCapabilityAndLatency() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        ListOperations list = mock(ListOperations.class);
        doReturn(hash).when(redis).opsForHash();
        doReturn(list).when(redis).opsForList();
        QueryAgentMetricsService service = new QueryAgentMetricsService(redis);
        String key = "ai:query-agent:stats:55:" + LocalDate.now(ZoneOffset.UTC);
        String latencyKey = "ai:query-agent:latency:55:" + LocalDate.now(ZoneOffset.UTC);

        service.record(TENANT, QueryAgentOutcome.unsupported("no", "CAPABILITY_NOT_REGISTERED"), 123);

        verify(hash).increment(key, "requests", 1L);
        verify(hash).increment(key, "latencyMsSum", 123L);
        verify(hash).increment(key, "outcome:UNSUPPORTED", 1L);
        verify(hash).increment(key, "reason:CAPABILITY_NOT_REGISTERED", 1L);
        verify(redis).expire(key, Duration.ofDays(30));
        verify(list).leftPush(latencyKey, "123");
        verify(list).trim(latencyKey, 0, 4999);
        verify(redis).expire(latencyKey, Duration.ofDays(30));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void metricsFailureNeverBreaksTheAssistantOutcome() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        doReturn(hash).when(redis).opsForHash();
        when(hash.increment(any(), any(), anyLong())).thenThrow(new IllegalStateException("redis down"));

        assertDoesNotThrow(() -> new QueryAgentMetricsService(redis)
                .record(TENANT, QueryAgentOutcome.notApplicable(), 1));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aggregatesDailyOutcomesReasonsAndTentativeCapabilitiesForOneVendor() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        ListOperations list = mock(ListOperations.class);
        doReturn(hash).when(redis).opsForHash();
        doReturn(list).when(redis).opsForList();
        String key = "ai:query-agent:stats:55:" + LocalDate.now(ZoneOffset.UTC);
        String latencyKey = "ai:query-agent:latency:55:" + LocalDate.now(ZoneOffset.UTC);
        Map<Object, Object> stored = new LinkedHashMap<>();
        stored.put("requests", "2");
        stored.put("latencyMsSum", "300");
        stored.put("outcome:PLAN", "1");
        stored.put("outcome:CLARIFY", "1");
        stored.put("reason:time", "1");
        stored.put("capability:report_sales", "2");
        stored.put("plannerCalls", "2");
        stored.put("plannerLatencyMsSum", "500");
        stored.put("promptTokens", "1000");
        stored.put("completionTokens", "80");
        stored.put("plannerCostNanousd", "312000");
        stored.put("costedPlannerCalls", "1");
        when(hash.entries(key)).thenReturn(stored);
        when(list.range(latencyKey, 0, -1)).thenReturn(List.of("100", "200", "300", "400", "500"));

        var response = new QueryAgentMetricsService(redis).forVendor(55L, 1);

        assertEquals(1, response.days());
        assertEquals(2, response.requests());
        assertEquals(1, response.planned());
        assertEquals(1, response.clarified());
        assertEquals(150.0, response.averageLatencyMs());
        assertEquals(300, response.p50LatencyMs());
        assertEquals(500, response.p95LatencyMs());
        assertEquals(500, response.p99LatencyMs());
        assertEquals(2, response.plannerCalls());
        assertEquals(1000, response.promptTokens());
        assertEquals(80, response.completionTokens());
        assertEquals(250.0, response.averagePlannerLatencyMs());
        assertEquals(0, new BigDecimal("0.000312").compareTo(response.providerReportedCostUsd()));
        assertEquals(1, response.costedPlannerCalls());
        assertEquals(0, new BigDecimal("0.000312").compareTo(
                response.daily().getFirst().providerReportedCostUsd()));
        assertEquals(1, response.daily().getFirst().costedPlannerCalls());
        assertEquals(Map.of("PLAN", 1L, "CLARIFY", 1L), response.daily().getFirst().outcomes());
        assertEquals(2L, response.daily().getFirst().capabilities().get("report_sales"));
        assertEquals(1L, response.daily().getFirst().reasons().get("time"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void recordsActualProviderTokenUsageSeparatelyFromOutcomeCounters() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        doReturn(hash).when(redis).opsForHash();
        String key = "ai:query-agent:stats:55:" + LocalDate.now(ZoneOffset.UTC);

        new QueryAgentMetricsService(redis).recordPlannerUsage(TENANT, 1742, 40, 482);

        verify(hash).increment(key, "plannerCalls", 1L);
        verify(hash).increment(key, "plannerLatencyMsSum", 482L);
        verify(hash).increment(key, "promptTokens", 1742L);
        verify(hash).increment(key, "completionTokens", 40L);
        verify(hash, never()).increment(eq(key), eq("plannerCostNanousd"), anyLong());
        verify(hash, never()).increment(eq(key), eq("costedPlannerCalls"), anyLong());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void recordsProviderReportedGenerationCostInExactNanodollars() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        doReturn(hash).when(redis).opsForHash();
        String key = "ai:query-agent:stats:55:" + LocalDate.now(ZoneOffset.UTC);

        new QueryAgentMetricsService(redis).recordPlannerUsage(
                TENANT, 1742, 40, 482, new BigDecimal("0.000123456"));

        verify(hash).increment(key, "plannerCostNanousd", 123456L);
        verify(hash).increment(key, "costedPlannerCalls", 1L);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void negativeMalformedCostDoesNotBecomeARefundOrFabricatedZero() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations hash = mock(HashOperations.class);
        doReturn(hash).when(redis).opsForHash();
        String key = "ai:query-agent:stats:55:" + LocalDate.now(ZoneOffset.UTC);

        new QueryAgentMetricsService(redis).recordPlannerUsage(
                TENANT, 1742, 40, 482, new BigDecimal("-0.01"));

        verify(hash, never()).increment(eq(key), eq("plannerCostNanousd"), anyLong());
        verify(hash, never()).increment(eq(key), eq("costedPlannerCalls"), anyLong());
    }

    @Test
    void costStaysNullWhenNoProviderChargeWasRecorded() {
        assertEquals(null, QueryAgentMetricsService.providerReportedCostUsd(0, 0));
        assertEquals(0, new BigDecimal("0.000000312").compareTo(
                QueryAgentMetricsService.providerReportedCostUsd(312, 1)));
    }

    @Test
    void nearestRankPercentilesHandleSmallSamples() {
        assertEquals(2, QueryAgentMetricsService.percentile(List.of(1, 2, 3), 0.50));
        assertEquals(3, QueryAgentMetricsService.percentile(List.of(1, 2, 3), 0.95));
        assertEquals(null, QueryAgentMetricsService.percentile(List.of(), 0.95));
    }
}
