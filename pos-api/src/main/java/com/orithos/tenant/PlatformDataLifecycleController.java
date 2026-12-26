package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Owner/Admin workflow for test-store classification and governed test-data purge. */
@RestController
@RequestMapping("/api/platform/stores/{storeId}/data-lifecycle")
public class PlatformDataLifecycleController {

    private final PlatformAccessService platformAccess;
    private final PlatformStepUpService stepUp;
    private final PlatformDataLifecycleService lifecycle;
    private final PlatformAdminAuditService audit;
    private final VendorMapper vendorMapper;

    public PlatformDataLifecycleController(PlatformAccessService platformAccess,
                                           PlatformStepUpService stepUp,
                                           PlatformDataLifecycleService lifecycle,
                                           PlatformAdminAuditService audit,
                                           VendorMapper vendorMapper) {
        this.platformAccess = platformAccess;
        this.stepUp = stepUp;
        this.lifecycle = lifecycle;
        this.audit = audit;
        this.vendorMapper = vendorMapper;
    }

    public record ClassificationBody(@NotBlank String accountKind,
                                     @NotBlank @Size(min = 4, max = 500) String reason,
                                     String currentPassword) {
    }

    public record PurgeRequestBody(@NotBlank @Size(min = 4, max = 500) String reason,
                                   @Size(max = 80) String ticketRef,
                                   @NotBlank String confirmSubdomain,
                                   String currentPassword) {
    }

    public record DecisionBody(@NotBlank @Size(min = 4, max = 500) String note,
                               String currentPassword) {
    }

    @GetMapping("/preview")
    public ApiResult<Map<String, Object>> preview(@PathVariable Long storeId) {
        platformAccess.requirePermission(PlatformPermission.STORE_READ);
        return ApiResult.ok(lifecycle.preview(storeId));
    }

    @PostMapping("/classification")
    public ApiResult<Map<String, Object>> classify(@PathVariable Long storeId,
                                                   @Valid @RequestBody ClassificationBody body) {
        platformAccess.requirePermission(PlatformPermission.DATA_OPERATION_APPROVE);
        stepUp.requirePassword(body.currentPassword());
        Vendor vendor = requireVendor(storeId);
        AuthUser actor = CurrentUser.get();
        String before = lifecycle.accountKind(vendor);
        return ApiResult.ok(audited(vendor, "STORE_DATA_CLASSIFIED", "vendor", String.valueOf(storeId),
                body.reason(), Map.of("accountKind", before),
                () -> lifecycle.setAccountKind(storeId, body.accountKind(), actor.id()),
                result -> Map.of("accountKind", String.valueOf(result.get("accountKind")))));
    }

    @PostMapping("/purge-requests")
    public ApiResult<Map<String, Object>> requestPurge(@PathVariable Long storeId,
                                                       @Valid @RequestBody PurgeRequestBody body) {
        platformAccess.requirePermission(PlatformPermission.DATA_OPERATION_REQUEST);
        stepUp.requirePassword(body.currentPassword());
        Vendor vendor = requireVendor(storeId);
        AuthUser actor = CurrentUser.get();
        return ApiResult.ok(audited(vendor, "TEST_DATA_PURGE_REQUESTED", "vendor", String.valueOf(storeId),
                body.reason(), Map.of("status", "new"),
                () -> lifecycle.createPurgeRequest(storeId, body.reason(), body.ticketRef(),
                        body.confirmSubdomain(), actor.id(), actor.username()),
                result -> Map.of("operationId", result.get("id"), "status", result.get("status"))));
    }

    @PostMapping("/purge-requests/{operationId}/approve")
    public ApiResult<Map<String, Object>> approve(@PathVariable Long storeId,
                                                  @PathVariable Long operationId,
                                                  @Valid @RequestBody DecisionBody body) {
        platformAccess.requirePermission(PlatformPermission.DATA_OPERATION_APPROVE);
        stepUp.requirePassword(body.currentPassword());
        Vendor vendor = requireVendor(storeId);
        AuthUser actor = CurrentUser.get();
        String eventId = audit.begin(vendor, "TEST_DATA_PURGE_SUCCEEDED", "vendor", String.valueOf(storeId),
                body.note(), Map.of("operationId", operationId));
        try {
            Map<String, Object> result = lifecycle.approveAndExecute(operationId, actor.id(), actor.username(), body.note());
            audit.succeeded(eventId, Map.of("operationId", operationId, "status", result.get("status")));
            return ApiResult.ok(result);
        } catch (RuntimeException error) {
            lifecycle.markFailed(operationId, error.getMessage());
            audit.failed(eventId, PlatformAdminAuditService.errorCode(error), error.getClass().getSimpleName());
            throw error;
        }
    }

    @PostMapping("/purge-requests/{operationId}/reject")
    public ApiResult<Map<String, Object>> reject(@PathVariable Long storeId,
                                                 @PathVariable Long operationId,
                                                 @Valid @RequestBody DecisionBody body) {
        platformAccess.requirePermission(PlatformPermission.DATA_OPERATION_APPROVE);
        stepUp.requirePassword(body.currentPassword());
        Vendor vendor = requireVendor(storeId);
        AuthUser actor = CurrentUser.get();
        return ApiResult.ok(audited(vendor, "TEST_DATA_PURGE_REJECTED", "vendor", String.valueOf(storeId),
                body.note(), Map.of("operationId", operationId, "status", "PENDING_APPROVAL"),
                () -> lifecycle.reject(operationId, actor.id(), actor.username(), body.note()),
                result -> Map.of("operationId", operationId, "status", result.get("status"))));
    }

    private Vendor requireVendor(Long storeId) {
        Vendor vendor = vendorMapper.findById(storeId);
        if (vendor == null) throw new BusinessException(40410, "Store not found");
        return vendor;
    }

    private <T> T audited(Vendor tenant, String action, String targetType, String targetId, String reason,
                          Map<String, ?> before, java.util.function.Supplier<T> operation,
                          java.util.function.Function<T, Map<String, ?>> after) {
        String eventId = audit.begin(tenant, action, targetType, targetId, reason, before);
        try {
            T result = operation.get();
            audit.succeeded(eventId, after.apply(result));
            return result;
        } catch (RuntimeException error) {
            audit.failed(eventId, PlatformAdminAuditService.errorCode(error), error.getClass().getSimpleName());
            throw error;
        }
    }
}
