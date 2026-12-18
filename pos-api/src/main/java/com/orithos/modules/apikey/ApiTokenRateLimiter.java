package com.orithos.modules.apikey;

import com.orithos.common.AustraliaTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;

/** Per-token request limits backed by Redis minute and daily counters. */
@Component
public class ApiTokenRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenRateLimiter.class);

    private final StringRedisTemplate redis;
    private final ApiTokenProperties properties;

    public ApiTokenRateLimiter(StringRedisTemplate redis, ApiTokenProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public Decision check(ApiToken token) {
        int minuteLimit = token.rateLimitPerMinute() != null
                ? token.rateLimitPerMinute() : properties.getRateLimitPerMinute();
        int dailyLimit = token.dailyQuota() != null
                ? token.dailyQuota() : properties.getDailyQuota();
        minuteLimit = Math.max(0, minuteLimit);
        dailyLimit = Math.max(0, dailyLimit);

        try {
            long minuteCount = 0;
            if (minuteLimit > 0) {
                String minuteKey = "api:rl:" + token.vendorId() + ":" + token.id()
                        + ":m:" + (System.currentTimeMillis() / 60_000L);
                minuteCount = increment(minuteKey, Duration.ofMinutes(2));
                if (minuteCount > minuteLimit) {
                    return new Decision(false, "minute", minuteLimit, dailyLimit,
                            Math.max(1, 60 - (System.currentTimeMillis() / 1000L) % 60),
                            Math.max(0, minuteLimit - minuteCount), 0,
                            "API token rate limit exceeded (" + minuteLimit + " requests per minute).");
                }
            }

            long dailyCount = 0;
            if (dailyLimit > 0) {
                String day = AustraliaTime.today().toString();
                String dailyKey = "api:rl:" + token.vendorId() + ":" + token.id() + ":d:" + day;
                dailyCount = increment(dailyKey, Duration.ofDays(2));
                if (dailyCount > dailyLimit) {
                    long retryAfter = secondsUntilNextDay();
                    return new Decision(false, "day", minuteLimit, dailyLimit, retryAfter,
                            Math.max(0, minuteLimit - minuteCount), 0,
                            "API token daily quota exceeded (" + dailyLimit + " requests per day).");
                }
            }

            return new Decision(true, null, minuteLimit, dailyLimit, 0,
                    Math.max(0, minuteLimit - minuteCount), Math.max(0, dailyLimit - dailyCount),
                    null);
        } catch (RuntimeException e) {
            // Availability first: a Redis outage must not take a working store API offline.
            log.warn("API token rate limiter unavailable; allowing request tokenId={} ({})",
                    token.id(), e.getClass().getSimpleName());
            return new Decision(true, null, minuteLimit, dailyLimit, 0, -1, -1, null);
        }
    }

    private long increment(String key, Duration ttl) {
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1L) {
            redis.expire(key, ttl);
        }
        return value == null ? 0 : value;
    }

    private static long secondsUntilNextDay() {
        ZonedDateTime now = ZonedDateTime.now(AustraliaTime.ZONE);
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(AustraliaTime.ZONE);
        return Math.max(1, Duration.between(now, next).getSeconds());
    }

    /**
     * @param limitKind {@code minute} or {@code day} when denied, otherwise null
     * @param retryAfterSeconds seconds until the exhausted window resets
     * @param minuteRemaining remaining requests in the current minute window (-1 when unavailable)
     * @param dailyRemaining remaining requests in the current day window (-1 when unavailable)
     */
    public record Decision(
            boolean allowed,
            String limitKind,
            int minuteLimit,
            int dailyLimit,
            long retryAfterSeconds,
            long minuteRemaining,
            long dailyRemaining,
            String message) {
    }
}
