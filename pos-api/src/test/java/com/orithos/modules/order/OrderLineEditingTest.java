package com.orithos.modules.order;

import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.product.Product;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class OrderLineEditingTest {
    private static final long ORDER_ID = 12L;
    private static final long VENDOR_ID = 5L;
    private static final long OUTLET_ID = 3L;

    private final OrderMapper orders = mock(OrderMapper.class);
    private final OutletMapper outlets = mock(OutletMapper.class);
    private final SupplierMapper suppliers = mock(SupplierMapper.class);
    private final ProductMapper products = mock(ProductMapper.class);
    private final OrderService service = new OrderService(orders, outlets, suppliers, products,
            mock(BusinessTimezoneService.class), mock(ProductCostLedger.class));

    @BeforeEach
    void authenticateTenant() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthUser(9L, "buyer", false, OUTLET_ID, VENDOR_ID), null, List.of()));
        when(suppliers.findByIdAndVendor(20L, VENDOR_ID)).thenReturn(new Supplier());
        when(outlets.findByIdAndVendor(OUTLET_ID, VENDOR_ID)).thenReturn(new Outlet());
        when(orders.countByInvoiceNumberExcluding("PO-1", ORDER_ID, VENDOR_ID)).thenReturn(0L);
        when(orders.update(any())).thenReturn(1);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void updateEditsNativeLinesAndRecomputesTotals() {
        Order current = order("OPEN", "ORITHOS");
        OrderProduct existing = line(71L, 81L, "6", "10", "0");
        existing.setBaseCost(new BigDecimal("11.00"));
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);
        when(orders.findProductsByOrderId(ORDER_ID)).thenReturn(List.of(existing));
        when(products.findByIdAndOutlet(81L, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(products.findByIdAndOutlet(82L, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(orders.updateOrderProduct(any())).thenReturn(1);

        OrderProduct kept = new OrderProduct();
        kept.setId(71L);
        kept.setProductId(81L);
        kept.setSupplierCode(" SUP-1 ");
        kept.setCaseQuantity(new BigDecimal("6"));
        kept.setOrderedQuantity(new BigDecimal("3"));
        kept.setBaseCost(new BigDecimal("10.25"));
        OrderProduct added = new OrderProduct();
        added.setProductId(82L);
        added.setCaseQuantity(new BigDecimal("12"));
        added.setOrderedQuantity(new BigDecimal("2"));
        added.setBaseCost(new BigDecimal("5.00"));
        Order changes = changes(List.of(kept, added));

        service.update(ORDER_ID, changes);

        verify(orders).update(changes);
        verify(orders).updateOrderProduct(argThat(line -> line.getId().equals(71L)
                && line.getOrderedQuantity().compareTo(new BigDecimal("3")) == 0
                && line.getBaseCost().compareTo(new BigDecimal("10.25")) == 0
                && line.getOrderedCost().compareTo(new BigDecimal("10.25")) == 0
                && "SUP-1".equals(line.getSupplierCode())
                && Long.valueOf(20L).equals(line.getSupplierId())));
        verify(orders).insertProduct(argThat(line -> line.getProductId().equals(82L)
                && line.getOrderedQuantity().compareTo(new BigDecimal("2")) == 0
                && line.getBaseCost().compareTo(new BigDecimal("5.00")) == 0
                && line.getOrderId().equals(ORDER_ID)));
        verify(orders).updateTotals(ORDER_ID, new BigDecimal("40.75"), new BigDecimal("40.75"), 2, "ORITHOS");
        verify(orders, never()).deleteOrderProduct(any(), any());
    }

    @Test
    void shopfrontUpdateKeepsStockingUnitsAndPricesFractionalCases() {
        Order current = order("SENT", "SHOPFRONT");
        OrderProduct existing = line(71L, 81L, "6", "12", "0");
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);
        when(orders.findProductsByOrderId(ORDER_ID)).thenReturn(List.of(existing));
        when(products.findByIdAndOutlet(81L, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(orders.updateOrderProduct(any())).thenReturn(1);

        OrderProduct kept = new OrderProduct();
        kept.setId(71L);
        kept.setProductId(81L);
        kept.setCaseQuantity(new BigDecimal("6"));
        kept.setOrderedQuantity(new BigDecimal("5"));
        kept.setBaseCost(new BigDecimal("41.94"));
        Order changes = changes(List.of(kept));

        service.update(ORDER_ID, changes);

        verify(orders).updateOrderProduct(argThat(line -> line.getOrderedQuantity().compareTo(new BigDecimal("5")) == 0
                && line.getCaseQuantity().compareTo(new BigDecimal("6")) == 0));
        verify(orders).updateTotals(ORDER_ID, new BigDecimal("34.95"), new BigDecimal("34.95"), 1, "SHOPFRONT");
    }

    @Test
    void keepsExpectedTotalWhenProvided() {
        Order current = order("OPEN", "ORITHOS");
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);
        when(orders.findProductsByOrderId(ORDER_ID)).thenReturn(new ArrayList<>());
        when(products.findByIdAndOutlet(81L, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        Order changes = changes(List.of());
        changes.setExpectedTotal(new BigDecimal("99.95"));

        service.update(ORDER_ID, changes);

        verify(orders).updateTotals(ORDER_ID, new BigDecimal("0.00"), new BigDecimal("99.95"), 0, "ORITHOS");
    }

    @Test
    void rejectsRemovingALineWithReceivedStock() {
        Order current = order("PARTIALLY_RECEIVED", "ORITHOS");
        OrderProduct received = line(71L, 81L, "6", "10", "6");
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);
        when(orders.findProductsByOrderId(ORDER_ID)).thenReturn(List.of(received));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.update(ORDER_ID, changes(List.of())));

        assertEquals("Order lines with received stock cannot be removed.", error.getMessage());
        verify(orders, never()).deleteOrderProduct(any(), any());
        verify(orders, never()).updateTotals(any(), any(), any(), anyInt(), any());
    }

    @Test
    void rejectsLineEditsForReceivedOrdersButAllowsHeaderUpdates() {
        Order current = order("RECEIVED", "ORITHOS");
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.update(ORDER_ID, changes(List.of())));
        assertEquals("Order lines cannot be edited in this order's current state.", error.getMessage());
        verify(orders, never()).update(any());

        Order headerOnly = changes(null);
        headerOnly.setNotes("Updated notes");
        service.update(ORDER_ID, headerOnly);
        verify(orders).update(headerOnly);
        verify(orders, never()).findProductsByOrderId(ORDER_ID);
        verify(orders, never()).updateTotals(any(), any(), any(), anyInt(), any());
    }

    @Test
    void rejectsOrderNumberUsedByAnotherOrder() {
        Order current = order("OPEN", "ORITHOS");
        when(orders.findByIdForVendor(ORDER_ID, VENDOR_ID)).thenReturn(current);
        when(orders.countByInvoiceNumberExcluding("PO-1", ORDER_ID, VENDOR_ID)).thenReturn(1L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.update(ORDER_ID, changes(null)));

        assertEquals("Order number already exists.", error.getMessage());
        verify(orders, never()).update(any());
    }

    private static Order order(String status, String enteredAs) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setVendorId(VENDOR_ID);
        order.setOutletId(OUTLET_ID);
        order.setType("ORDER");
        order.setStatus(status);
        order.setEnteredAs(enteredAs);
        order.setOrderDate(LocalDate.parse("2026-12-30"));
        order.setInvoiceNumber("PO-1");
        return order;
    }

    private static Order changes(List<OrderProduct> lines) {
        Order order = new Order();
        order.setFromId(20L);
        order.setToId(OUTLET_ID);
        order.setOrderDate(LocalDate.parse("2026-12-30"));
        order.setDueDate(LocalDate.parse("2026-12-31"));
        order.setInvoiceNumber("PO-1");
        order.setProducts(lines);
        return order;
    }

    private static OrderProduct line(Long id, Long productId, String pack, String ordered, String received) {
        OrderProduct line = new OrderProduct();
        line.setId(id);
        line.setOrderId(ORDER_ID);
        line.setOutletId(OUTLET_ID);
        line.setProductId(productId);
        line.setCaseQuantity(new BigDecimal(pack));
        line.setOrderedQuantity(new BigDecimal(ordered));
        line.setReceivedQuantity(new BigDecimal(received));
        return line;
    }
}
