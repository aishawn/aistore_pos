package com.orithos.modules.utility;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/future-costs")
public class FutureCostController {

    private final FutureCostMapper mapper;
    private final PermissionAccess permissions;

    public FutureCostController(FutureCostMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PageResult<FutureCost>> list(@RequestParam(required = false) Long productId,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        permissions.requirePermission("stock.products.view");
        Long outletId = requireOutlet();
        page = Math.max(1, page);
        size = Math.max(1, Math.min(size, 200));
        int offset = (page - 1) * size;
        var items = mapper.page(productId, outletId, size, offset);
        return ApiResult.ok(PageResult.of(items, mapper.count(productId, outletId), page, size));
    }

    @PostMapping
    public ApiResult<FutureCost> create(@RequestBody FutureCost c) {
        mapper.insert(c);
        return ApiResult.ok(c);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        mapper.delete(id);
        return ApiResult.ok();
    }

    @PutMapping("/{id}/apply")
    public ApiResult<Void> apply(@PathVariable Long id) {
        return ApiResult.ok();
    }

    private static Long requireOutlet() {
        if (CurrentUser.vendorId() == null || CurrentUser.outletId() == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return CurrentUser.outletId();
    }
}
