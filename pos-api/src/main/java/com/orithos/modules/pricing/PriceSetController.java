package com.orithos.modules.pricing;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/price-sets")
public class PriceSetController {

    private final PriceSetMapper mapper;
    private final PermissionAccess permissions;

    public PriceSetController(PriceSetMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<PriceSet>> list() {
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<PriceSet> get(@PathVariable Long id) {
        PriceSet priceSet = mapper.findById(id, requireOutlet());
        if (priceSet == null) throw notFound();
        return ApiResult.ok(priceSet);
    }

    @PostMapping
    public ApiResult<PriceSet> create(@RequestBody PriceSet p) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        p.setId(null);
        p.setOutletId(outletId);
        validateParent(p, outletId, null);
        mapper.insert(p);
        return ApiResult.ok(p);
    }

    @PutMapping("/{id}")
    public ApiResult<PriceSet> update(@PathVariable Long id, @RequestBody PriceSet p) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        p.setId(id);
        p.setOutletId(outletId);
        validateParent(p, outletId, id);
        if (mapper.update(p, outletId) != 1) throw notFound();
        return ApiResult.ok(p);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) throw notFound();
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    public ApiResult<PriceSet> clone(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        PriceSet p = mapper.findById(id, outletId);
        if (p == null) throw notFound();
        p.setId(null);
        p.setOutletId(outletId);
        validateParent(p, outletId, null);
        p.setName(p.getName() + " (copy)");
        mapper.insert(p);
        return ApiResult.ok(p);
    }

    private void validateParent(PriceSet p, Long outletId, Long selfId) {
        Long parentId = p.getParentId();
        if (parentId == null) return;
        if (parentId <= 0 || parentId.equals(selfId) || mapper.findById(parentId, outletId) == null) {
            throw new BusinessException(40400, "Parent price set not found.");
        }
    }

    private Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An outlet is required");
        return outletId;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Price set not found");
    }
}
