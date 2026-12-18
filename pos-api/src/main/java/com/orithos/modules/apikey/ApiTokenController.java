package com.orithos.modules.apikey;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import com.orithos.tenant.TenantHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * Management endpoints for long-lived scoped API tokens.
 *
 * <p>These routes require a signed-in store user with the integrations
 * permission and are deliberately not callable with an API token.</p>
 */
@RestController
@RequestMapping("/api/api-tokens")
public class ApiTokenController {

    private final ApiTokenService service;
    private final PermissionAccess permissionAccess;

    public ApiTokenController(ApiTokenService service, PermissionAccess permissionAccess) {
        this.service = service;
        this.permissionAccess = permissionAccess;
    }

    @Operation(
            summary = "List API token scope groups",
            description = "Returns the module scopes available for long-lived store API tokens.")
    @GetMapping("/scopes")
    public ApiResult<List<ApiScopeCatalog.ScopeGroup>> scopes() {
        requireManage();
        return ApiResult.ok(ApiScopeCatalog.groups());
    }

    @Operation(
            summary = "List API tokens",
            description = "Lists the store's API tokens without secrets. The token prefix identifies each credential.")
    @GetMapping
    public ApiResult<List<ApiTokenView>> list() {
        requireManage();
        return ApiResult.ok(service.list(requireVendor()));
    }

    @Operation(
            summary = "Create API token",
            description = "Creates a scoped, revocable API token bound to the current store and outlet. "
                    + "The raw token is returned only once.")
    @PostMapping
    public ApiResult<ApiTokenService.Created> create(@Valid @RequestBody CreateRequest request) {
        requireManage();
        long vendorId = requireVendor();
        Long outletId = CurrentUser.outletId();
        Long actorId = CurrentUser.id();
        if (outletId == null) {
            throw new BusinessException(40104, "User is not bound to an outlet.");
        }
        if (actorId == null) {
            throw new BusinessException(40100, "Unauthorized");
        }
        return ApiResult.ok(service.create(vendorId, outletId, actorId, request.name(),
                request.scopes(), request.expiresInDays(),
                request.rateLimitPerMinute(), request.dailyQuota()));
    }

    @Operation(
            summary = "Revoke API token",
            description = "Revokes a token immediately. The token row and its audit history remain available.")
    @PostMapping("/{id}/revoke")
    public ApiResult<ApiTokenView> revoke(@PathVariable long id) {
        requireManage();
        return ApiResult.ok(service.revoke(requireVendor(), id, CurrentUser.id()));
    }

    @Operation(
            summary = "List API token audit events",
            description = "Returns recent lifecycle and request events for one token, newest first.")
    @GetMapping("/{id}/audit")
    public ApiResult<List<ApiTokenAuditEntry>> audit(@PathVariable long id,
                                                     @RequestParam(defaultValue = "50") int limit) {
        requireManage();
        return ApiResult.ok(service.audit(requireVendor(), id, limit));
    }

    private void requireManage() {
        TenantHolder.ResolvedTenant tenant = TenantHolder.get();
        if (tenant == null || tenant.controlPlane() || tenant.vendorId() == null) {
            throw new BusinessException(40001, "API tokens are managed on a store domain.");
        }
        permissionAccess.requirePermission("settings.integrations");
    }

    private static long requireVendor() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Authenticated store is required.");
        }
        return vendorId;
    }

    @Schema(name = "ApiTokenCreateRequest",
            description = "Request to create a scoped API token bound to the current store and outlet.")
    public record CreateRequest(
            @NotBlank(message = "Token name is required.")
            @Size(max = 120, message = "Token name must be 120 characters or fewer.")
            @Schema(description = "Human-readable token name.", example = "Warehouse integration")
            String name,
            @NotEmpty(message = "At least one API scope is required.")
            @Schema(description = "Module scopes to grant; write includes read.")
            Set<String> scopes,
            @Min(value = 0, message = "expiresInDays must be between 0 and 3650.")
            @Max(value = 3650, message = "expiresInDays must be between 0 and 3650.")
            @Schema(description = "Days until expiry; 0 or null for no expiry.", example = "90")
            Integer expiresInDays,
            @Min(value = 1, message = "rateLimitPerMinute must be a positive integer.")
            @Schema(description = "Per-minute request limit for this token.", example = "120")
            Integer rateLimitPerMinute,
            @Min(value = 1, message = "dailyQuota must be a positive integer.")
            @Schema(description = "Daily request quota for this token.", example = "10000")
            Integer dailyQuota) {
    }
}
