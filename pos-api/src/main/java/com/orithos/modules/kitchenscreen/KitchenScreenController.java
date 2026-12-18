package com.orithos.modules.kitchenscreen;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/kitchen-screens")
public class KitchenScreenController {

    private final KitchenScreenMapper mapper;
    private final PermissionAccess permissions;

    public KitchenScreenController(KitchenScreenMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<KitchenScreen>> list() {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet()));
    }

    @GetMapping("/{id}")
    public ApiResult<KitchenScreen> get(@PathVariable Long id) {
        permissions.requirePermission("settings.view");
        KitchenScreen screen = mapper.findById(id, requireOutlet());
        if (screen == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kitchen screen not found");
        return ApiResult.ok(screen);
    }

    @PostMapping
    public ApiResult<KitchenScreen> create(@RequestBody KitchenScreen k) {
        mapper.insert(k);
        return ApiResult.ok(k);
    }

    @PutMapping("/{id}")
    public ApiResult<KitchenScreen> update(@PathVariable Long id, @RequestBody KitchenScreen k) {
        k.setId(id);
        mapper.update(k);
        return ApiResult.ok(k);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        mapper.delete(id);
        return ApiResult.ok();
    }

    private static Long requireOutlet() {
        if (CurrentUser.vendorId() == null || CurrentUser.outletId() == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return CurrentUser.outletId();
    }
}
