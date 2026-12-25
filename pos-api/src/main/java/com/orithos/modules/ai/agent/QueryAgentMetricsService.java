package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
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
    private static final String LATENCY_PREFIX = "ai:query-agent:latency:";
    private static final long MAX_LATENCY_SAMPLES = 5000;
    private static final int NANOUS_DIGITS = 9;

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
            String latencyKey = latencyKey(tenant.vendorId(), LocalDate.now(ZoneOffset.UTC));
            redis.opsForList().leftPush(latencyKey, Long.toString(Math.max(0, latencyMs)));
            redis.opsForList().trim(latencyKey, 0, MAX_LATENCY_SAMPLES - 1);
            redis.expire(latencyKey, RETENTION);
        } catch (RuntimeException unavailable) {
            // Observability is not allowed to turn a working answer into an error.
            log.warn("Query agent metrics skipped type={}", unavailable.getClass().getSimpleName());
        }
    }

    /**
     * Actual provider-reported usage, when available. Kept under a separate
     * method so a malformed/missing usage object cannot affect the planner
     * decision or the outcome counters.
     */
    public void recordPlannerUsage(AiTenantContext tenant, int promptTokens, int completionTokens,
                                   long latencyMs) {
        recordPlannerUsage(tenant, promptTokens, completionTokens, latencyMs, null);
    }

    /**
     * Records the successful provider call plus the exact generation charge
     * reported by OpenRouter, when present. Costs are stored as integer
     * nanodollars so Redis counters stay exact; an unreported cost stays
     * unknown rather than becoming zero.
     */
    public void recordPlannerUsage(AiTenantContext tenant, int promptTokens, int completionTokens,
                                   long latencyMs, BigDecimal providerReportedCostUsd) {
        if (tenant == null) return;
        try {
            String key = key(tenant.vendorId(), LocalDate.now(ZoneOffset.UTC));
            increment(key, "plannerCalls", 1);
            increment(key, "plannerLatencyMsSum", Math.max(0, latencyMs));
            if (promptTokens >= 0) increment(key, "promptTokens", promptTokens);
            if (completionTokens >= 0) increment(key, "completionTokens", completionTokens);
            Long costNanousd = nanousd(providerReportedCostUsd);
            if (costNanousd != null) {
                increment(key, "plannerCostNanousd", costNanousd);
                increment(key, "costedPlannerCalls", 1);
            }
            redis.expire(key, RETENTION);
        } catch (RuntimeException unavailable) {
            log.warn("Query agent planner usage metrics skipped type={}", unavailable.getClass().getSimpleName());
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
        long plannerCalls = 0;
        long plannerLatencySum = 0;
        long promptTokens = 0;
        long completionTokens = 0;
        long plannerCostNanousd = 0;
        long costedPlannerCalls = 0;
        List<Integer> allLatencies = new ArrayList<>();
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
            long dayPlannerCalls = number(raw.get("plannerCalls"));
            long dayPlannerLatency = number(raw.get("plannerLatencyMsSum"));
            long dayPromptTokens = number(raw.get("promptTokens"));
            long dayCompletionTokens = number(raw.get("completionTokens"));
            long dayPlannerCostNanousd = number(raw.get("plannerCostNanousd"));
            long dayCostedPlannerCalls = number(raw.get("costedPlannerCalls"));
            List<Integer> dayLatencies = latencies(vendorId, date);
            requests += dayRequests;
            planned += outcomes.getOrDefault("PLAN", 0L);
            clarified += outcomes.getOrDefault("CLARIFY", 0L);
            unsupported += outcomes.getOrDefault("UNSUPPORTED", 0L);
            unavailable += outcomes.getOrDefault("UNAVAILABLE", 0L);
            latencySum += dayLatency;
            plannerCalls += dayPlannerCalls;
            plannerLatencySum += dayPlannerLatency;
            promptTokens += dayPromptTokens;
            completionTokens += dayCompletionTokens;
            plannerCostNanousd += dayPlannerCostNanousd;
            costedPlannerCalls += dayCostedPlannerCalls;
            allLatencies.addAll(dayLatencies);
            daily.add(new DailyMetric(date.toString(), dayRequests,
                    dayRequests == 0 ? 0 : round((double) dayLatency / dayRequests),
                    percentile(dayLatencies, 0.50), percentile(dayLatencies, 0.95),
                    percentile(dayLatencies, 0.99), outcomes, reasons, capabilities,
                    dayPlannerCalls, dayPromptTokens, dayCompletionTokens,
                    providerReportedCostUsd(dayPlannerCostNanousd, dayCostedPlannerCalls),
                    dayCostedPlannerCalls));
        }
        Collections.sort(allLatencies);
        return new QueryAgentMetricsResponse(days, requests, planned, clarified, unsupported,
                unavailable, requests == 0 ? 0 : round((double) latencySum / requests),
                percentile(allLatencies, 0.50), percentile(allLatencies, 0.95),
                percentile(allLatencies, 0.99), plannerCalls, promptTokens, completionTokens,
                plannerCalls == 0 ? 0 : round((double) plannerLatencySum / plannerCalls),
                providerReportedCostUsd(plannerCostNanousd, costedPlannerCalls),
                costedPlannerCalls, daily);
    }

    private List<Integer> latencies(long vendorId, LocalDate date) {
        try {
            List<String> raw = redis.opsForList().range(latencyKey(vendorId, date), 0, -1);
            List<Integer> out = new ArrayList<>();
            if (raw != null) {
                for (String value : raw) {
                    try {
                        out.add(Math.max(0, Integer.parseInt(value)));
                    } catch (NumberFormatException ignored) {
                        // A corrupt sample is ignored, not allowed to fail the report.
                    }
                }
            }
            Collections.sort(out);
            return out;
        } catch (RuntimeException unavailable) {
            log.warn("Query agent latency samples skipped type={}", unavailable.getClass().getSimpleName());
            return List.of();
        }
    }

    static Integer percentile(List<Integer> sorted, double fraction) {
        if (sorted == null || sorted.isEmpty()) return null;
        int index = (int) Math.ceil(fraction * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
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

    private static Long nanousd(BigDecimal usd) {
        if (usd == null || usd.signum() < 0) return null;
        try {
            return usd.movePointRight(NANOUS_DIGITS).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException overflow) {
            log.warn("Query agent provider cost skipped type=outOfRange");
            return null;
        }
    }

    static BigDecimal providerReportedCostUsd(long nanousd, long costedCalls) {
        if (costedCalls == 0) return null;
        return BigDecimal.valueOf(nanousd, NANOUS_DIGITS).stripTrailingZeros();
    }

    private static String key(long vendorId, LocalDate date) {
        return PREFIX + vendorId + ":" + date;
    }

    private static String latencyKey(long vendorId, LocalDate date) {
        return LATENCY_PREFIX + vendorId + ":" + date;
    }

    public record QueryAgentMetricsResponse(
            int days,
            long requests,
            long planned,
            long clarified,
            long unsupported,
            long unavailable,
            double averageLatencyMs,
            Integer p50LatencyMs,
            Integer p95LatencyMs,
            Integer p99LatencyMs,
            long plannerCalls,
            long promptTokens,
            long completionTokens,
            double averagePlannerLatencyMs,
            BigDecimal providerReportedCostUsd,
            long costedPlannerCalls,
            List<DailyMetric> daily) {}

    public record DailyMetric(
            String date,
            long requests,
            double averageLatencyMs,
            Integer p50LatencyMs,
            Integer p95LatencyMs,
            Integer p99LatencyMs,
            Map<String, Long> outcomes,
            Map<String, Long> reasons,
            Map<String, Long> capabilities,
            long plannerCalls,
            long promptTokens,
            long completionTokens,
            BigDecimal providerReportedCostUsd,
            long costedPlannerCalls) {}
}
