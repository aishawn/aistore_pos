package com.orithos.modules.workspace;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.AdminAccess;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.format.DateTimeParseException;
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
    private final PosMigrationGuidanceService guidance;

    public record ScheduleRequest(String scheduledFor) {}

    public PosActivationController(PosActivationService service, PosMigrationGuidanceService guidance) {
        this.service = service;
        this.guidance = guidance;
    }

    /** Read-only value signals to place the voluntary upgrade at the right moment. */
    @GetMapping("/guidance")
    public ApiResult<Map<String, Object>> guidance() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(guidance.guidance(vendorId(), outletId()));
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

    /** Schedule an already reviewed preview; ISO-8601 instant, e.g. after store close. */
    @PostMapping("/{id}/schedule")
    public ApiResult<Map<String, Object>> schedule(@PathVariable long id, @RequestBody ScheduleRequest request) {
        AdminAccess.requireAdmin();
        if (request == null || request.scheduledFor() == null || request.scheduledFor().isBlank()) {
            throw new BusinessException(40000, "scheduledFor is required (ISO-8601 instant).");
        }
        try {
            return ApiResult.ok(service.schedule(id, vendorId(), outletId(), Instant.parse(request.scheduledFor().trim())));
        } catch (DateTimeParseException e) {
            throw new BusinessException(40000, "scheduledFor must be an ISO-8601 instant with an offset or Z.");
        }
    }

    @GetMapping("/latest")
    public ApiResult<Map<String, Object>> latest() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.latest(vendorId(), outletId()));
    }

    /** Read-only pre-check used by the Settings workspace card; never changes the outlet. */
    @GetMapping("/undo-status")
    public ApiResult<PosActivationService.UndoStatus> undoStatus() {
        AdminAccess.requireAdmin();
        return ApiResult.ok(service.undoStatus(vendorId(), outletId()));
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
