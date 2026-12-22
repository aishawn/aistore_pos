package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Append-only, modelling-safe history of the promotion calendar.
 *
 * <p>The existing shopfront_promotion_snapshot holds only the latest snapshot
 * per outlet and overwrites it. Reconstructing historical promotion flags from
 * today's list would leak later changes into a backtest. These rows preserve
 * what was actually known at each source observation time. Only scheduling
 * mechanics are retained: no customer groups, client ids or raw source payload.</p>
 */
public final class PromotionCalendarSnapshots {
    private static final int MAX_NAME_LENGTH = 240;

    private PromotionCalendarSnapshots() { }

    public record Row(String promotionId, String name, boolean active, Instant startsAt, Instant endsAt,
                      int criteriaCount, int itemCount) { }

    public static List<Row> normalize(JsonNode promotions) {
        if (promotions == null || !promotions.isArray()) return List.of();
        Map<String, Row> rows = new LinkedHashMap<>();
        for (JsonNode promotion : promotions) {
            if (promotion == null || !promotion.isObject()) continue;
            String id = promotion.path("id").asText("").trim();
            if (id.isEmpty()) continue;
            String name = promotion.path("name").asText("").trim();
            if (name.length() > MAX_NAME_LENGTH) name = name.substring(0, MAX_NAME_LENGTH);
            JsonNode criteria = promotion.path("criteria");
            int criteriaCount = criteria.isArray() ? criteria.size() : 0;
            int itemCount = 0;
            if (criteria.isArray()) {
                for (JsonNode criterion : criteria) {
                    JsonNode items = criterion.path("items");
                    if (items.isArray()) itemCount += items.size();
                }
            }
            rows.put(id, new Row(id, name.isEmpty() ? null : name, promotion.path("active").asBoolean(false),
                    instant(promotion.get("start")), instant(promotion.get("end")), criteriaCount, itemCount));
        }
        return List.copyOf(rows.values());
    }

    /**
     * Append rows for one observed source snapshot. Repeated delivery of the
     * same source snapshot is a no-op.
     */
    public static int capture(JdbcTemplate jdbc, long outletId, Instant observedAt, JsonNode promotions) {
        List<Row> rows = normalize(promotions);
        if (rows.isEmpty()) return 0;
        List<Object[]> arguments = new ArrayList<>(rows.size());
        for (Row row : rows) {
            arguments.add(new Object[]{
                    outletId, Timestamp.from(observedAt), row.promotionId(), row.name(), row.active(),
                    row.startsAt() == null ? null : Timestamp.from(row.startsAt()),
                    row.endsAt() == null ? null : Timestamp.from(row.endsAt()),
                    row.criteriaCount(), row.itemCount()
            });
        }
        int[] changed = jdbc.batchUpdate("""
                INSERT INTO ai_forecast_promotion_calendar_snapshot
                    (outlet_id, observed_at, promotion_id, promotion_name, active,
                     starts_at, ends_at, criteria_count, item_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (outlet_id, observed_at, promotion_id) DO NOTHING
                """, arguments);
        int inserted = 0;
        for (int count : changed) {
            if (count > 0) inserted += count;
        }
        return inserted;
    }

    /**
     * Capture the currently stored latest snapshot once. Called on a read of
     * the store forecast so the first observation exists immediately after
     * deployment; once captured, later reads do no writes.
     */
    public static int captureLatestIfMissing(JdbcTemplate jdbc, ObjectMapper mapper, long outletId) {
        List<Map<String, Object>> latest = jdbc.queryForList("""
                SELECT snapshot_at, promotions::text AS promotions
                FROM shopfront_promotion_snapshot WHERE outlet_id = ?
                """, outletId);
        if (latest.isEmpty()) return 0;
        Object rawObserved = latest.getFirst().get("snapshot_at");
        Instant observedAt;
        if (rawObserved instanceof java.sql.Timestamp timestamp) observedAt = timestamp.toInstant();
        else if (rawObserved instanceof OffsetDateTime offset) observedAt = offset.toInstant();
        else return 0;
        Integer existing = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ai_forecast_promotion_calendar_snapshot
                WHERE outlet_id = ? AND observed_at = ?
                """, Integer.class, outletId, Timestamp.from(observedAt));
        if (existing != null && existing > 0) return 0;
        try {
            JsonNode promotions = mapper.readTree(String.valueOf(latest.getFirst().get("promotions")));
            return capture(jdbc, outletId, observedAt, promotions);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Promotion snapshot is not valid JSON", error);
        }
    }

    static Instant instant(JsonNode node) {
        if (node == null || node.isNull()) return null;
        String raw = node.asText("").trim();
        if (raw.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(raw.replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2")).toInstant();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
