package com.orithos.modules.stocktake;

import com.orithos.common.BusinessException;
import com.orithos.modules.register.OutletMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StocktakeControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private StocktakeMapper mapper;
    private OutletMapper outletMapper;
    private StocktakeService service;
    private PermissionAccess permissions;
    private StocktakeController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(StocktakeMapper.class);
        outletMapper = mock(OutletMapper.class);
        service = mock(StocktakeService.class);
        permissions = mock(PermissionAccess.class);
        controller = new StocktakeController(mapper, outletMapper, service, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void startExpressUsesTheCurrentOutlet() {
        ExpressStocktakeRequest request = new ExpressStocktakeRequest();
        request.setOutletId(OUTLET_ID);
        ExpressStocktakeDetail detail = new ExpressStocktakeDetail();
        when(service.startExpress(VENDOR_ID, OUTLET_ID)).thenReturn(detail);

        controller.startExpress(request);

        verify(permissions).requirePermission("stock.stocktake");
        verify(service).startExpress(VENDOR_ID, OUTLET_ID);
    }

    @Test
    void startExpressRejectsAnotherOutlet() {
        ExpressStocktakeRequest request = new ExpressStocktakeRequest();
        request.setOutletId(999L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.startExpress(request));

        assertEquals(40300, error.getCode());
        verify(service, never()).startExpress(VENDOR_ID, OUTLET_ID);
    }

    @Test
    void getExpressPassesTheSessionScope() {
        controller.getExpress(12L);
        verify(permissions).requirePermission("stock.stocktake");
        verify(service).getExpressDetail(VENDOR_ID, OUTLET_ID, 12L);
    }

    @Test
    void missingWorkContextIsRejected() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.getExpress(12L));

        assertEquals(40100, error.getCode());
        verify(service, never()).getExpressDetail(VENDOR_ID, OUTLET_ID, 12L);
    }
}
