package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Tenant-admin visibility and reset for the first outlet's sample dataset.
 * Normal business CRUD is unrestricted; this only controls the trial baseline.
 */
@RestController
@RequestMapping("/api/tenant/sample-data")
public class TenantSampleDataController {

    private final TenantSampleDataService service;

    public TenantSampleDataController(TenantSampleDataService service) {
        this.service = service;
    }

    public record ResetRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Confirmation text that must match RESET SAMPLE.")
            String confirmation) {}

    @GetMapping("/status")
    @PreAuthorize("isAuthenticated()")
    public ApiResult<Map<String, Object>> status() {
        return ApiResult.ok(service.status(resolveVendorId()));
    }

    /**
     * Destructive restore of the first outlet to the bundled snapshot baseline.
     * Requires an administrator session and the exact confirmation phrase.
     */
    @PostMapping("/reset")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ApiResult<Map<String, Object>> reset(@RequestBody(required = false) ResetRequest request) {
        String confirmation = request == null || request.confirmation() == null
                ? "" : request.confirmation().trim();
        if (!TenantSampleDataService.RESET_CONFIRM_PHRASE.equalsIgnoreCase(confirmation)) {
            throw new BusinessException(40001, "Type RESET SAMPLE to confirm.");
        }
        Long actor = CurrentUser.id();
        if (actor == null) throw new BusinessException(40100, "Unauthorized");
        return ApiResult.ok(service.resetSample(resolveVendorId(), actor));
    }

    private static Long resolveVendorId() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            TenantHolder.ResolvedTenant tenant = TenantHolder.get();
            if (tenant != null && tenant.vendor() != null) vendorId = tenant.vendor().getId();
        }
        if (vendorId == null) throw new BusinessException(40100, "Unauthorized");
        return vendorId;
    }
}
