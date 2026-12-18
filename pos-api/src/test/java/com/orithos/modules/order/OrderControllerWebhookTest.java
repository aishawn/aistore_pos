package com.orithos.modules.order;

import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.invoice.InvoiceScanService;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderControllerWebhookTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long ORDER_ID = 12L;
    private static final long RECEIPT_ID = 44L;

    private OrderService orderService;
    private PosApiWebhookService webhooks;
    private OrderController controller;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        webhooks = mock(PosApiWebhookService.class);
        controller = new OrderController(mock(OrderMapper.class), orderService,
                mock(InvoiceScanService.class), mock(NativePosGate.class), webhooks);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "buyer", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void createPublishesPurchaseOrderCreated() {
        CreateOrderRequest request = new CreateOrderRequest();
        Order created = new Order();
        created.setId(ORDER_ID);
        created.setType("ORDER");
        created.setStatus("OPEN");
        created.setOutletId(OUTLET_ID);
        created.setFromId(8L);
        created.setInvoiceNumber("PO-1");
        created.setOrderDate(LocalDate.parse("2026-12-18"));
        created.setTotalCost(new BigDecimal("12.50"));
        when(orderService.create(request)).thenReturn(created);

        controller.create(request);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("purchase.order.created"), payload.capture(),
                eq(PosApiWebhookService.stableEventId("purchase.order.created", VENDOR_ID + ":" + ORDER_ID)));
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(ORDER_ID, body.get("orderId"));
        assertEquals("ORDER", body.get("type"));
        assertEquals("OPEN", body.get("status"));
        assertEquals(OUTLET_ID, body.get("outletId"));
        assertEquals(8L, body.get("supplierId"));
        assertEquals("PO-1", body.get("invoiceNumber"));
        assertEquals(LocalDate.parse("2026-12-18"), body.get("orderDate"));
        assertEquals(new BigDecimal("12.50"), body.get("totalCost"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void completedReceiptPublishesPurchaseReceiptCompleted() {
        PurchaseReceiptRequest request = new PurchaseReceiptRequest(List.of());
        PurchaseReceiptResult result = new PurchaseReceiptResult(RECEIPT_ID, ORDER_ID,
                "PARTIALLY_RECEIVED", LocalDateTime.parse("2026-12-18T10:15:30"), false);
        when(orderService.receivePurchaseOrder(ORDER_ID, "receipt-1", request)).thenReturn(result);

        controller.receiveLines(ORDER_ID, "receipt-1", request);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("purchase.receipt.completed"), payload.capture(),
                eq(PosApiWebhookService.stableEventId("purchase.receipt.completed",
                        VENDOR_ID + ":" + RECEIPT_ID)));
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(RECEIPT_ID, body.get("receiptId"));
        assertEquals(ORDER_ID, body.get("orderId"));
        assertEquals("PARTIALLY_RECEIVED", body.get("status"));
        assertEquals(OUTLET_ID, body.get("outletId"));
        assertEquals(LocalDateTime.parse("2026-12-18T10:15:30"), body.get("receivedAt"));
    }

    @Test
    void replayedReceiptDoesNotPublishAnotherEvent() {
        PurchaseReceiptRequest request = new PurchaseReceiptRequest(List.of());
        PurchaseReceiptResult result = new PurchaseReceiptResult(RECEIPT_ID, ORDER_ID,
                "PARTIALLY_RECEIVED", LocalDateTime.parse("2026-12-18T10:15:30"), true);
        when(orderService.receivePurchaseOrder(ORDER_ID, "receipt-1", request)).thenReturn(result);

        controller.receiveLines(ORDER_ID, "receipt-1", request);

        verifyNoInteractions(webhooks);
    }
}
