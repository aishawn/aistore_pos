package com.orithos.modules.order;

import com.orithos.common.ApiResult;
import com.orithos.common.PageResult;
import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.invoice.InvoiceScanResponse;
import com.orithos.modules.ai.invoice.InvoiceScanService;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.CurrentUser;
import com.orithos.common.BusinessException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderMapper mapper;
    private final OrderService orderService;
    private final InvoiceScanService invoiceScanService;
    private final NativePosGate nativePosGate;
    private final PosApiWebhookService webhooks;

    public OrderController(OrderMapper mapper, OrderService orderService, InvoiceScanService invoiceScanService,
                           NativePosGate nativePosGate, PosApiWebhookService webhooks) {
        this.mapper = mapper;
        this.orderService = orderService;
        this.invoiceScanService = invoiceScanService;
        this.nativePosGate = nativePosGate;
        this.webhooks = webhooks;
    }

    @GetMapping
    public ApiResult<PageResult<Order>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) String type,
                                             @RequestParam(required = false) Long supplierId,
                                             @RequestParam(required = false) Long transferorId,
                                             @RequestParam(required = false) Long outletId,
                                             @RequestParam(required = false) String invoiceNumber,
                                             @RequestParam(required = false) String reference,
                                             @RequestParam(required = false) LocalDate orderDate,
                                             @RequestParam(required = false) LocalDate orderDateFrom,
                                             @RequestParam(required = false) LocalDate orderDateTo,
                                             @RequestParam(required = false) LocalDate dueDate,
                                             @RequestParam(required = false) Long createdById,
                                             @RequestParam(required = false) Long sentById,
                                             @RequestParam(required = false) Long receivedById,
                                             @RequestParam(required = false) Long productId,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size) {
        OrderListQuery query = new OrderListQuery();
        query.setStatus(status);
        query.setType(type);
        query.setSupplierId(supplierId);
        query.setTransferorId(transferorId);
        query.setOutletId(outletId);
        query.setInvoiceNumber(invoiceNumber);
        query.setReference(reference);
        query.setOrderDate(orderDate);
        query.setOrderDateFrom(orderDateFrom);
        query.setOrderDateTo(orderDateTo);
        query.setDueDate(dueDate);
        query.setCreatedById(createdById);
        query.setSentById(sentById);
        query.setReceivedById(receivedById);
        query.setProductId(productId);
        query.setKeyword(keyword);
        query.setVendorId(requireVendor());
        query.setPage(page);
        query.setSize(size);
        return ApiResult.ok(orderService.search(query));
    }

    @GetMapping("/{id}")
    public ApiResult<Order> get(@PathVariable Long id) {
        Long vendorId = requireVendor();
        Order order = mapper.findByIdForVendor(id, vendorId);
        if (order != null) {
            List<OrderProduct> lines = mapper.findProductsByOrderId(id);
            boolean shopfront = "SHOPFRONT".equalsIgnoreCase(order.getEnteredAs());
            lines.forEach(line -> OrderLineAmounts.apply(line, shopfront));
            order.setProducts(lines);
            if ("ORDER".equals(order.getType()) && order.getOutletId() != null
                    && order.getOutletId().equals(CurrentUser.outletId())) {
                order.setReceivedBatches(mapper.findReceivedBatches(id, vendorId, order.getOutletId()));
            }
        }
        return ApiResult.ok(order);
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id,
                                      @RequestParam(defaultValue = "inline") String disposition) {
        Long vendorId = requireVendor();
        Order order = mapper.findByIdForVendor(id, vendorId);
        if (order == null) throw new BusinessException(40410, "Order not found.");
        List<OrderProduct> lines = mapper.findProductsByOrderId(id);
        boolean shopfront = "SHOPFRONT".equalsIgnoreCase(order.getEnteredAs());
        lines.forEach(line -> OrderLineAmounts.apply(line, shopfront));
        order.setProducts(lines);
        byte[] pdf = OrderPdfRenderer.render(order);
        boolean download = "attachment".equalsIgnoreCase(disposition);
        ContentDisposition contentDisposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename("order-" + id + ".pdf")
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf);
    }

    @PostMapping
    public ApiResult<Order> create(@RequestBody CreateOrderRequest request) {
        nativePosGate.requireEnabled();
        Order created = orderService.create(request);
        publishPurchaseOrderCreated(created);
        return ApiResult.ok(created);
    }

    @PostMapping("/transfers")
    public ApiResult<Order> createTransfer(@RequestBody CreateTransferRequest request) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(orderService.createTransfer(request));
    }

    @PostMapping("/receives")
    public ApiResult<Order> createReceive(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                          @RequestBody CreateReceiveRequest request) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(orderService.createReceive(request, idempotencyKey));
    }

    @PostMapping(value = "/receives/scan", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<InvoiceScanResponse> scanReceive(@RequestParam("file") MultipartFile file) {
        return ApiResult.ok(invoiceScanService.scan(file));
    }

    @PostMapping("/receives/from-scan")
    public ApiResult<Order> saveScannedReceive(@RequestBody InvoiceScanResponse request) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(invoiceScanService.save(request));
    }

    @PostMapping("/returns")
    public ApiResult<Order> createReturn(@RequestBody CreateReturnRequest request) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(orderService.createReturn(request));
    }

    @PostMapping("/credits")
    public ApiResult<Order> createCredit(@RequestBody CreateCreditRequest request) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(orderService.createCredit(request));
    }

    @PutMapping("/{id}")
    public ApiResult<Order> update(@PathVariable Long id, @RequestBody Order order) {
        nativePosGate.requireEnabled();
        return ApiResult.ok(orderService.update(id, order));
    }

    @PutMapping("/{id}/send")
    public ApiResult<Void> send(@PathVariable Long id) {
        nativePosGate.requireEnabled();
        Long vendorId = requireVendor();
        if (mapper.markSent(id, vendorId, CurrentUser.id()) == 0) {
            Order order = mapper.findByIdForVendor(id, vendorId);
            if (order == null) throw new BusinessException(40410, "Order not found.");
            throw new BusinessException("Only open purchase orders can be marked as sent.");
        }
        return ApiResult.ok();
    }

    @PutMapping("/{id}/receive")
    public ApiResult<Void> receive(@PathVariable Long id) {
        throw new BusinessException("Receive quantities must be recorded against purchase order lines.");
    }

    @PostMapping("/{id}/receipts")
    public ApiResult<PurchaseReceiptResult> receiveLines(@PathVariable Long id,
                                                          @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                          @RequestBody PurchaseReceiptRequest request) {
        nativePosGate.requireEnabled();
        PurchaseReceiptResult result = orderService.receivePurchaseOrder(id, idempotencyKey, request);
        if (!result.replayed()) {
            publishPurchaseReceiptCompleted(result);
        }
        return ApiResult.ok(result);
    }

    @PutMapping("/{id}/cancel")
    public ApiResult<Void> cancel(@PathVariable Long id) {
        nativePosGate.requireEnabled();
        if (mapper.markCancelled(id, requireVendor()) == 0) throw new BusinessException(40910, "Order was not found or can no longer be cancelled.");
        return ApiResult.ok();
    }

    @PutMapping("/{id}/reopen")
    public ApiResult<Void> reopen(@PathVariable Long id) {
        nativePosGate.requireEnabled();
        if (mapper.reopen(id, requireVendor()) == 0) throw new BusinessException(40410, "Order not found.");
        return ApiResult.ok();
    }

    @PutMapping("/{id}/related")
    public ApiResult<Void> markOrdersAsRelated(@PathVariable Long id, @RequestBody List<Long> relatedOrderIds) {
        nativePosGate.requireEnabled();
        if (relatedOrderIds != null) {
            for (Long relatedOrderId : relatedOrderIds) {
                if (mapper.insertRelated(id, relatedOrderId, requireVendor()) == 0) throw new BusinessException(40410, "Order not found.");
            }
        }
        return ApiResult.ok();
    }

    private static Long requireVendor() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) throw new BusinessException(40310, "Tenant context is required.");
        return vendorId;
    }

    private void publishPurchaseOrderCreated(Order order) {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null || order == null || order.getId() == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", order.getId());
        payload.put("type", order.getType());
        payload.put("status", order.getStatus());
        payload.put("outletId", order.getOutletId());
        payload.put("supplierId", order.getFromId());
        payload.put("invoiceNumber", order.getInvoiceNumber());
        payload.put("orderDate", order.getOrderDate());
        payload.put("totalCost", order.getTotalCost());
        webhooks.publish(vendorId, "purchase.order.created", payload,
                PosApiWebhookService.stableEventId("purchase.order.created", vendorId + ":" + order.getId()));
    }

    private void publishPurchaseReceiptCompleted(PurchaseReceiptResult result) {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null || result == null || result.receiptId() == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("receiptId", result.receiptId());
        payload.put("orderId", result.orderId());
        payload.put("status", result.status());
        payload.put("outletId", CurrentUser.outletId());
        payload.put("receivedAt", result.receivedAt());
        webhooks.publish(vendorId, "purchase.receipt.completed", payload,
                PosApiWebhookService.stableEventId("purchase.receipt.completed",
                        vendorId + ":" + result.receiptId()));
    }
}
