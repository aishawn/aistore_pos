package com.orithos.modules.ai.pricing;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Explicit store-scoped hold that pauses AI/automatic price increases. */
@RestController
@RequestMapping("/api/products/{productId}/price-lock")
public class ProductPriceLockController {
    private final PriceLockService locks;
    private final PermissionAccess permissions;

    public ProductPriceLockController(PriceLockService locks, PermissionAccess permissions) {
        this.locks = locks;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PriceLockService.PriceLock> get(@PathVariable Long productId) {
        Scope scope = scope();
        return ApiResult.ok(locks.get(scope.vendorId(), scope.outletId(), productId));
    }

    @PutMapping
    public ApiResult<PriceLockService.PriceLock> set(@PathVariable Long productId,
                                                     @Valid @RequestBody LockRequest body) {
        Scope scope = scope();
        return ApiResult.ok(locks.set(scope.vendorId(), scope.outletId(), productId, CurrentUser.id(),
                Boolean.TRUE.equals(body.locked()), body.reason(), body.lockedUntil()));
    }

    @DeleteMapping
    public ApiResult<PriceLockService.PriceLock> unlock(@PathVariable Long productId) {
        Scope scope = scope();
        return ApiResult.ok(locks.unlock(scope.vendorId(), scope.outletId(), productId, CurrentUser.id()));
    }

    private Scope scope() {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        permissions.requirePermission("ai.price_suggestions");
        return new Scope(vendorId, outletId);
    }

    private record Scope(long vendorId, long outletId) {
    }

    public record LockRequest(
            @NotNull Boolean locked,
            @Size(max = 500) String reason,
            Instant lockedUntil) {
    }
}
