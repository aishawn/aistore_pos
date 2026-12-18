package com.orithos.modules.order;

import com.orithos.common.ApiResult;
import io.swagger.v3.oas.annotations.media.Schema;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
public class ReceiptExpiryReviewController {
    private static final int PAGE_SIZE = 100;
    private final OrderMapper orders;
    private final BusinessTimezoneService timezone;
    private final PermissionAccess permissions;

    public ReceiptExpiryReviewController(OrderMapper orders, BusinessTimezoneService timezone, PermissionAccess permissions) {
        this.orders = orders;
        this.timezone = timezone;
        this.permissions = permissions;
    }

    @GetMapping("/api/orders/expiry-review")
    public ApiResult<Review> review(@RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "all") String status,
                                    @RequestParam(defaultValue = "") String barcode,
                                    @RequestParam(defaultValue = "all") String dateType) {
        permissions.requirePermission("stock.purchases");
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40310, "Select a store before opening the expiry review.");
        }
        if (page < 1 || !List.of("all", "upcoming", "expired").contains(status)
                || !List.of("all", "USE_BY", "BEST_BEFORE").contains(dateType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid expiry review page or status.");
        }
        String code = barcode.strip();
        if (code.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Barcode must be at most 128 characters.");
        }
        LocalDate today = timezone.today(vendorId);
        LocalDate through = today.plusDays(14);
        LocalDate from = "upcoming".equals(status) ? today : null;
        LocalDate end = "expired".equals(status) ? today.minusDays(1) : through;
        String selectedDateType = "all".equals(dateType) ? null : dateType;
        List<Batch> rows = orders.findExpiryReview(vendorId, outletId, from, end,
                code.isEmpty() ? null : code, selectedDateType, (page - 1L) * PAGE_SIZE);
        return ApiResult.ok(new Review(today, through, rows.stream().limit(PAGE_SIZE).toList(),
                rows.size() > PAGE_SIZE, page, orders.expiryReviewCoverage(vendorId, outletId)));
    }

    public record Review(
            @Schema(description = "Business date of the expiry review.", example = "2026-12-18")
            LocalDate businessDate,
            @Schema(description = "Through date of the expiry review.", example = "2026-12-25")
            LocalDate throughDate,
            @Schema(description = "Batch expiry rows.")
            List<Batch> batches,
            @Schema(description = "Whether the batch list was truncated.", example = "false")
            boolean truncated,
            @Schema(description = "Page number.", example = "1")
            int page,
            @Schema(description = "Coverage summary for the review.")
            Coverage coverage) {}

    public record Coverage(
            @Schema(description = "Number of received lines.", example = "120")
            long receivedLines,
            @Schema(description = "Number of received lines without batch data.", example = "3")
            long linesWithoutBatches) {}

    public record Batch(Long orderId, Long receiptLineId, Long productId, String productName,
                        String batchCode, LocalDate expiryDate, BigDecimal receivedUnits,
                        PurchaseReceiptRequest.DateType dateType) {}
}
