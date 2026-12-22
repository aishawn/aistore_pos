package com.orithos.modules.workspace;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.AdminAccess;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Owner-triggered, preview-first cutover. Preview is read-only; execute is one
 * transaction. The public write guard explicitly allows this path only for the
 * person taking the store through the intended AI_ONLY -> POS_ENABLED switch.
 */
@RestController
@RequestMapping("/api/pos-activation")
public class PosActivationController {
    private final PosActivationService service;

    public PosActivationController(PosActivationService service) {
        this.service = service;
    }

    @PostMapping("/preview")
    public ApiResult<Map<String, Object>> preview() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.preview(vendorId(), outletId(), CurrentUser.id()));
    }

    @GetMapping("/{id}")
    public ApiResult<Map<String, Object>> get(@PathVariable long id) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.get(id, vendorId(), outletId()));
    }

    @PostMapping("/{id}/execute")
    public ApiResult<Map<String, Object>> execute(@PathVariable long id) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.execute(id, vendorId(), outletId(), CurrentUser.id()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResult<Map<String, Object>> cancel(@PathVariable long id) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.cancel(id, vendorId(), outletId()));
    }

    @GetMapping("/latest")
    public ApiResult<Map<String, Object>> latest() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.latest(vendorId(), outletId()));
    }

    /**
     * Undo only before the first native sale. The service refuses after any
     * native sale or stock change; after that a manual reconciliation is needed.
     */
    @PostMapping("/{id}/undo")
    public ApiResult<Map<String, Object>> undo(@PathVariable long id) {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.undo(id, vendorId(), outletId(), CurrentUser.id()));
    }

    private long vendorId() {
        Long value = CurrentUser.vendorId();
        if (value == null) throw new BusinessException(40100, "Unauthorized");
        return value;
    }

    private long outletId() {
        Long value = CurrentUser.outletId();
        if (value == null) throw new BusinessException(40100, "Unauthorized");
        return value;
    }
}
