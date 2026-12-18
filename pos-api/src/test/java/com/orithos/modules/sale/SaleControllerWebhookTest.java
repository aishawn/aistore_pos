package com.orithos.modules.sale;

import com.orithos.config.NativePosGate;
import com.orithos.modules.sale.dto.CheckoutRequest;
import com.orithos.modules.sale.dto.CheckoutResponse;
import com.orithos.modules.sale.dto.RefundRequest;
import com.orithos.modules.sale.dto.RefundResponse;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SaleControllerWebhookTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long SALE_ID = 17L;
    private static final long REFUND_SALE_ID = 88L;

    private CheckoutService checkoutService;
    private RefundService refundService;
    private PosApiWebhookService webhooks;
    private SaleController controller;

    @BeforeEach
    void setUp() {
        checkoutService = mock(CheckoutService.class);
        refundService = mock(RefundService.class);
        webhooks = mock(PosApiWebhookService.class);
        controller = new SaleController(mock(SaleMapper.class), checkoutService, mock(NativePosGate.class),
                refundService, mock(PermissionAccess.class), webhooks);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "cashier", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void completedCheckoutPublishesSaleCompleted() {
        CheckoutResponse response = completedCheckout();
        when(checkoutService.checkout(any(), eq("checkout-1"))).thenReturn(response);

        controller.checkout("checkout-1", new CheckoutRequest());

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("sale.completed"), payload.capture(),
                eq(PosApiWebhookService.stableEventId("sale.completed", VENDOR_ID + ":" + SALE_ID)));
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(SALE_ID, body.get("saleId"));
        assertEquals("INV-17", body.get("invoiceId"));
        assertEquals("COMPLETED", body.get("status"));
        assertEquals(OUTLET_ID, body.get("outletId"));
        assertEquals(new BigDecimal("25.00"), body.get("totalPrice"));
        assertEquals("CASH", body.get("tenderType"));
        assertEquals("Cash", body.get("paymentMethod"));
        assertEquals(true, body.get("completed"));
    }

    @Test
    void partialCheckoutDoesNotPublish() {
        CheckoutResponse response = completedCheckout();
        response.setCompleted(false);
        when(checkoutService.checkout(any(), eq("checkout-2"))).thenReturn(response);

        controller.checkout("checkout-2", new CheckoutRequest());

        verifyNoInteractions(webhooks);
    }

    @Test
    void repeatedCheckoutUsesStableEventId() {
        CheckoutResponse response = completedCheckout();
        when(checkoutService.checkout(any(), eq("checkout-3"))).thenReturn(response);

        controller.checkout("checkout-3", new CheckoutRequest());
        controller.checkout("checkout-3", new CheckoutRequest());

        verify(webhooks, times(2)).publish(eq(VENDOR_ID), eq("sale.completed"), any(),
                eq(PosApiWebhookService.stableEventId("sale.completed", VENDOR_ID + ":" + SALE_ID)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void refundPublishesRefundCompleted() {
        RefundRequest request = new RefundRequest(null, "customer return", null);
        RefundResponse response = new RefundResponse(REFUND_SALE_ID, SALE_ID, "INV-17",
                new BigDecimal("25.00"), new BigDecimal("2.27"), new BigDecimal("25.00"), "customer return");
        when(refundService.refund(SALE_ID, "refund-1", request)).thenReturn(response);

        controller.refund(SALE_ID, "refund-1", request);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("refund.completed"), payload.capture(),
                eq(PosApiWebhookService.stableEventId("refund.completed", VENDOR_ID + ":" + REFUND_SALE_ID)));
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(REFUND_SALE_ID, body.get("refundSaleId"));
        assertEquals(SALE_ID, body.get("originalSaleId"));
        assertEquals("INV-17", body.get("invoiceId"));
        assertEquals(new BigDecimal("25.00"), body.get("amount"));
        assertEquals("customer return", body.get("reason"));
        assertEquals(OUTLET_ID, body.get("outletId"));
    }

    private static CheckoutResponse completedCheckout() {
        Sale sale = new Sale();
        sale.setId(SALE_ID);
        sale.setInvoiceId("INV-17");
        sale.setStatus("COMPLETED");
        sale.setOutletId(OUTLET_ID);
        sale.setTotalPrice(new BigDecimal("25.00"));
        sale.setTotalTax(new BigDecimal("2.27"));

        CheckoutResponse response = new CheckoutResponse();
        response.setSale(sale);
        response.setSaleId(SALE_ID);
        response.setInvoiceId("INV-17");
        response.setTenderType("CASH");
        response.setPaymentMethod("Cash");
        response.setAmountDue(new BigDecimal("25.00"));
        response.setGst(new BigDecimal("2.27"));
        response.setCompleted(true);
        return response;
    }
}
