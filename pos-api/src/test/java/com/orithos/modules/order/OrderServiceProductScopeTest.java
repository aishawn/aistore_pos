package com.orithos.modules.order;

import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.product.ProductCostLedger;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.OutletMapper;
import com.orithos.modules.supplier.Supplier;
import com.orithos.modules.supplier.SupplierMapper;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceProductScopeTest {
    private static final long VENDOR_ID = 5L;
    private static final long OUTLET_ID = 3L;
    private static final long SUPPLIER_ID = 8L;
    private static final long PRODUCT_ID = 81L;

    private OrderMapper orders;
    private OutletMapper outlets;
    private SupplierMapper suppliers;
    private ProductMapper products;
    private OrderService service;

    @BeforeEach
    void setUp() {
        orders = mock(OrderMapper.class);
        outlets = mock(OutletMapper.class);
        suppliers = mock(SupplierMapper.class);
        products = mock(ProductMapper.class);
        service = new OrderService(orders, outlets, suppliers, products,
                mock(BusinessTimezoneService.class), mock(ProductCostLedger.class));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "buyer", false, OUTLET_ID, VENDOR_ID), null, List.of()));
        when(outlets.findByIdAndVendor(OUTLET_ID, VENDOR_ID)).thenReturn(new Outlet());
        when(suppliers.findByIdAndVendor(SUPPLIER_ID, VENDOR_ID)).thenReturn(new Supplier());
        when(orders.insert(any(Order.class))).thenAnswer(invocation -> {
            ((Order) invocation.getArgument(0)).setId(12L);
            return 1;
        });
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void purchaseOrderLineRejectsProductOutsideDestinationOutlet() {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setFromId(SUPPLIER_ID);
        request.setToId(OUTLET_ID);
        request.setInvoiceNumber("PO-SCOPE-1");
        request.setOrderDate(LocalDate.parse("2026-12-18"));
        request.setLines(List.of(line()));
        when(orders.countByInvoiceNumber("PO-SCOPE-1", VENDOR_ID)).thenReturn(0L);
        when(products.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.create(request));

        verify(products, never()).findByIdAndVendor(PRODUCT_ID, VENDOR_ID);
        verify(orders, never()).insertProduct(any());
    }

    @Test
    void directReceiveLineRejectsProductOutsideDestinationOutlet() {
        CreateReceiveRequest request = new CreateReceiveRequest();
        request.setFromId(SUPPLIER_ID);
        request.setToId(OUTLET_ID);
        request.setInvoiceNumber("INV-SCOPE-1");
        request.setInvoiceDate(LocalDate.parse("2026-12-18"));
        request.setProducts(List.of(line()));
        when(orders.countByInvoiceNumber("INV-SCOPE-1", VENDOR_ID)).thenReturn(0L);
        when(orders.lockReceiptIdempotencyKey(VENDOR_ID, "invoice-INV-SCOPE-1")).thenReturn(1);
        when(orders.findReceiptByKey(VENDOR_ID, "invoice-INV-SCOPE-1")).thenReturn(null);
        when(orders.insertReceipt(any(PurchaseReceipt.class))).thenAnswer(invocation -> {
            ((PurchaseReceipt) invocation.getArgument(0)).setId(44L);
            return 1;
        });
        when(products.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.createReceive(request));

        verify(products, never()).findByIdAndVendor(PRODUCT_ID, VENDOR_ID);
        verify(products, never()).adjustInventory(any(), any(), any());
    }

    private static ReceiveLineRequest line() {
        ReceiveLineRequest line = new ReceiveLineRequest();
        line.setProductId(PRODUCT_ID);
        line.setQuantity(new BigDecimal("2"));
        line.setCaseQuantity(new BigDecimal("6"));
        line.setUnitPrice(new BigDecimal("10.00"));
        return line;
    }
}
