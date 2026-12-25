package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Durable aggregate view of query-agent outcomes. Only the controlled status,
 * capability, reason code and latency are retained — never the question, raw
 * planner payload or answer. It is intentionally best-effort and cannot break
 * an assistant request.
 */
@Service
public class QueryAgentMetricsService {
    private static final Logger log = LoggerFactory.getLogger(QueryAgentMetricsService.class);
    private static final Duration RETENTION = Duration.ofDays(30);
    private static final String PREFIX = "ai:query-agent:stats:";

    private final StringRedisTemplate redis;

    public QueryAgentMetricsService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void record(AiTenantContext tenant, QueryAgentOutcome outcome, long latencyMs) {
        if (tenant == null || outcome == null) return;
        try {
            String key = key(tenant.vendorId(), LocalDate.now(ZoneOffset.UTC));
            increment(key, "requests", 1);
            increment(key, "latencyMsSum", Math.max(0, latencyMs));
            increment(key, "outcome:" + outcome.status().name(), 1);
            if (!outcome.reasonCode().isBlank()) increment(key, "reason:" + outcome.reasonCode(), 1);
            if (!outcome.intent().isBlank()) increment(key, "capability:" + outcome.intent(), 1);
            redis.expire(key, RETENTION);
        } catch (RuntimeException unavailable) {
            // Observability is not allowed to turn a working answer into an error.
            log.warn("Query agent metrics skipped type={}", unavailable.getClass().getSimpleName());
        }
    }

    public QueryAgentMetricsResponse forVendor(long vendorId, int requestedDays) {
        int days = Math.max(1, Math.min(31, requestedDays));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        List<DailyMetric> daily = new ArrayList<>();
        long requests = 0;
        long planned = 0;
        long clarified = 0;
        long unsupported = 0;
        long unavailable = 0;
        long latencySum = 0;
        for (int offset = days - 1; offset >= 0; offset--) {
            LocalDate date = today.minusDays(offset);
            Map<Object, Object> raw;
            try {
                raw = redis.opsForHash().entries(key(vendorId, date));
            } catch (RuntimeException error) {
                log.warn("Query agent metrics read skipped type={}", error.getClass().getSimpleName());
                raw = Map.of();
            }
            long dayRequests = number(raw.get("requests"));
            long dayLatency = number(raw.get("latencyMsSum"));
            Map<String, Long> outcomes = fields(raw, "outcome:");
            Map<String, Long> reasons = fields(raw, "reason:");
            Map<String, Long> capabilities = fields(raw, "capability:");
            requests += dayRequests;
            planned += outcomes.getOrDefault("PLAN", 0L);
            clarified += outcomes.getOrDefault("CLARIFY", 0L);
            unsupported += outcomes.getOrDefault("UNSUPPORTED", 0L);
            unavailable += outcomes.getOrDefault("UNAVAILABLE", 0L);
            latencySum += dayLatency;
            daily.add(new DailyMetric(date.toString(), dayRequests,
                    dayRequests == 0 ? 0 : round((double) dayLatency / dayRequests),
                    outcomes, reasons, capabilities));
        }
        return new QueryAgentMetricsResponse(days, requests, planned, clarified, unsupported,
                unavailable, requests == 0 ? 0 : round((double) latencySum / requests), daily);
    }

    private void increment(String key, String field, long amount) {
        redis.opsForHash().increment(key, field, amount);
    }

    private static Map<String, Long> fields(Map<Object, Object> raw, String prefix) {
        Map<String, Long> out = new LinkedHashMap<>();
        raw.entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getKey().toString().startsWith(prefix))
                .sorted(Map.Entry.comparingByKey((a, b) -> a.toString().compareTo(b.toString())))
                .forEach(entry -> out.put(entry.getKey().toString().substring(prefix.length()),
                        number(entry.getValue())));
        return out;
    }

    private static long number(Object raw) {
        if (raw == null) return 0;
        try {
            return Long.parseLong(raw.toString());
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String key(long vendorId, LocalDate date) {
        return PREFIX + vendorId + ":" + date;
    }

    public record QueryAgentMetricsResponse(
            int days,
            long requests,
            long planned,
            long clarified,
            long unsupported,
            long unavailable,
            double averageLatencyMs,
            List<DailyMetric> daily) {}

    public record DailyMetric(
            String date,
            long requests,
            double averageLatencyMs,
            Map<String, Long> outcomes,
            Map<String, Long> reasons,
            Map<String, Long> capabilities) {}
}
