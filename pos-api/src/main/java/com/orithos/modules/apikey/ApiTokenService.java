package com.orithos.modules.apikey;

import com.orithos.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Creates, lists, revokes and authenticates scoped store API tokens. */
@Service
public class ApiTokenService {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenService.class);
    private static final int MAX_EXPIRY_DAYS = 3650;
    private static final int TOKEN_SELECT_LIMIT = 500;
    private static final String TOKEN_COLUMNS = """
            t.id, t.vendor_id, t.outlet_id, t.created_by, t.name, t.token_prefix, t.scopes,
            t.expires_at, t.revoked_at, t.last_used_at, t.created_at,
            t.rate_limit_per_minute, t.daily_quota,
            (SELECT u.username FROM app_user u WHERE u.id = t.created_by) AS owner_username
            """;

    private final JdbcTemplate jdbc;
    private final ApiTokenProperties properties;
    private final ApiTokenAuditService audit;

    public ApiTokenService(JdbcTemplate jdbc, ApiTokenProperties properties, ApiTokenAuditService audit) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.audit = audit;
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "ApiTokenCreated",
            description = "Newly created API token. The raw token is returned once.")
    public record Created(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Created token metadata.")
            ApiTokenView view,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Raw API token; returned only once at creation.",
                    example = "orithos_sk_...")
            String token) {
    }

    /**
     * Result of authenticating a raw token. {@code tokenId} is retained when a
     * prefix matched an existing row so denied attempts can still be audited.
     */
    public record AuthResult(ApiToken token, Long tokenId, Long vendorId, Long outletId,
                             Long actorUserId, String failure) {
        public boolean authenticated() {
            return token != null;
        }

        public static AuthResult success(ApiToken token) {
            return new AuthResult(token, token.id(), token.vendorId(), token.outletId(),
                    token.createdBy(), null);
        }

        public static AuthResult failure(String failure, Long tokenId, Long vendorId,
                                         Long outletId, Long actorUserId) {
            return new AuthResult(null, tokenId, vendorId, outletId, actorUserId, failure);
        }
    }

    public Created create(long vendorId, long outletId, long actorUserId, String name,
                          Set<String> requestedScopes, Integer expiresInDays,
                          Integer rateLimitPerMinute, Integer dailyQuota) {
        String safeName = name == null ? "" : name.trim();
        if (safeName.isBlank()) {
            throw new BusinessException(40001, "Token name is required.");
        }
        if (safeName.length() > 120) {
            throw new BusinessException(40001, "Token name must be 120 characters or fewer.");
        }

        Set<String> scopes = normalizeScopes(requestedScopes);
        if (scopes.isEmpty()) {
            throw new BusinessException(40001, "At least one API scope is required.");
        }

        int days = expiresInDays == null ? properties.getDefaultExpiryDays() : expiresInDays;
        if (days < 0 || days > MAX_EXPIRY_DAYS) {
            throw new BusinessException(40001,
                    "expiresInDays must be between 0 and " + MAX_EXPIRY_DAYS + " (0 means no expiry).");
        }
        LocalDateTime expiresAt = days == 0 ? null : LocalDateTime.now().plusDays(days);
        validateLimit(rateLimitPerMinute, "rateLimitPerMinute");
        validateLimit(dailyQuota, "dailyQuota");

        for (int attempt = 0; attempt < 3; attempt++) {
            ApiTokenCodec.Generated generated = ApiTokenCodec.generate();
            try {
                Number id = jdbc.queryForObject("""
                                INSERT INTO api_access_token
                                    (vendor_id, outlet_id, created_by, name, token_prefix, token_hash,
                                     scopes, expires_at, rate_limit_per_minute, daily_quota)
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                RETURNING id
                                """,
                        Number.class,
                        vendorId, outletId, actorUserId, safeName, generated.prefix(), generated.hash(),
                        scopeText(scopes), expiresAt, rateLimitPerMinute, dailyQuota);
                long tokenId = id == null ? 0L : id.longValue();
                ApiToken token = find(vendorId, tokenId)
                        .orElseThrow(() -> new BusinessException(50001, "Could not load the created API token."));
                audit.recordLifecycle(token, actorUserId, "created",
                        "scopes=" + scopeText(scopes) + "; expiresAt=" + expiresAt
                                + "; rateLimitPerMinute=" + rateLimitPerMinute
                                + "; dailyQuota=" + dailyQuota);
                return new Created(view(token), generated.token());
            } catch (DuplicateKeyException e) {
                // A 96-bit prefix collision is practically impossible; retry once defensively.
                log.warn("API token prefix collision, retrying token generation attempt={}", attempt + 1);
            }
        }
        throw new BusinessException(50001, "Could not generate a unique API token.");
    }

    public List<ApiTokenView> list(long vendorId) {
        LocalDateTime now = LocalDateTime.now();
        return jdbc.query("SELECT " + TOKEN_COLUMNS
                        + " FROM api_access_token t WHERE t.vendor_id = ?"
                        + " ORDER BY t.created_at DESC, t.id DESC LIMIT ?",
                (rs, rowNum) -> view(mapToken(rs), now),
                vendorId, TOKEN_SELECT_LIMIT);
    }

    public Optional<ApiToken> find(long vendorId, long tokenId) {
        List<ApiToken> rows = jdbc.query("SELECT " + TOKEN_COLUMNS
                        + " FROM api_access_token t WHERE t.vendor_id = ? AND t.id = ?",
                (rs, rowNum) -> mapToken(rs), vendorId, tokenId);
        return rows.stream().findFirst();
    }

    public ApiTokenView revoke(long vendorId, long tokenId, Long actorUserId) {
        int updated = jdbc.update("""
                UPDATE api_access_token
                SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP)
                WHERE id = ? AND vendor_id = ?
                """, tokenId, vendorId);
        if (updated == 0) {
            throw new BusinessException(40400, "API token not found.");
        }
        ApiToken token = find(vendorId, tokenId)
                .orElseThrow(() -> new BusinessException(40400, "API token not found."));
        audit.recordLifecycle(token, actorUserId, "revoked", "token revoked");
        return view(token);
    }

    public List<ApiTokenAuditEntry> audit(long vendorId, long tokenId, int limit) {
        if (find(vendorId, tokenId).isEmpty()) {
            throw new BusinessException(40400, "API token not found.");
        }
        return audit.list(vendorId, tokenId, limit);
    }

    public AuthResult authenticate(String rawToken) {
        if (!ApiTokenCodec.looksLikeToken(rawToken)) {
            return AuthResult.failure("malformed", null, null, null, null);
        }
        String prefix = ApiTokenCodec.prefixOf(rawToken);
        List<AuthRow> rows = jdbc.query("""
                        SELECT t.id, t.vendor_id, t.outlet_id, t.created_by, t.name, t.scopes,
                               t.token_prefix,
                               t.expires_at, t.revoked_at, t.last_used_at, t.created_at,
                               t.rate_limit_per_minute, t.daily_quota, t.token_hash,
                               u.username AS owner_username, u.deleted_at AS owner_deleted_at,
                               u.vendor_id AS owner_vendor_id
                        FROM api_access_token t
                        LEFT JOIN app_user u ON u.id = t.created_by
                        WHERE t.token_prefix = ?
                        """,
                (rs, rowNum) -> mapAuthRow(rs), prefix);
        if (rows.isEmpty()) {
            return AuthResult.failure("not_found", null, null, null, null);
        }

        AuthRow row = rows.getFirst();
        ApiToken token = row.token();
        if (!ApiTokenCodec.matches(rawToken, row.tokenHash())) {
            return AuthResult.failure("invalid", token.id(), token.vendorId(), token.outletId(),
                    token.createdBy());
        }
        LocalDateTime now = LocalDateTime.now();
        if (token.revokedAt() != null) {
            return AuthResult.failure("revoked", token.id(), token.vendorId(), token.outletId(),
                    token.createdBy());
        }
        if (token.expiresAt() != null && !token.expiresAt().isAfter(now)) {
            return AuthResult.failure("expired", token.id(), token.vendorId(), token.outletId(),
                    token.createdBy());
        }
        if (row.ownerUsername() == null || row.ownerUsername().isBlank()
                || row.ownerDeletedAt() != null
                || row.ownerVendorId() == null
                || !row.ownerVendorId().equals(token.vendorId())) {
            return AuthResult.failure("owner_inactive", token.id(), token.vendorId(),
                    token.outletId(), token.createdBy());
        }

        touchLastUsed(token.id());
        return AuthResult.success(token);
    }

    public int effectiveRateLimit(ApiToken token) {
        int configured = token.rateLimitPerMinute() != null
                ? token.rateLimitPerMinute() : properties.getRateLimitPerMinute();
        return Math.max(0, configured);
    }

    public int effectiveDailyQuota(ApiToken token) {
        int configured = token.dailyQuota() != null
                ? token.dailyQuota() : properties.getDailyQuota();
        return Math.max(0, configured);
    }

    private void touchLastUsed(long tokenId) {
        try {
            jdbc.update("""
                    UPDATE api_access_token
                    SET last_used_at = CURRENT_TIMESTAMP
                    WHERE id = ?
                      AND (last_used_at IS NULL
                           OR last_used_at < CURRENT_TIMESTAMP - INTERVAL '1 minute')
                    """, tokenId);
        } catch (RuntimeException e) {
            log.warn("Could not update API token lastUsedAt tokenId={} ({})",
                    tokenId, e.getClass().getSimpleName());
        }
    }

    private ApiTokenView view(ApiToken token) {
        return view(token, LocalDateTime.now());
    }

    private ApiTokenView view(ApiToken token, LocalDateTime now) {
        List<String> scopes = new ArrayList<>(token.scopes());
        scopes.sort(String::compareTo);
        return new ApiTokenView(
                token.id(),
                token.name(),
                token.tokenPrefix(),
                scopes,
                token.status(now),
                token.expiresAt(),
                token.revokedAt(),
                token.lastUsedAt(),
                token.createdAt(),
                effectiveRateLimit(token),
                effectiveDailyQuota(token));
    }

    private static Set<String> normalizeScopes(Set<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return Set.of();
        }
        Set<String> scopes = new LinkedHashSet<>();
        for (String value : requested) {
            if (value == null) {
                continue;
            }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty()) {
                scopes.add(normalized);
            }
        }
        for (String scope : scopes) {
            if (!ApiScopeCatalog.isValidScope(scope)) {
                throw new BusinessException(40001, "Unknown API scope: " + scope + ".");
            }
        }
        return scopes;
    }

    private static String scopeText(Set<String> scopes) {
        List<String> sorted = new ArrayList<>(scopes);
        sorted.sort(String::compareTo);
        return String.join(" ", sorted);
    }

    private static void validateLimit(Integer value, String field) {
        if (value != null && value < 1) {
            throw new BusinessException(40001, field + " must be a positive integer.");
        }
    }

    private AuthRow mapAuthRow(ResultSet rs) throws SQLException {
        return new AuthRow(
                mapToken(rs),
                rs.getString("token_hash"),
                rs.getString("owner_username"),
                timestamp(rs.getTimestamp("owner_deleted_at")),
                nullableLong(rs.getObject("owner_vendor_id")));
    }

    private static ApiToken mapToken(ResultSet rs) throws SQLException {
        return new ApiToken(
                rs.getLong("id"),
                rs.getLong("vendor_id"),
                rs.getLong("outlet_id"),
                nullableLong(rs.getObject("created_by")),
                rs.getString("owner_username"),
                rs.getString("name"),
                rs.getString("token_prefix"),
                parseScopes(rs.getString("scopes")),
                timestamp(rs.getTimestamp("expires_at")),
                timestamp(rs.getTimestamp("revoked_at")),
                timestamp(rs.getTimestamp("last_used_at")),
                timestamp(rs.getTimestamp("created_at")),
                nullableInteger(rs.getObject("rate_limit_per_minute")),
                nullableInteger(rs.getObject("daily_quota")));
    }

    private static Set<String> parseScopes(String value) {
        Set<String> scopes = new LinkedHashSet<>();
        if (value != null) {
            for (String scope : value.trim().split("\\s+")) {
                if (!scope.isBlank()) {
                    scopes.add(scope);
                }
            }
        }
        return Set.copyOf(scopes);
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

    private record AuthRow(ApiToken token, String tokenHash, String ownerUsername,
                           LocalDateTime ownerDeletedAt, Long ownerVendorId) {
    }
}
