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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PromotionCategoryControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private PromotionCategoryMapper mapper;
    private PermissionAccess permissions;
    private PromotionCategoryController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(PromotionCategoryMapper.class);
        permissions = mock(PermissionAccess.class);
        controller = new PromotionCategoryController(mapper, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesTheCurrentOutletAndViewPermission() {
        when(mapper.findAllForOutlet(VENDOR_ID, OUTLET_ID)).thenReturn(List.of());

        controller.list();

        verify(permissions).requirePermission("settings.view");
        verify(mapper).findAllForOutlet(VENDOR_ID, OUTLET_ID);
    }

    @Test
    void createStampsTheCurrentOutletAndRequiresStorePermission() {
        PromotionCategory category = new PromotionCategory();
        category.setName("General");

        PromotionCategory saved = controller.create(category).data();

        verify(permissions).requirePermission("settings.store");
        assertEquals(OUTLET_ID, saved.getOutletId());
        assertFalse(saved.getShowOnOrder());
        assertFalse(saved.getIncludeInIntegrations());
        verify(mapper).insert(category);
    }

    @Test
    void updateAndDeleteAreScopedToTheCurrentOutlet() {
        PromotionCategory category = new PromotionCategory();
        category.setName("Renamed");
        when(mapper.update(category, VENDOR_ID, OUTLET_ID)).thenReturn(1);
        when(mapper.softDelete(12L, VENDOR_ID, OUTLET_ID)).thenReturn(1);

        controller.update(12L, category);
        controller.delete(12L);

        assertEquals(12L, category.getId());
        assertEquals(OUTLET_ID, category.getOutletId());
        verify(mapper).update(category, VENDOR_ID, OUTLET_ID);
        verify(mapper).softDelete(12L, VENDOR_ID, OUTLET_ID);
    }

    @Test
    void updateOutsideTheCurrentOutletIsRejected() {
        PromotionCategory category = new PromotionCategory();
        category.setName("Renamed");
        when(mapper.update(category, VENDOR_ID, OUTLET_ID)).thenReturn(0);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.update(12L, category));

        assertEquals(40400, error.getCode());
    }

    @Test
    void missingWorkContextIsRejected() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class, () -> controller.list());

        assertEquals(40100, error.getCode());
        verify(mapper, never()).findAllForOutlet(any(), any());
    }
}
