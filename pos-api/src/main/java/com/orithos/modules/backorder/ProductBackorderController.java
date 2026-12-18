package com.orithos.modules.backorder;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/product-backorders")
public class ProductBackorderController {

    private final ProductBackorderMapper mapper;
    private final PermissionAccess permissions;

    public ProductBackorderController(ProductBackorderMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<ProductBackorder>> list(@RequestParam(required = false) Long productId) {
        permissions.requirePermission("stock.replenishment");
        return ApiResult.ok(mapper.findAll(requireOutlet(), productId));
    }

    @GetMapping("/{id}")
    public ApiResult<ProductBackorder> get(@PathVariable Long id) {
        permissions.requirePermission("stock.replenishment");
        ProductBackorder backorder = mapper.findById(id, requireOutlet());
        if (backorder == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product backorder not found");
        }
        return ApiResult.ok(backorder);
    }

    @PostMapping
    public ApiResult<ProductBackorder> create(@RequestBody ProductBackorder b) {
        mapper.insert(b);
        return ApiResult.ok(b);
    }

    @PutMapping("/{id}")
    public ApiResult<ProductBackorder> update(@PathVariable Long id, @RequestBody ProductBackorder b) {
        b.setId(id);
        mapper.update(b);
        return ApiResult.ok(b);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        mapper.delete(id);
        return ApiResult.ok();
    }

    private static Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        return outletId;
    }
}
