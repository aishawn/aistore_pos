package com.orithos.modules.pushdevice;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/push-devices")
public class PushDeviceController {

    private final PushDeviceMapper mapper;
    private final PermissionAccess permissions;

    public PushDeviceController(PushDeviceMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<PushDevice>> list() {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<PushDevice> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        PushDevice device = mapper.findById(id, requireOutlet());
        if (device == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Push device not found");
        }
        return ApiResult.ok(device);
    }

    @PostMapping
    public ApiResult<PushDevice> create(@RequestBody PushDevice d) {
        mapper.insert(d);
        return ApiResult.ok(d);
    }

    @PutMapping("/{id}")
    public ApiResult<PushDevice> update(@PathVariable Long id, @RequestBody PushDevice d) {
        d.setId(id);
        mapper.update(d);
        return ApiResult.ok(d);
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
