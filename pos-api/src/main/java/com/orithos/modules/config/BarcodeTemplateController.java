package com.orithos.modules.config;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/barcode-templates")
public class BarcodeTemplateController {

    private final BarcodeTemplateMapper mapper;
    private final PermissionAccess permissions;

    public BarcodeTemplateController(BarcodeTemplateMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<BarcodeTemplate>> list() {
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @PostMapping
    public ApiResult<BarcodeTemplate> create(@RequestBody BarcodeTemplate b) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        b.setId(null);
        b.setOutletId(outletId);
        if (b.getRecalculateQuantity() == null) b.setRecalculateQuantity(false);
        mapper.insert(b);
        return ApiResult.ok(b);
    }

    @PutMapping("/{id}")
    public ApiResult<BarcodeTemplate> update(@PathVariable Long id, @RequestBody BarcodeTemplate b) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        b.setId(id);
        b.setOutletId(outletId);
        if (mapper.update(b, outletId) != 1) throw notFound();
        return ApiResult.ok(b);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) throw notFound();
        return ApiResult.ok();
    }

    private Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An outlet is required");
        return outletId;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Barcode template not found");
    }
}
