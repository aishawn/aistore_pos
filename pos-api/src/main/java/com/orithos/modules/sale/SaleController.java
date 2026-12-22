package com.orithos.modules.sale;

import com.orithos.common.ApiResult;
import com.orithos.common.PageResult;
import com.orithos.config.NativePosGate;
import com.orithos.modules.sale.dto.CheckoutRequest;
import com.orithos.modules.sale.dto.CheckoutResponse;
import com.orithos.modules.sale.dto.CheckoutQuoteResponse;
import com.orithos.modules.sale.dto.RefundRequest;
import com.orithos.modules.sale.dto.RefundResponse;
import com.orithos.modules.workspace.AuthorityEpochService;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.PermissionAccess;
import com.orithos.security.CurrentUser;
import com.orithos.common.BusinessException;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/sales")
public class SaleController {

    private final SaleMapper mapper;
    private final CheckoutService checkoutService;
    private final NativePosGate nativePosGate;
    private final RefundService refundService;
    private final PermissionAccess permissionAccess;
    private final PosApiWebhookService webhooks;
    private AuthorityEpochService authorityEpochs;

    public SaleController(SaleMapper mapper, CheckoutService checkoutService, NativePosGate nativePosGate,
                          RefundService refundService, PermissionAccess permissionAccess,
                          PosApiWebhookService webhooks) {
        this.mapper = mapper;
        this.checkoutService = checkoutService;
        this.nativePosGate = nativePosGate;
        this.refundService = refundService;
        this.permissionAccess = permissionAccess;
        this.webhooks = webhooks;
    }

    @Autowired(required = false)
    public void setAuthorityEpochs(AuthorityEpochService authorityEpochs) {
        this.authorityEpochs = authorityEpochs;
    }

    /** Finalise a Sell-pad cart with a tender (EFTPOS / cash), returning change. */
    @PostMapping("/quote")
    public ApiResult<CheckoutQuoteResponse> quote(@RequestBody CheckoutRequest req) {
        nativePosGate.requireEnabled();
        requireDiscountPermission(req);
        return ApiResult.ok(checkoutService.quote(req));
    }

    @PostMapping("/checkout")
    public ApiResult<CheckoutResponse> checkout(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                @RequestBody CheckoutRequest req) {
        nativePosGate.requireEnabled();
        requireNativeAuthority();
        requireDiscountPermission(req);
        CheckoutResponse response = checkoutService.checkout(req, idempotencyKey);
        publishSaleCompleted(response);
        return ApiResult.ok(response);
    }

    @PostMapping("/{id}/refunds")
    public ApiResult<RefundResponse> refund(@PathVariable Long id,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                            @RequestBody RefundRequest request) {
        nativePosGate.requireEnabled();
        requireNativeAuthority();
        permissionAccess.requirePermission("sell.refund");
        RefundResponse response = refundService.refund(id, idempotencyKey, request);
        publishRefundCompleted(response);
        return ApiResult.ok(response);
    }

    private void publishSaleCompleted(CheckoutResponse response) {
        if (response == null || !response.isCompleted()) return;
        Long vendorId = CurrentUser.vendorId();
        Sale sale = response.getSale();
        Long saleId = response.getSaleId() != null ? response.getSaleId() : (sale != null ? sale.getId() : null);
        if (vendorId == null || saleId == null) return;
        Map<String, Object> payload = new HashMap<>();
        payload.put("saleId", saleId);
        payload.put("invoiceId", response.getInvoiceId());
        payload.put("status", sale != null ? sale.getStatus() : null);
        payload.put("outletId", sale != null && sale.getOutletId() != null
                ? sale.getOutletId() : CurrentUser.outletId());
        payload.put("totalPrice", sale != null ? sale.getTotalPrice() : response.getAmountDue());
        payload.put("totalTax", sale != null ? sale.getTotalTax() : response.getGst());
        payload.put("tenderType", response.getTenderType());
        payload.put("paymentMethod", response.getPaymentMethod());
        payload.put("amountDue", response.getAmountDue());
        payload.put("gst", response.getGst());
        payload.put("completed", true);
        webhooks.publish(vendorId, "sale.completed", payload,
                PosApiWebhookService.stableEventId("sale.completed", vendorId + ":" + saleId));
    }

    private void publishRefundCompleted(RefundResponse response) {
        if (response == null) return;
        Long vendorId = CurrentUser.vendorId();
        Long refundSaleId = response.refundSaleId() != null ? response.refundSaleId() : response.originalSaleId();
        if (vendorId == null || refundSaleId == null) return;
        Map<String, Object> payload = new HashMap<>();
        payload.put("refundSaleId", response.refundSaleId());
        payload.put("originalSaleId", response.originalSaleId());
        payload.put("invoiceId", response.invoiceId());
        payload.put("amount", response.amount());
        payload.put("gst", response.gst());
        payload.put("cashPaid", response.cashPaid());
        payload.put("reason", response.reason());
        payload.put("outletId", CurrentUser.outletId());
        webhooks.publish(vendorId, "refund.completed", payload,
                PosApiWebhookService.stableEventId("refund.completed", vendorId + ":" + refundSaleId));
    }

    @GetMapping
    public ApiResult<PageResult<Sale>> list(@RequestParam(required = false) String status,
                                            @RequestParam(required = false) Long customerId,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        int offset = Math.max(0, (page - 1) * size);
        Long vendorId = requireVendor();
        var items = mapper.page(vendorId, CurrentUser.outletId(), status, customerId, size, offset);
        return ApiResult.ok(PageResult.of(items, mapper.count(vendorId, CurrentUser.outletId(), status, customerId), page, size));
    }

    @GetMapping("/{id}")
    public ApiResult<Sale> get(@PathVariable Long id) {
        Sale sale = mapper.findById(id, requireVendor(), CurrentUser.outletId());
        if (sale != null) {
            sale.setItems(mapper.findItemsBySaleId(id));
        }
        return ApiResult.ok(sale);
    }

    @PostMapping
    public ApiResult<Sale> create(@RequestBody Sale sale) {
        throw retiredSaleMutation();
    }

    @PutMapping("/{id}")
    public ApiResult<Sale> update(@PathVariable Long id, @RequestBody Sale sale) {
        throw retiredSaleMutation();
    }

    @PutMapping("/{id}/void")
    public ApiResult<Void> voidSale(@PathVariable Long id) {
        throw retiredSaleMutation();
    }

    @PutMapping("/{id}/unpark")
    public ApiResult<Void> unpark(@PathVariable Long id) {
        throw retiredSaleMutation();
    }

    private static ResponseStatusException retiredSaleMutation() {
        return new ResponseStatusException(HttpStatus.GONE,
                "Direct sale mutations are retired. Use the tendered checkout or refund workflow.");
    }

    private void requireDiscountPermission(CheckoutRequest request) {
        if (request != null && request.getItems() != null && request.getItems().stream()
                .anyMatch(item -> item != null && item.getDiscountPercent() != null
                        && item.getDiscountPercent().signum() > 0)) {
            permissionAccess.requirePermission("sell.discount");
        }
    }

    private Long requireVendor() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) throw new BusinessException(40100, "Authentication required.");
        return vendorId;
    }

    private void requireNativeAuthority() {
        if (authorityEpochs == null) return;
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        authorityEpochs.requireNativeAuthority(vendorId, outletId);
    }

}
