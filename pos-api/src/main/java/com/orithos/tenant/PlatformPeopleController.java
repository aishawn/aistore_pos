package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.auth.AccountLifecycleService;
import com.orithos.modules.auth.MailService;
import com.orithos.modules.user.UserService;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.UserMapper;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import com.orithos.security.TokenStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Scoped account-support actions for staff accounts. POS customers are never exposed here. */
@RestController
@RequestMapping("/api/platform/stores/{storeId}/people")
public class PlatformPeopleController {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final PlatformAccessService platformAccess;
    private final PlatformAdminAuditService audit;
    private final VendorMapper vendorMapper;
    private final UserMapper userMapper;
    private final AccountLifecycleService accountLifecycle;
    private final UserService userService;
    private final TokenStore tokenStore;
    private final MailService mailService;

    public PlatformPeopleController(PlatformAccessService platformAccess,
                                    PlatformAdminAuditService audit,
                                    VendorMapper vendorMapper,
                                    UserMapper userMapper,
                                    AccountLifecycleService accountLifecycle,
                                    UserService userService,
                                    TokenStore tokenStore,
                                    MailService mailService) {
        this.platformAccess = platformAccess;
        this.audit = audit;
        this.vendorMapper = vendorMapper;
        this.userMapper = userMapper;
        this.accountLifecycle = accountLifecycle;
        this.userService = userService;
        this.tokenStore = tokenStore;
        this.mailService = mailService;
    }

    public record ReasonBody(
            @NotBlank @Size(min = 4, max = 500) String reason,
            @Size(max = 80) String ticketRef,
            String currentPassword) {
        public ReasonBody(String reason, String ticketRef) { this(reason, ticketRef, null); }
    }

    @Autowired
    private PlatformStepUpService stepUp;

    @GetMapping
    public ApiResult<Map<String, Object>> list(@PathVariable Long storeId,
                                               @RequestParam(required = false) String q) {
        platformAccess.requirePermission(PlatformPermission.USER_READ);
        Vendor vendor = requireStore(storeId);
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> people = new ArrayList<>();
        List<User> users = new ArrayList<>(userMapper.findAllByVendor(vendor.getId()));
        users.sort((left, right) -> {
            int owner = Boolean.compare(Boolean.TRUE.equals(right.getIsAdmin()), Boolean.TRUE.equals(left.getIsAdmin()));
            if (owner != 0) return owner;
            int name = String.valueOf(left.getName() == null ? left.getUsername() : left.getName())
                    .compareToIgnoreCase(String.valueOf(right.getName() == null ? right.getUsername() : right.getName()));
            return name != 0 ? name : Long.compare(left.getId(), right.getId());
        });
        for (User user : users) {
            if (Boolean.TRUE.equals(user.getIsApiUser())) continue;
            if (!needle.isEmpty() && !matches(user, needle)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.getId());
            row.put("name", user.getName());
            row.put("username", user.getUsername());
            row.put("email", user.getEmail());
            row.put("isOwner", Boolean.TRUE.equals(user.getIsAdmin()));
            row.put("pendingPasswordReset", Boolean.TRUE.equals(user.getPendingPasswordReset()));
            row.put("createdAt", user.getCreatedAt() == null ? null : ISO.format(user.getCreatedAt()));
            row.put("hasEmail", user.getEmail() != null && !user.getEmail().isBlank());
            people.add(row);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", people);
        body.put("total", people.size());
        body.put("emailConfigured", mailService.isConfigured());
        return ApiResult.ok(body);
    }

    /** Send a reset email. The reset URL is deliberately never returned to the console. */
    @PostMapping("/{userId}/password-reset")
    public ApiResult<Map<String, Object>> sendPasswordReset(@PathVariable Long storeId,
                                                            @PathVariable Long userId,
                                                            @Valid @RequestBody ReasonBody body) {
        platformAccess.requirePermission(PlatformPermission.SUPPORT_RESET);
        confirmPassword(body.currentPassword());
        Vendor vendor = requireStore(storeId);
        User user = requirePerson(vendor, userId);
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new BusinessException(40911, "This account has no email address. Add one in the store before resetting.");
        }
        if (!mailService.isConfigured()) {
            throw new BusinessException(50311, "Email delivery is not configured. No reset email was sent.");
        }
        audited(vendor, "PEOPLE_PASSWORD_RESET_SENT", "store_user", String.valueOf(userId),
                body, () -> {
                    Map<String, Object> issued = accountLifecycle.issuePlatformResetForUser(storeId, userId);
                    if (!Boolean.TRUE.equals(issued.get("emailSent"))) {
                        throw new BusinessException(50211, "The reset email could not be delivered. No link was shown.");
                    }
                    return issued;
                });
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("emailSent", true);
        response.put("message", "Password reset email sent to the address on this account.");
        return ApiResult.ok(response);
    }

    @PostMapping("/{userId}/revoke-sessions")
    public ApiResult<Map<String, Object>> revokeSessions(@PathVariable Long storeId,
                                                         @PathVariable Long userId,
                                                         @Valid @RequestBody ReasonBody body) {
        platformAccess.requirePermission(PlatformPermission.SUPPORT_SESSIONS);
        confirmPassword(body.currentPassword());
        Vendor vendor = requireStore(storeId);
        User user = requirePerson(vendor, userId);
        audited(vendor, "PEOPLE_SESSIONS_REVOKED", "store_user", String.valueOf(userId), body, () -> {
            tokenStore.revokeRefresh(userId);
            return Map.of("revoked", true);
        });
        return ApiResult.ok(Map.of(
                "revoked", true,
                "message", user.getUsername() + " must sign in again."));
    }

    @PostMapping("/{userId}/require-password-change")
    public ApiResult<Map<String, Object>> requirePasswordChange(@PathVariable Long storeId,
                                                               @PathVariable Long userId,
                                                               @Valid @RequestBody ReasonBody body) {
        platformAccess.requirePermission(PlatformPermission.SUPPORT_SESSIONS);
        confirmPassword(body.currentPassword());
        Vendor vendor = requireStore(storeId);
        requirePerson(vendor, userId);
        audited(vendor, "PEOPLE_PASSWORD_CHANGE_REQUIRED", "store_user", String.valueOf(userId), body, () -> {
            userService.markPendingPasswordReset(userId, true);
            tokenStore.revokeRefresh(userId);
            return Map.of("required", true);
        });
        return ApiResult.ok(Map.of(
                "required", true,
                "message", "The account must choose a new password at its next sign-in."));
    }

    private <T> T audited(Vendor vendor, String action, String targetType, String targetId,
                          ReasonBody body, Supplier<T> actionBody) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("ticketRef", body.ticketRef());
        String eventId = audit.begin(vendor, action, targetType, targetId, body.reason(), before);
        try {
            T result = actionBody.get();
            audit.succeeded(eventId, Map.of("targetUserId", targetId));
            return result;
        } catch (RuntimeException error) {
            audit.failed(eventId, PlatformAdminAuditService.errorCode(error), error.getClass().getSimpleName());
            throw error;
        }
    }

    private Vendor requireStore(Long storeId) {
        if (storeId == null || storeId < 1) throw new BusinessException(40000, "Invalid store");
        Vendor vendor = vendorMapper.findById(storeId);
        if (vendor == null || "deleted".equalsIgnoreCase(vendor.getStatus())) {
            throw new BusinessException(40410, "Store not found");
        }
        return vendor;
    }

    private void confirmPassword(String currentPassword) {
        if (stepUp != null) stepUp.requirePassword(currentPassword);
    }

    private User requirePerson(Vendor vendor, Long userId) {
        User user = userMapper.findById(userId);
        if (user == null || user.getDeletedAt() != null
                || !vendor.getId().equals(user.getVendorId())
                || Boolean.TRUE.equals(user.getIsApiUser())) {
            throw new BusinessException(40412, "Staff account not found in this store");
        }
        return user;
    }

    private static boolean matches(User user, String needle) {
        return contains(user.getName(), needle) || contains(user.getUsername(), needle) || contains(user.getEmail(), needle);
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
