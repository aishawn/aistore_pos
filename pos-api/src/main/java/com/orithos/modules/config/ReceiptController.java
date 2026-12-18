package com.orithos.modules.config;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/receipts")
public class ReceiptController {

    private final ReceiptMapper mapper;
    private final PermissionAccess permissions;

    public ReceiptController(ReceiptMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<Receipt>> list(@RequestParam(required = false) String type) {
        return ApiResult.ok(mapper.findAll(type, requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<Receipt> get(@PathVariable Long id) {
        Receipt receipt = mapper.findById(id, requireOutlet());
        if (receipt == null) throw notFound();
        return ApiResult.ok(receipt);
    }

    @PostMapping
    public ApiResult<Receipt> create(@RequestBody Receipt r) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        r.setId(null);
        r.setOutletId(outletId);
        if (r.getAccountReceipt() == null) r.setAccountReceipt(false);
        mapper.insert(r);
        return ApiResult.ok(r);
    }

    @PutMapping("/{id}")
    public ApiResult<Receipt> update(@PathVariable Long id, @RequestBody Receipt r) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        r.setId(id);
        r.setOutletId(outletId);
        if (mapper.update(r, outletId) != 1) throw notFound();
        return ApiResult.ok(r);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) throw notFound();
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    public ApiResult<Receipt> clone(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        Receipt r = mapper.findById(id, outletId);
        if (r == null) throw notFound();
        r.setId(null);
        r.setOutletId(outletId);
        r.setName(r.getName() + " (copy)");
        mapper.insert(r);
        return ApiResult.ok(r);
    }

    private Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An outlet is required");
        return outletId;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Receipt not found");
    }
}
