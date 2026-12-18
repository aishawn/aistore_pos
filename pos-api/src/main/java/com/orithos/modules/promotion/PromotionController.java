package com.orithos.modules.promotion;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/promotions")
public class PromotionController {

    private final PromotionMapper mapper;
    private final PermissionAccess permissions;

    public PromotionController(PromotionMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PageResult<Promotion>> list(@RequestParam(required = false) String name,
                                                 @RequestParam(required = false) Long promotionCategoryId,
                                                 @RequestParam(required = false) Boolean active,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        permissions.requirePermission("settings.view");
        Scope scope = requireScope();
        page = Math.max(1, page);
        size = Math.max(1, Math.min(size, 200));
        int offset = Math.max(0, (page - 1) * size);
        var items = mapper.pageForOutlet(name, promotionCategoryId, active,
                scope.vendorId(), scope.outletId(), size, offset);
        return ApiResult.ok(PageResult.of(items,
                mapper.countForOutlet(name, promotionCategoryId, active,
                        scope.vendorId(), scope.outletId()), page, size));
    }

    @GetMapping("/{id}")
    public ApiResult<Promotion> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        Scope scope = requireScope();
        Promotion p = mapper.findByIdAndOutlet(id, scope.vendorId(), scope.outletId());
        if (p != null) {
            p.setCriteria(mapper.findCriteriaByPromotionIdForOutlet(
                    id, scope.vendorId(), scope.outletId()));
        }
        return ApiResult.ok(p);
    }

    @PostMapping
    public ApiResult<Promotion> create(@RequestBody Promotion p) {
        if (p.getActive() == null) p.setActive(true);
        if (p.getExpress() == null) p.setExpress(false);
        if (p.getMixCriteria() == null) p.setMixCriteria(false);
        mapper.insert(p);
        return ApiResult.ok(p);
    }

    @PutMapping("/{id}")
    public ApiResult<Promotion> update(@PathVariable Long id, @RequestBody Promotion p) {
        p.setId(id);
        mapper.update(p);
        return ApiResult.ok(p);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        mapper.softDelete(id);
        return ApiResult.ok();
    }

    @PutMapping("/{id}/activate")
    public ApiResult<Void> activate(@PathVariable Long id) {
        mapper.setActive(id, true);
        return ApiResult.ok();
    }

    @PutMapping("/{id}/deactivate")
    public ApiResult<Void> deactivate(@PathVariable Long id) {
        mapper.setActive(id, false);
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    @Transactional
    public ApiResult<Promotion> clone(@PathVariable Long id) {
        Promotion source = mapper.findById(id);
        if (source == null) return ApiResult.ok(null);
        List<PromotionCriteria> criteria = mapper.findCriteriaByPromotionId(id);
        source.setName(source.getName() + " (copy)");
        source.setActive(false);
        mapper.insert(source);
        for (PromotionCriteria c : criteria) {
            c.setId(null);
            c.setPromotionId(source.getId());
            mapper.insertCriteria(c);
        }
        source.setCriteria(criteria);
        return ApiResult.ok(source);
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
