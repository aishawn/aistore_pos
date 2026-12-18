package com.orithos.modules.bulkprice;

import com.orithos.common.PageResult;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BulkPriceEditControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private BulkPriceEditService service;
    private PermissionAccess permissions;
    private BulkPriceEditController controller;

    @BeforeEach
    void setUp() {
        service = mock(BulkPriceEditService.class);
        permissions = mock(PermissionAccess.class);
        controller = new BulkPriceEditController(service, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listRequiresViewPermissionAndOverridesQueryScope() {
        BulkPriceEditQuery query = new BulkPriceEditQuery();
        query.setVendorId(999L);
        query.setOutletId(999L);
        when(service.page(any())).thenReturn(PageResult.of(List.of(), 0, 1, 10));

        controller.list(query);

        verify(permissions).requirePermission("stock.products.view");
        ArgumentCaptor<BulkPriceEditQuery> captured = ArgumentCaptor.forClass(BulkPriceEditQuery.class);
        verify(service).page(captured.capture());
        assertEquals(VENDOR_ID, captured.getValue().getVendorId());
        assertEquals(OUTLET_ID, captured.getValue().getOutletId());
    }

    @Test
    void updateRequiresEditPermissionAndPassesTheCurrentScope() {
        BulkPriceEditService.PriceUpdate body = new BulkPriceEditService.PriceUpdate(
                11L, 100L, BigDecimal.ONE, new BigDecimal("12.50"));

        controller.updatePrice(body);

        verify(permissions).requirePermission("stock.products.edit");
        verify(service).upsertPrice(VENDOR_ID, OUTLET_ID, 11L, BigDecimal.ONE,
                new BigDecimal("12.50"), 100L);
    }
}
