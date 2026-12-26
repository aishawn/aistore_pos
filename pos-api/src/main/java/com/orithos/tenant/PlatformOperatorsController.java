package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Owner-only roster of explicit platform operators. Store admins are not included. */
@RestController
@RequestMapping("/api/platform/operators")
public class PlatformOperatorsController {

    private final PlatformAccessService platformAccess;
    private final PlatformOperatorService operators;
    private final PlatformAdminAuditService audit;
    private final TenantProperties tenantProperties;

    public PlatformOperatorsController(PlatformAccessService platformAccess,
                                       PlatformOperatorService operators,
                                       PlatformAdminAuditService audit,
                                       TenantProperties tenantProperties) {
        this.platformAccess = platformAccess;
        this.operators = operators;
        this.audit = audit;
        this.tenantProperties = tenantProperties;
    }

    public record GrantRequest(
            @NotBlank @Size(max = 160) String identifier,
            @NotBlank String role,
            @NotBlank @Size(min = 4, max = 500) String reason,
            String currentPassword) {
    }

    public record UpdateRequest(
            @NotBlank String role,
            boolean active,
            @NotBlank @Size(min = 4, max = 500) String reason,
            String currentPassword) {
    }

    @Autowired
    private PlatformStepUpService stepUp;

    @GetMapping
    public ApiResult<Map<String, Object>> list() {
        platformAccess.requirePermission(PlatformPermission.OPERATORS_MANAGE);
        return ApiResult.ok(Map.of("items", operators.list()));
    }

    @PostMapping
    public ApiResult<Map<String, Object>> grant(@Valid @RequestBody GrantRequest request) {
        platformAccess.requirePermission(PlatformPermission.OPERATORS_MANAGE);
        stepUp.requirePassword(request.currentPassword());
        PlatformRole role = PlatformRole.parse(request.role());
        if (role == null) throw new BusinessException(40000, "role must be OWNER, ADMIN, SUPPORT or AUDITOR");
        Map<String, Object> user = operators.findOperatorStoreUser(
                tenantProperties.platformOperatorSlugNormalized(), request.identifier());
        if (user == null) {
            throw new BusinessException(40413, "No operator-store user matches that username or email. Create their operator-store account first.");
        }
        Long userId = ((Number) user.get("id")).longValue();
        PlatformOperatorService.Membership existing = operators.membership(userId);
        if (existing != null && existing.active()) {
            throw new BusinessException(40913, "This person already has platform access. Change their role instead.");
        }
        String eventId = audit.begin(null, "PLATFORM_OPERATOR_GRANTED", "platform_operator",
                String.valueOf(userId), request.reason(), Map.of("userId", userId, "role", role.name()));
        try {
            operators.grant(userId, role);
            audit.succeeded(eventId, Map.of("userId", userId, "role", role.name(), "active", true));
        } catch (RuntimeException error) {
            audit.failed(eventId, PlatformAdminAuditService.errorCode(error), error.getClass().getSimpleName());
            throw error;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", userId);
        result.put("role", role.name());
        return ApiResult.ok(result);
    }

    @PatchMapping("/{userId}")
    public ApiResult<Map<String, Object>> update(@PathVariable Long userId,
                                                 @Valid @RequestBody UpdateRequest request) {
        platformAccess.requirePermission(PlatformPermission.OPERATORS_MANAGE);
        stepUp.requirePassword(request.currentPassword());
        PlatformOperatorService.Membership membership = operators.membership(userId);
        if (membership == null) throw new BusinessException(40413, "Platform operator not found");
        if (userId.equals(CurrentUser.id())) {
            throw new BusinessException(40914, "You cannot change your own platform role or active state. Ask another Owner.");
        }
        PlatformRole role = PlatformRole.parse(request.role());
        if (role == null) throw new BusinessException(40000, "role must be OWNER, ADMIN, SUPPORT or AUDITOR");
        if (membership.role() == PlatformRole.OWNER && membership.active()
                && (role != PlatformRole.OWNER || !request.active())
                && operators.countOtherActiveOwners(userId) == 0) {
            throw new BusinessException(40915, "At least one active Owner is required");
        }
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("role", membership.role().name());
        before.put("active", membership.active());
        String eventId = audit.begin(null, "PLATFORM_OPERATOR_UPDATED", "platform_operator",
                String.valueOf(userId), request.reason(), before);
        try {
            operators.update(userId, role, request.active());
            audit.succeeded(eventId, Map.of("role", role.name(), "active", request.active()));
        } catch (RuntimeException error) {
            audit.failed(eventId, PlatformAdminAuditService.errorCode(error), error.getClass().getSimpleName());
            throw error;
        }
        return ApiResult.ok(Map.of("userId", userId, "role", role.name(), "active", request.active()));
    }
}
