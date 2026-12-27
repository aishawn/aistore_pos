package com.orithos.modules.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.ai.dto.AssistantResponse;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssistantTurnIdempotencyServiceTest {

    private final Map<String, String> values = new HashMap<>();
    private final Map<String, Duration> ttls = new HashMap<>();
    private StringRedisTemplate redis;
    private ValueOperations<String, String> ops;
    private AssistantTurnIdempotencyService service;
    private TenantContext tenant;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if (values.containsKey(key)) {
                return false;
            }
            values.put(key, invocation.getArgument(1));
            ttls.put(key, invocation.getArgument(2));
            return true;
        });
        doAnswer(invocation -> {
            String key = invocation.getArgument(0);
            values.put(key, invocation.getArgument(1));
            ttls.put(key, invocation.getArgument(2));
            return null;
        }).when(ops).set(anyString(), anyString(), any(Duration.class));
        when(redis.delete(anyString())).thenAnswer(invocation -> values.remove(invocation.getArgument(0)) != null);
        tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        service = new AssistantTurnIdempotencyService(redis, new ObjectMapper());
    }

    @Test
    void reusingATurnIdReturnsTheOriginalAnswerWithoutClaimingAgain() {
        AssistantRequest request = request("turn-12345678", "What were today's sales?");

        AssistantTurnIdempotencyService.Claim first = service.claim(tenant, 87L, request);
        AssistantResponse answer = answer("Today's sales are $100.");
        service.complete(first, answer);
        AssistantTurnIdempotencyService.Claim retry = service.claim(tenant, 87L, request);

        assertFalse(first.replay());
        assertTrue(retry.replay());
        assertNotNull(retry.response());
        assertEquals("Today's sales are $100.", retry.response().answer());
        assertEquals(1, values.size());
        assertEquals(Duration.ofHours(24), ttls.get(first.storageKey()));
    }

    @Test
    void reusingATurnIdForADifferentQuestionIsRejected() {
        AssistantTurnIdempotencyService.Claim first = service.claim(tenant, 87L,
                request("turn-12345678", "What were today's sales?"));
        service.complete(first, answer("$100"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.claim(tenant, 87L, request("turn-12345678", "What is my stock?")));

        assertEquals(40910, error.getCode());
        assertFalse(error.getMessage().contains("What is my stock?"));
    }

    @Test
    void anInFlightTurnIsNotExecutedTwiceAndCanBeRetriedAfterRelease() {
        AssistantRequest request = request("turn-12345678", "What were today's sales?");
        AssistantTurnIdempotencyService.Claim first = service.claim(tenant, 87L, request);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.claim(tenant, 87L, request));
        assertEquals(40911, error.getCode());

        service.release(first);
        AssistantTurnIdempotencyService.Claim retry = service.claim(tenant, 87L, request);
        assertFalse(retry.replay());
    }

    @Test
    void turnIdentifiersAreScopedByVendorUserAndOutlet() {
        AssistantRequest request = request("turn-12345678", "What were today's sales?");
        AssistantTurnIdempotencyService.Claim first = service.claim(tenant, 87L, request);
        service.complete(first, answer("$100"));

        TenantContext otherUser = new TenantContext(55L, 8L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        TenantContext otherVendor = new TenantContext(56L, 7L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        AssistantTurnIdempotencyService.Claim sameIdOtherUser = service.claim(otherUser, 87L, request);
        AssistantTurnIdempotencyService.Claim sameIdOtherVendor = service.claim(otherVendor, 87L, request);
        AssistantTurnIdempotencyService.Claim sameIdOtherOutlet = service.claim(tenant, 88L, request);

        assertFalse(sameIdOtherUser.replay());
        assertFalse(sameIdOtherVendor.replay());
        assertFalse(sameIdOtherOutlet.replay());
        assertNotEquals(first.storageKey(), sameIdOtherOutlet.storageKey());
    }

    @Test
    void legacyClientsUseAShortLivedFingerprintInsteadOfATurnId() {
        AssistantRequest request = request(null, "What were today's sales?");
        AssistantTurnIdempotencyService.Claim first = service.claim(tenant, 87L, request);
        service.complete(first, answer("$100"));

        AssistantTurnIdempotencyService.Claim retry = service.claim(tenant, 87L, request);
        AssistantTurnIdempotencyService.Claim differentQuestion = service.claim(tenant, 87L,
                request(null, "What is my stock?"));

        assertTrue(retry.replay());
        assertFalse(differentQuestion.replay());
        assertEquals(Duration.ofMinutes(2), ttls.get(first.storageKey()));
    }

    @Test
    void redisFailureDuringClaimFailsClosed() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new IllegalStateException("redis down"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.claim(tenant, 87L, request("turn-12345678", "What were today's sales?")));

        assertEquals(50309, error.getCode());
    }

    private AssistantRequest request(String turnId, String question) {
        return new AssistantRequest(question, "thread-1", null, "auto", "standard", null, turnId);
    }

    private AssistantResponse answer(String text) {
        return new AssistantResponse("thread-1", "sales_summary", "Sales", text, Map.of(), null, null, null,
                List.of(), List.of(), "fast_path", "fast_path", false, "2026-12-27", "ledger", "outlet:87",
                null, null, "Australia/Melbourne", "available", List.of(), 501L, null);
    }
}
