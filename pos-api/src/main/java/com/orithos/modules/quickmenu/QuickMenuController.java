package com.orithos.modules.quickmenu;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/quick-menu")
public class QuickMenuController {

    private final QuickMenuItemMapper mapper;
    private final PermissionAccess permissions;

    public QuickMenuController(QuickMenuItemMapper mapper, PermissionAccess permissions) {
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<QuickMenuItem>> list(@RequestParam(required = false) Long userId) {
        permissions.requirePermission("settings.view");
        return ApiResult.ok(mapper.findAll(requireOutlet(), userId));
    }

    @PostMapping
    public ApiResult<QuickMenuItem> addQuickMenuItem(@RequestBody QuickMenuItem q) {
        if (q.getExternal() == null) q.setExternal(false);
        if (q.getPosition() == null) q.setPosition(0);
        mapper.insert(q);
        return ApiResult.ok(q);
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> removeQuickMenuItem(@PathVariable Long id) {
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
