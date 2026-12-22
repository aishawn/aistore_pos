package com.orithos.modules.integration.shopfrontai;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Owner-facing Shopfront connection for an AI-only outlet. */
@RestController
@RequestMapping("/api/integrations/shopfront-ai")
public class ShopfrontAiConnectionController {
    public record CredentialsRequest(String username, String password, String vendor) {}

    private final ShopfrontAiConnectionService service;
    private final PermissionAccess permissions;

    public ShopfrontAiConnectionController(ShopfrontAiConnectionService service, PermissionAccess permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<Map<String, Object>> connection() {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.view(vendorId(), outletId()));
    }

    @PutMapping("/credentials")
    public ApiResult<Map<String, Object>> saveCredentials(@RequestBody CredentialsRequest request) {
        permissions.requirePermission("settings.integrations");
        if (request == null) throw new BusinessException(40000, "Enter the Shopfront username and password.");
        return ApiResult.ok(service.saveAndConnect(vendorId(), outletId(), CurrentUser.id(),
                request.username(), request.password(), request.vendor()));
    }

    @PostMapping("/test")
    public ApiResult<Map<String, Object>> testConnection() {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.testConnection(vendorId(), outletId()));
    }

    @PostMapping("/sync-now")
    public ApiResult<Map<String, Object>> syncNow() {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.syncNow(vendorId(), outletId()));
    }

    private long vendorId() {
        Long value = CurrentUser.vendorId();
        if (value == null) throw new BusinessException(40100, "Authenticated vendor is required.");
        return value;
    }

    private long outletId() {
        Long value = CurrentUser.outletId();
        if (value == null) throw new BusinessException(40100, "Authenticated outlet is required.");
        return value;
    }
}
