package com.orithos.modules.apikey;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApiTokenRateLimiterTest {

    @Test
    @SuppressWarnings("unchecked")
    void allowedRequestReportsRemainingWindow() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L);
        ApiTokenRateLimiter limiter = new ApiTokenRateLimiter(redis, new ApiTokenProperties());

        ApiTokenRateLimiter.Decision decision = limiter.check(token(2, 10));

        assertTrue(decision.allowed());
        assertEquals(1, decision.minuteRemaining());
        assertEquals(9, decision.dailyRemaining());
    }

    @Test
    @SuppressWarnings("unchecked")
    void minuteLimitDeniesAndReturnsRetryAfter() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(2L);
        ApiTokenRateLimiter limiter = new ApiTokenRateLimiter(redis, new ApiTokenProperties());

        ApiTokenRateLimiter.Decision decision = limiter.check(token(1, 10));

        assertFalse(decision.allowed());
        assertEquals("minute", decision.limitKind());
        assertTrue(decision.retryAfterSeconds() >= 1 && decision.retryAfterSeconds() <= 60);
        assertTrue(decision.message().contains("requests per minute"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void dailyQuotaDeniesAfterMinuteWindowPasses() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L, 11L);
        ApiTokenRateLimiter limiter = new ApiTokenRateLimiter(redis, new ApiTokenProperties());

        ApiTokenRateLimiter.Decision decision = limiter.check(token(100, 10));

        assertFalse(decision.allowed());
        assertEquals("day", decision.limitKind());
        assertEquals(0, decision.dailyRemaining());
        assertTrue(decision.retryAfterSeconds() >= 1);
        assertTrue(decision.message().contains("daily quota"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureFailsOpenForAvailability() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenThrow(new RuntimeException("redis down"));
        ApiTokenRateLimiter limiter = new ApiTokenRateLimiter(redis, new ApiTokenProperties());

        ApiTokenRateLimiter.Decision decision = limiter.check(token(2, 10));

        assertTrue(decision.allowed());
        assertEquals(-1, decision.minuteRemaining());
        assertEquals(-1, decision.dailyRemaining());
    }

    private static ApiToken token(Integer minuteLimit, Integer dailyLimit) {
        return new ApiToken(1L, 5L, 7L, 9L, "owner", "Integration", "prefix",
                Set.of("catalog:read"), null, null, null, LocalDateTime.now(), minuteLimit, dailyLimit);
    }
}
