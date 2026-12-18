package com.orithos.modules.stocklist;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockListControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private StockListService service;
    private PermissionAccess permissions;
    private StockListController controller;

    @BeforeEach
    void setUp() {
        service = mock(StockListService.class);
        permissions = mock(PermissionAccess.class);
        controller = new StockListController(service, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listAppliesCurrentVendorAndOutletAndClampsPaging() {
        when(service.page(any())).thenReturn(List.of());
        when(service.count(any())).thenReturn(0L);
        StockListQuery query = new StockListQuery();
        query.setPage(0);
        query.setSize(500);

        controller.list(query);

        verify(permissions).requirePermission("stock.products.view");
        assertEquals(VENDOR_ID, query.getVendorId());
        assertEquals(OUTLET_ID, query.getOutletId());
        assertEquals(1, query.getPage());
        assertEquals(200, query.getSize());
        verify(service).page(query);
        verify(service).count(query);
    }

    @Test
    void exportUsesCurrentVendorAndOutlet() {
        when(service.exportCsv(any())).thenReturn(new byte[0]);
        StockListQuery query = new StockListQuery();

        controller.export(query);

        verify(permissions).requirePermission("stock.products.view");
        assertEquals(VENDOR_ID, query.getVendorId());
        assertEquals(OUTLET_ID, query.getOutletId());
        verify(service).exportCsv(query);
    }

    @Test
    void updateRequiresEditPermissionAndPassesScope() {
        StockListService.StockListUpdate body = new StockListService.StockListUpdate(
                "Renamed", BigDecimal.TEN, null, null, null, null);

        controller.update(41L, body);

        verify(permissions).requirePermission("stock.products.edit");
        verify(service).updateRow(41L, body, VENDOR_ID, OUTLET_ID);
    }

    @Test
    void missingWorkContextIsRejectedBeforeQuerying() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.list(new StockListQuery()));

        assertEquals(40100, error.getCode());
        verify(service, never()).page(any());
    }
}
