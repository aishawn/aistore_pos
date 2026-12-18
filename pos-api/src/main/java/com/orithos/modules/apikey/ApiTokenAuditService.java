package com.orithos.modules.apikey;

import com.orithos.tenant.TenantShardExecutor;
import com.orithos.tenant.TenantShardRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Append-only audit trail for API token lifecycle and requests.
 *
 * <p>Audit writes are best-effort: an audit failure must never turn a valid
 * store request into a failure. Lifecycle rows are written synchronously so
 * creation and revocation remain visible immediately.</p>
 */
@Service
public class ApiTokenAuditService {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenAuditService.class);
    private static final int MAX_DETAIL = 500;
    private static final int MAX_PATH = 500;
    private static final int MAX_IP = 80;
    private static final int MAX_CORRELATION = 64;

    private final JdbcTemplate jdbc;
    private final ApiTokenProperties properties;
    private TenantShardExecutor shardExecutor;
    private TenantShardRegistry shardRegistry;

    public ApiTokenAuditService(JdbcTemplate jdbc, ApiTokenProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Autowired(required = false)
    public void setShardExecutor(TenantShardExecutor shardExecutor) {
        this.shardExecutor = shardExecutor;
    }

    @Autowired(required = false)
    public void setShardRegistry(TenantShardRegistry shardRegistry) {
        this.shardRegistry = shardRegistry;
    }

    public void recordLifecycle(ApiToken token, Long actorUserId, String action, String detail) {
        record(token.id(), token.vendorId(), token.outletId(), actorUserId, action,
                null, null, null, null, null, null, detail);
    }

    public void recordRequest(ApiToken token, String method, String path, int statusCode,
                              String ip, String correlationId, long durationMs, String detail) {
        record(token.id(), token.vendorId(), token.outletId(), token.createdBy(), "request",
                method, path, statusCode, ip, correlationId, toInteger(durationMs), detail);
    }

    public void recordDenied(Long tokenId, Long vendorId, Long outletId, Long actorUserId,
                             String action, String method, String path, int statusCode,
                             String ip, String correlationId, String detail) {
        record(tokenId, vendorId, outletId, actorUserId, action,
                method, path, statusCode, ip, correlationId, null, detail);
    }

    public List<ApiTokenAuditEntry> list(long vendorId, long tokenId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return jdbc.query("""
                        SELECT id, token_id, action, method, path, status_code, ip,
                               correlation_id, duration_ms, detail, created_at
                        FROM api_access_token_audit
                        WHERE vendor_id = ? AND token_id = ?
                        ORDER BY created_at DESC, id DESC
                        LIMIT ?
                        """,
                (rs, rowNum) -> new ApiTokenAuditEntry(
                        rs.getLong("id"),
                        nullableLong(rs.getObject("token_id")),
                        rs.getString("action"),
                        rs.getString("method"),
                        rs.getString("path"),
                        nullableInteger(rs.getObject("status_code")),
                        rs.getString("ip"),
                        rs.getString("correlation_id"),
                        nullableInteger(rs.getObject("duration_ms")),
                        rs.getString("detail"),
                        timestamp(rs.getTimestamp("created_at"))),
                vendorId, tokenId, safeLimit);
    }

    private void record(Long tokenId, Long vendorId, Long outletId, Long actorUserId,
                        String action, String method, String path, Integer statusCode,
                        String ip, String correlationId, Integer durationMs, String detail) {
        try {
            jdbc.update("""
                            INSERT INTO api_access_token_audit
                                (token_id, vendor_id, outlet_id, actor_user_id, action, method,
                                 path, status_code, ip, correlation_id, duration_ms, detail)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """,
                    tokenId, vendorId, outletId, actorUserId, truncate(action, 40),
                    truncate(method, 10), truncate(path, MAX_PATH), statusCode,
                    truncate(ip, MAX_IP), truncate(correlationId, MAX_CORRELATION),
                    durationMs, truncate(detail, MAX_DETAIL));
        } catch (RuntimeException e) {
            log.warn("Could not persist API token audit action={} tokenId={} path={} type={}",
                    action, tokenId, path, e.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "${app.api-tokens.audit-cleanup-cron:0 20 3 * * *}", zone = "Australia/Melbourne")
    public void cleanup() {
        if (shardExecutor != null && shardRegistry != null) {
            List<Long> vendorIds;
            try {
                vendorIds = shardRegistry.vendorIds();
            } catch (RuntimeException e) {
                log.warn("Skipping API token audit cleanup: shard registry unavailable ({})",
                        e.getClass().getSimpleName());
                return;
            }
            for (Long vendorId : vendorIds) {
                try {
                    shardExecutor.withVendor(vendorId, this::deleteExpired);
                } catch (RuntimeException e) {
                    log.warn("Skipping API token audit cleanup for vendorId={} ({})",
                            vendorId, e.getClass().getSimpleName());
                }
            }
            return;
        }
        deleteExpired();
    }

    private void deleteExpired() {
        int days = Math.max(1, properties.getAuditRetentionDays());
        try {
            jdbc.update("DELETE FROM api_access_token_audit "
                    + "WHERE created_at < CURRENT_TIMESTAMP - make_interval(days => ?)", days);
        } catch (RuntimeException e) {
            log.warn("Could not clean up API token audit rows ({})", e.getClass().getSimpleName());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private static Integer toInteger(long value) {
        if (value > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) value;
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static Integer nullableInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static LocalDateTime timestamp(Timestamp value) {
        return value == null ? null : value.toLocalDateTime();
    }
}
