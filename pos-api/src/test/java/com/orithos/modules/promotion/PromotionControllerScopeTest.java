package com.orithos.modules.promotion;

import com.orithos.common.BusinessException;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PromotionControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private PromotionMapper mapper;
    private PermissionAccess permissions;
    private PromotionController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(PromotionMapper.class);
        permissions = mock(PermissionAccess.class);
        controller = new PromotionController(mapper, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesCurrentVendorAndOutletAndClampsPaging() {
        when(mapper.pageForOutlet(null, null, null, VENDOR_ID, OUTLET_ID, 200, 0))
                .thenReturn(List.of());
        when(mapper.countForOutlet(null, null, null, VENDOR_ID, OUTLET_ID)).thenReturn(0L);

        controller.list(null, null, null, 0, 500);

        verify(permissions).requirePermission("settings.view");
        verify(mapper).pageForOutlet(null, null, null, VENDOR_ID, OUTLET_ID, 200, 0);
        verify(mapper).countForOutlet(null, null, null, VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).page(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void detailUsesTheScopedPromotionAndCriteria() {
        Promotion promotion = new Promotion();
        when(mapper.findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID)).thenReturn(promotion);
        when(mapper.findCriteriaByPromotionIdForOutlet(12L, VENDOR_ID, OUTLET_ID))
                .thenReturn(List.of());

        controller.get(12L);

        verify(permissions).requirePermission("settings.view");
        verify(mapper).findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID);
        verify(mapper).findCriteriaByPromotionIdForOutlet(12L, VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).findById(12L);
        verify(mapper, never()).findCriteriaByPromotionId(12L);
    }

    @Test
    void outOfScopePromotionIsNotReadAndDoesNotLeakCriteria() {
        when(mapper.findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        controller.get(12L);

        verify(mapper, never()).findCriteriaByPromotionIdForOutlet(12L, VENDOR_ID, OUTLET_ID);
    }

    @Test
    void missingWorkContextIsRejectedBeforeQuerying() {
        SecurityContextHolder.clearContext();
        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.list(null, null, null, 1, 20));
        assertEquals(40100, error.getCode());
        verify(mapper, never()).pageForOutlet(any(), any(), any(), any(), any(), anyInt(), anyInt());
    }
}
