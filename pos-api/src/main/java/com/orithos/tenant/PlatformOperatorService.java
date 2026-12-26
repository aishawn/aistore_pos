package com.orithos.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform membership is independent from store administration.
 *
 * <p>Legacy operator-store admins are seeded once by the schema migrator. After that,
 * adding another store admin never grants access to this console.</p>
 */
@Service
public class PlatformOperatorService {

    private final JdbcTemplate jdbc;

    public record Membership(Long userId, PlatformRole role, boolean active) {
    }

    public PlatformOperatorService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PlatformRole roleFor(Long userId) {
        Membership membership = membership(userId);
        return membership != null && membership.active() ? membership.role() : null;
    }

    public boolean isActiveMember(Long userId) {
        return roleFor(userId) != null;
    }

    public Membership membership(Long userId) {
        if (userId == null) return null;
        List<Membership> found = jdbc.query(
                "SELECT user_id, role, active FROM platform_operator WHERE user_id = ?",
                (rs, rowNum) -> new Membership(rs.getLong("user_id"),
                        PlatformRole.parse(rs.getString("role")), rs.getBoolean("active")),
                userId);
        return found.isEmpty() ? null : found.get(0);
    }

    public Map<String, Object> findOperatorStoreUser(String operatorSlug, String identifier) {
        if (identifier == null || identifier.isBlank()) return null;
        String needle = identifier.trim().toLowerCase(java.util.Locale.ROOT);
        List<Map<String, Object>> found = jdbc.query("""
                SELECT u.id, u.name, u.username, u.email
                FROM app_user u JOIN vendor v ON v.id = u.vendor_id
                WHERE LOWER(v.subdomain) = LOWER(?)
                  AND u.deleted_at IS NULL AND u.is_api_user = 0
                  AND (LOWER(u.username) = ? OR LOWER(u.email) = ?)
                ORDER BY u.id LIMIT 1
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("name", rs.getString("name"));
            row.put("username", rs.getString("username"));
            row.put("email", rs.getString("email"));
            return row;
        }, operatorSlug, needle, needle);
        return found.isEmpty() ? null : found.get(0);
    }

    public void grant(Long userId, PlatformRole role) {
        jdbc.update("""
                INSERT INTO platform_operator (user_id, role, active)
                VALUES (?, ?, TRUE)
                ON CONFLICT (user_id) DO UPDATE
                SET role = EXCLUDED.role, active = TRUE, updated_at = CURRENT_TIMESTAMP
                """, userId, role.name());
    }

    public boolean update(Long userId, PlatformRole role, boolean active) {
        return jdbc.update("""
                UPDATE platform_operator
                SET role = ?, active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """, role.name(), active, userId) == 1;
    }

    public long countOtherActiveOwners(Long excludingUserId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM platform_operator
                WHERE role = 'OWNER' AND active = TRUE AND user_id <> ?
                """, Long.class, excludingUserId);
        return count == null ? 0 : count;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<>();
        jdbc.query("""
                SELECT p.user_id, p.role, p.active, p.created_at, p.updated_at,
                       u.name, u.username, u.email
                FROM platform_operator p
                JOIN app_user u ON u.id = p.user_id
                ORDER BY CASE p.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1
                                     WHEN 'SUPPORT' THEN 2 ELSE 3 END, u.name, p.user_id
                """, rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", rs.getLong("user_id"));
            row.put("role", rs.getString("role"));
            row.put("active", rs.getBoolean("active"));
            row.put("name", rs.getString("name"));
            row.put("username", rs.getString("username"));
            row.put("email", rs.getString("email"));
            row.put("createdAt", sqlTime(rs.getTimestamp("created_at")));
            row.put("updatedAt", sqlTime(rs.getTimestamp("updated_at")));
            result.add(row);
        });
        return result;
    }

    private static OffsetDateTime sqlTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }
}
