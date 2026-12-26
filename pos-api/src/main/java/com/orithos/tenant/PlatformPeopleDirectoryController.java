package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Cross-store directory of staff accounts, never POS customers. */
@RestController
@RequestMapping("/api/platform/people")
public class PlatformPeopleDirectoryController {

    private final PlatformAccessService platformAccess;
    private final JdbcTemplate jdbc;

    public PlatformPeopleDirectoryController(PlatformAccessService platformAccess, JdbcTemplate jdbc) {
        this.platformAccess = platformAccess;
        this.jdbc = jdbc;
    }

    @GetMapping
    public ApiResult<Map<String, Object>> list(@RequestParam(required = false) String q,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "25") int size) {
        platformAccess.requirePermission(PlatformPermission.USER_READ);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String query = q == null ? "" : q.trim();
        if (query.length() > 120) throw new BusinessException(40000, "Search query is too long");
        String like = "%" + query.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        boolean searching = !query.isEmpty();
        String filter = searching
                ? """
                  AND (LOWER(u.name) LIKE ? ESCAPE '\\' OR LOWER(u.username) LIKE ? ESCAPE '\\'
                       OR LOWER(u.email) LIKE ? ESCAPE '\\' OR LOWER(v.name) LIKE ? ESCAPE '\\'
                       OR LOWER(v.subdomain) LIKE ? ESCAPE '\\')
                  """
                : "";
        String from = """
                FROM app_user u
                JOIN vendor v ON v.id = u.vendor_id
                LEFT JOIN platform_operator p ON p.user_id = u.id AND p.active = TRUE
                WHERE u.deleted_at IS NULL
                  AND u.is_api_user = 0
                  AND LOWER(v.status) <> 'deleted'
                """ + filter;
        List<Object> params = new ArrayList<>();
        if (searching) {
            for (int index = 0; index < 5; index++) params.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + from, Long.class, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(safeSize);
        pageParams.add((safePage - 1) * safeSize);
        List<Map<String, Object>> items = new ArrayList<>();
        jdbc.query("""
                SELECT u.id, u.name, u.username, u.email, u.is_admin, u.pending_password_reset,
                       u.created_at, v.id AS vendor_id, v.name AS store_name, v.subdomain,
                       v.status AS store_status, p.role AS platform_role
                """ + from + """
                ORDER BY LOWER(v.name), COALESCE(u.is_admin, 0) DESC, LOWER(COALESCE(u.name, u.username)), u.id
                LIMIT ? OFFSET ?
                """, rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("name", rs.getString("name"));
            row.put("username", rs.getString("username"));
            row.put("email", rs.getString("email"));
            row.put("isOwner", rs.getBoolean("is_admin"));
            row.put("pendingPasswordReset", rs.getBoolean("pending_password_reset"));
            row.put("createdAt", rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime());
            row.put("storeId", rs.getLong("vendor_id"));
            row.put("storeName", rs.getString("store_name"));
            row.put("subdomain", rs.getString("subdomain"));
            row.put("storeStatus", rs.getString("store_status"));
            row.put("platformRole", rs.getString("platform_role"));
            items.add(row);
        }, pageParams.toArray());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("total", total == null ? 0 : total);
        body.put("page", safePage);
        body.put("size", safeSize);
        return ApiResult.ok(body);
    }
}
