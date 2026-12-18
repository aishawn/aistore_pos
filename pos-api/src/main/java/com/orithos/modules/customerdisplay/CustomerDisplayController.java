package com.orithos.modules.customerdisplay;

import com.orithos.common.ApiResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/customer-displays")
public class CustomerDisplayController {

    private final CustomerDisplayMapper mapper;
    private final PermissionAccess permissions;

    public CustomerDisplayController(CustomerDisplayMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<CustomerDisplay>> list() {
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<CustomerDisplay> get(@PathVariable Long id) {
        CustomerDisplay display = mapper.findById(id, requireOutlet());
        if (display == null) throw notFound();
        return ApiResult.ok(display);
    }

    @PostMapping
    public ApiResult<CustomerDisplay> create(@RequestBody CustomerDisplay c) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        c.setId(null);
        c.setOutletId(outletId);
        mapper.insert(c);
        return ApiResult.ok(c);
    }

    @PutMapping("/{id}")
    public ApiResult<CustomerDisplay> update(@PathVariable Long id, @RequestBody CustomerDisplay c) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        c.setId(id);
        c.setOutletId(outletId);
        if (mapper.update(c, outletId) != 1) throw notFound();
        return ApiResult.ok(c);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        if (mapper.delete(id, requireOutlet()) != 1) throw notFound();
        return ApiResult.ok();
    }

    @PostMapping("/{id}/clone")
    public ApiResult<CustomerDisplay> clone(@PathVariable Long id) {
        permissions.requirePermission("settings.store");
        Long outletId = requireOutlet();
        CustomerDisplay c = mapper.findById(id, outletId);
        if (c == null) throw notFound();
        c.setId(null);
        c.setOutletId(outletId);
        c.setName(c.getName() + " (copy)");
        mapper.insert(c);
        return ApiResult.ok(c);
    }

    private Long requireOutlet() {
        Long outletId = CurrentUser.outletId();
        if (outletId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "An outlet is required");
        return outletId;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer display not found");
    }
}
