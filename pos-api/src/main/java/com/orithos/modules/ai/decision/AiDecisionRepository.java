package com.orithos.modules.ai.decision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.config.CorrelationIdContext;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class AiDecisionRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AiDecisionRepository(JdbcTemplate jdbc, ObjectMapper mapper) { this.jdbc = jdbc; this.mapper = mapper; }

    public UUID insert(TenantContext tenant, String type, Instant asOf, String configVersion, Object decision) {
        return insert(tenant, type, asOf, configVersion, "orithos-native", "live", Map.of(), decision);
    }

    public UUID insert(TenantContext tenant, String type, Instant asOf, String configVersion,
                       String sourceSystem, String sourceVersion, Object dataQuality, Object decision) {
        return insert(tenant, type, asOf, configVersion, sourceSystem, sourceVersion,
                "PREVIEW", dataQuality, decision, null);
    }

    public UUID insertShadow(TenantContext tenant, String type, Instant asOf, String configVersion,
                             String status, LocalDate businessDate, Object dataQuality, Object decision) {
        return insert(tenant, type, asOf, configVersion, "orithos-native", "live", status,
                dataQuality, decision, businessDate);
    }

    private UUID insert(TenantContext tenant, String type, Instant asOf, String configVersion,
                        String sourceSystem, String sourceVersion, String status, Object dataQuality,
                        Object decision, LocalDate shadowBusinessDate) {
        UUID id = UUID.randomUUID();
        List<UUID> inserted = jdbc.query("""
                INSERT INTO ai_decision_snapshot
                (id, vendor_id, outlet_id, decision_type, source_system, source_version,
                 data_as_of, config_version, status, decision_json, data_quality_json, created_by,
                 shadow_business_date)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, NULLIF(?, 0), ?)
                ON CONFLICT DO NOTHING
                RETURNING id
                """, (rs, rowNum) -> UUID.fromString(rs.getString("id")),
                id, tenant.vendorId(), tenant.requireOutletId(), type,
                sourceSystem, sourceVersion, Timestamp.from(asOf), configVersion, status, json(decision),
                json(dataQuality), tenant.userId(), shadowBusinessDate);
        return inserted.isEmpty() ? null : inserted.getFirst();
    }

    public void feedback(TenantContext tenant, UUID snapshotId, String action, Object before, Object after, String note) {
        int inserted = jdbc.update("""
                INSERT INTO ai_decision_audit
                (snapshot_id, vendor_id, outlet_id, user_id, action, before_json, after_json, note, correlation_id)
                SELECT id, vendor_id, outlet_id, ?, ?, ?::jsonb, ?::jsonb, ?, ?
                FROM ai_decision_snapshot
                WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                """, tenant.userId(), action, json(before), json(after), note,
                CorrelationIdContext.current(), snapshotId, tenant.vendorId(), tenant.requireOutletId());
        if (inserted != 1) throw new BusinessException(40410, "AI decision snapshot was not found");
    }

    public String decisionType(TenantContext tenant, UUID snapshotId) {
        try {
            return jdbc.queryForObject("""
                    SELECT decision_type FROM ai_decision_snapshot
                    WHERE id = ? AND vendor_id = ? AND outlet_id = ?
                    """, String.class, snapshotId, tenant.vendorId(), tenant.requireOutletId());
        } catch (EmptyResultDataAccessException missing) {
            throw new BusinessException(40410, "AI decision snapshot was not found");
        }
    }

    public List<Map<String, Object>> list(TenantContext tenant, String type, int limit) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, decision_type AS type, source_system AS source, source_version AS sourceVersion,
                       data_as_of AS "dataAsOf", computed_at AS "computedAt", config_version AS "configVersion",
                       shadow_business_date AS "shadowBusinessDate", status,
                       decision_json AS decision, data_quality_json AS "dataQuality",
                       (SELECT COALESCE(jsonb_agg(jsonb_build_object(
                                   'action', audit.action, 'createdAt', audit.created_at, 'note', audit.note
                               ) ORDER BY audit.created_at, audit.id), '[]'::jsonb)
                        FROM ai_decision_audit audit
                        WHERE audit.snapshot_id = snapshot.id
                          AND audit.vendor_id = snapshot.vendor_id
                          AND audit.outlet_id = snapshot.outlet_id) AS "feedbackAudit"
                FROM ai_decision_snapshot snapshot
                WHERE vendor_id = ? AND outlet_id = ? AND decision_type = ?
                ORDER BY computed_at DESC LIMIT ?
                """, tenant.vendorId(), tenant.requireOutletId(), type, Math.max(1, Math.min(limit, 100)));
        return rows.stream().map(row -> {
            Map<String, Object> normalized = new java.util.LinkedHashMap<>(row);
            normalized.computeIfPresent("decision", (key, value) -> jsonValue(value));
            normalized.computeIfPresent("dataQuality", (key, value) -> jsonValue(value));
            normalized.computeIfPresent("feedbackAudit", (key, value) -> jsonValue(value));
            return normalized;
        }).toList();
    }

    private Object jsonValue(Object value) {
        String raw = value instanceof String text ? text : postgresJsonValue(value);
        if (raw == null) return value;
        try { return mapper.readValue(raw, Object.class); }
        catch (JsonProcessingException ignored) { return value; }
    }

    private String postgresJsonValue(Object value) {
        if (value == null || !"org.postgresql.util.PGobject".equals(value.getClass().getName())) return null;
        try {
            Object raw = value.getClass().getMethod("getValue").invoke(value);
            return raw == null ? null : raw.toString();
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value == null ? Map.of() : value); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException("decision JSON encoding failed", e); }
    }
}
