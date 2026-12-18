package com.orithos.modules.promotion;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/promotion-categories")
public class PromotionCategoryController {

    private final PromotionCategoryMapper mapper;
    private final PermissionAccess permissions;

    public PromotionCategoryController(PromotionCategoryMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<PromotionCategory>> list() {
        permissions.requirePermission("settings.view");
        Scope scope = requireScope();
        return ApiResult.ok(mapper.findAllForOutlet(scope.vendorId(), scope.outletId()));
    }

    @GetMapping("/{id}")
    public ApiResult<PromotionCategory> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        Scope scope = requireScope();
        return ApiResult.ok(mapper.findByIdAndOutlet(id, scope.vendorId(), scope.outletId()));
    }

    @PostMapping
    public ApiResult<PromotionCategory> create(@RequestBody PromotionCategory c) {
        permissions.requirePermission("settings.store");
        Scope scope = requireScope();
        if (c == null) {
            throw new BusinessException(40001, "Promotion category is required.");
        }
        c.setOutletId(scope.outletId());
        if (c.getShowOnOrder() == null) c.setShowOnOrder(false);
        if (c.getIncludeInIntegrations() == null) c.setIncludeInIntegrations(false);
        mapper.insert(c);
        return ApiResult.ok(c);
    }

    @PutMapping("/{id}")
    public ApiResult<PromotionCategory> update(@PathVariable Long id, @RequestBody PromotionCategory c) {
        permissions.requirePermission("settings.store");
        Scope scope = requireScope();
        if (c == null) {
            throw new BusinessException(40001, "Promotion category is required.");
        }
        c.setId(id);
        c.setOutletId(scope.outletId());
        if (mapper.update(c, scope.vendorId(), scope.outletId()) == 0) {
            throw new BusinessException(40400, "Promotion category not found.");
        }
        return ApiResult.ok(c);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Scope scope = requireScope();
        if (mapper.softDelete(id, scope.vendorId(), scope.outletId()) == 0) {
            throw new BusinessException(40400, "Promotion category not found.");
        }
        return ApiResult.ok();
    }

    private static Scope requireScope() {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return new Scope(vendorId, outletId);
    }

    private record Scope(Long vendorId, Long outletId) {
    }
}
