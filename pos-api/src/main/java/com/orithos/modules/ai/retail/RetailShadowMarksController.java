package com.orithos.modules.ai.retail;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Owner decisions on the shadow replenishment list: "I already ordered this" and
 * "stop showing this".
 *
 * <p>The marks are advisory bookkeeping in the POS. They never reach the retail
 * platform, never create a purchase order, and never approve a suggestion.
 */
@RestController
@RequestMapping("/api/ai/retail/marks")
public class RetailShadowMarksController {

    private static final int DEFAULT_ORDERED_DAYS = 21;
    private static final int DEFAULT_IGNORED_DAYS = 14;
    private static final int MAX_DAYS = 180;

    private final RetailShadowMarksRepository repository;
    private final RetailShadowService shadowService;
    private final TenantContextFactory tenantFactory;
    private final PermissionAccess permissions;

    public RetailShadowMarksController(RetailShadowMarksRepository repository,
                                       RetailShadowService shadowService,
                                       TenantContextFactory tenantFactory,
                                       PermissionAccess permissions) {
        this.repository = repository;
        this.shadowService = shadowService;
        this.tenantFactory = tenantFactory;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<RetailShadowMark>> list() {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        return ApiResult.ok(repository.active(requireOutletId(context), requireStoreKey(context)));
    }

    @PostMapping
    public ApiResult<RetailShadowMark> mark(@RequestBody MarkRequest body) {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        String skuId = body == null || body.skuId() == null ? "" : body.skuId().trim();
        if (skuId.isEmpty() || skuId.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid skuId is required");
        }
        String mark = body.mark() == null ? "" : body.mark().trim().toUpperCase();
        if (!RetailShadowMark.isValidMark(mark)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mark must be ORDERED or IGNORED");
        }
        int days = body.expiresInDays() == null
                ? (RetailShadowMark.ORDERED.equals(mark) ? DEFAULT_ORDERED_DAYS : DEFAULT_IGNORED_DAYS)
                : body.expiresInDays();
        if (days < 1 || days > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expiresInDays must be between 1 and " + MAX_DAYS);
        }
        BigDecimal quantity = body.quantity();
        if (quantity != null && quantity.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity cannot be negative");
        }
        RetailShadowMark saved = repository.save(
                requireOutletId(context),
                requireStoreKey(context),
                skuId,
                trimTo(body.productName(), 255),
                mark,
                quantity,
                trimTo(body.note(), 255),
                context.userId(),
                Instant.now().plus(days, ChronoUnit.DAYS));
        return ApiResult.ok(saved);
    }

    @DeleteMapping("/{skuId}")
    public ApiResult<Boolean> clear(@PathVariable String skuId) {
        permissions.requirePermission("stock.replenishment");
        TenantContext context = tenantFactory.fromSecurity();
        String key = skuId == null ? "" : skuId.trim();
        if (key.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid skuId is required");
        }
        return ApiResult.ok(repository.clear(requireOutletId(context), requireStoreKey(context), key));
    }

    private long requireOutletId(TenantContext context) {
        Long outletId = context.requireOutletId();
        if (outletId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No outlet in the current session");
        }
        return outletId;
    }

    private String requireStoreKey(TenantContext context) {
        String storeKey = shadowService.tenantFor(context.vendorId());
        if (storeKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "AI suggestions are not enabled for this store");
        }
        return storeKey;
    }

    private static String trimTo(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    /** Request body for an owner mark. */
    public record MarkRequest(
            @Schema(description = "SKU identifier in the retail platform.", example = "SKU-001")
            String skuId,
            @Schema(description = "Product display name.")
            String productName,
            @Schema(description = "Owner mark: ORDERED or IGNORED.", example = "ORDERED")
            String mark,
            @Schema(description = "Marked quantity.", example = "12")
            BigDecimal quantity,
            @Schema(description = "Owner note.")
            String note,
            @Schema(description = "Number of days before the mark expires.", example = "30")
            Integer expiresInDays) { }
}
