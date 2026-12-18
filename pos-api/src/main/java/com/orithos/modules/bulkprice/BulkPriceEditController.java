package com.orithos.modules.bulkprice;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bulk-price-edit")
public class BulkPriceEditController {

    private final BulkPriceEditService service;
    private final PermissionAccess permissions;

    public BulkPriceEditController(BulkPriceEditService service, PermissionAccess permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PageResult<BulkPriceEditRow>> list(@ParameterObject BulkPriceEditQuery q) {
        permissions.requirePermission("stock.products.view");
        BulkPriceEditQuery scoped = q != null ? q : new BulkPriceEditQuery();
        scoped.setVendorId(requireVendor());
        scoped.setOutletId(requireOutlet());
        return ApiResult.ok(service.page(scoped));
    }

    @PatchMapping("/prices")
    public ApiResult<Void> updatePrice(@RequestBody BulkPriceEditService.PriceUpdate body) {
        permissions.requirePermission("stock.products.edit");
        if (body == null) {
            throw new BusinessException("Price update is required.");
        }
        service.upsertPrice(requireVendor(), requireOutlet(),
                body.productId(), body.quantity(), body.price(), body.priceId());
        return ApiResult.ok();
    }

    private static Long requireVendor() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) throw new BusinessException(40100, "Authenticated store is required.");
        return vendorId;
    }

    private static Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new BusinessException(40100, "Authenticated outlet is required.");
        return outletId;
    }
}
