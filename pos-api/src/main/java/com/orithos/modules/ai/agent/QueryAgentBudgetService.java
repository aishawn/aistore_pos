package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Application-owned budget for OpenRouter query planning. It is deliberately
 * separate from the DashScope AI-gateway quota: planning no longer spends that
 * quota, so it needs its own bounded allowance to avoid an unbounded external
 * bill or request storm.
 *
 * <p>Token reservations use each vendor/outlet/user UTC-day bucket and a
 * per-minute request bucket. The reservation includes the maximum completion
 * size, so unused completion budget is conservative rather than overspent.</p>
 */
@Service
public class QueryAgentBudgetService {
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local requestLimit = tonumber(ARGV[1])
            local tokenLimit = tonumber(ARGV[2])
            local tokens = tonumber(ARGV[3])
            for i = 1, 3 do
              if tonumber(redis.call('GET', KEYS[i]) or '0') + 1 > requestLimit then return -1 end
            end
            for i = 4, 6 do
              if tonumber(redis.call('GET', KEYS[i]) or '0') + tokens > tokenLimit then return -2 end
            end
            for i = 1, 3 do
              redis.call('INCRBY', KEYS[i], 1)
              redis.call('EXPIRE', KEYS[i], tonumber(ARGV[4]))
            end
            for i = 4, 6 do
              redis.call('INCRBY', KEYS[i], tokens)
              redis.call('EXPIRE', KEYS[i], tonumber(ARGV[5]))
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final QueryAgentProperties properties;

    public QueryAgentBudgetService(StringRedisTemplate redis, QueryAgentProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /**
     * @return 1 allowed, -1 per-minute request limit, -2 daily token limit
     * @throws IllegalStateException when the shared budget store is unavailable
     */
    public int reserve(AiTenantContext tenant, int estimatedTokens) {
        Instant now = Instant.now();
        String minute = now.truncatedTo(ChronoUnit.MINUTES).toString();
        String day = now.atZone(ZoneOffset.UTC).toLocalDate().toString();
        List<String> keys = List.of(
                key("req", "vendor", tenant.vendorId(), minute),
                key("req", "outlet", tenant.outletId(), minute),
                key("req", "user", tenant.vendorId(), tenant.userId(), minute),
                key("token", "vendor", tenant.vendorId(), day),
                key("token", "outlet", tenant.outletId(), day),
                key("token", "user", tenant.vendorId(), tenant.userId(), day));
        Long allowed = redis.execute(RESERVE, keys,
                Integer.toString(properties.getRequestsPerMinute()),
                Integer.toString(properties.getTokensPerDay()),
                Integer.toString(Math.max(1, estimatedTokens)), "120", "172800");
        if (allowed == null) throw new IllegalStateException("query budget store returned null");
        return allowed.intValue();
    }

    static int estimateTokens(String input, int maxCompletionTokens) {
        int prompt = input == null ? 0 : (input.length() + 3) / 4;
        return Math.max(1, prompt + Math.max(0, maxCompletionTokens));
    }

    private static String key(String kind, String scope, long id, String bucket) {
        return "ai:query-agent:" + kind + ":" + scope + ":" + id + ":" + bucket;
    }

    private static String key(String kind, String scope, long vendorId, long id, String bucket) {
        return "ai:query-agent:" + kind + ":" + scope + ":" + vendorId + ":" + id + ":" + bucket;
    }
}
