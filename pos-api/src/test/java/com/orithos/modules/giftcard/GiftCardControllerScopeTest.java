package com.orithos.modules.giftcard;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GiftCardControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private GiftCardMapper mapper;
    private PermissionAccess permissions;
    private GiftCardImportService importService;
    private GiftCardExportService exportService;
    private GiftCardController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(GiftCardMapper.class);
        importService = mock(GiftCardImportService.class);
        exportService = mock(GiftCardExportService.class);
        permissions = mock(PermissionAccess.class);
        controller = new GiftCardController(mapper,
                importService,
                exportService,
                permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesCurrentOutletAndClampsPaging() {
        when(mapper.pageForOutlet("one", true, VENDOR_ID, OUTLET_ID, 200, 0))
                .thenReturn(List.of());
        when(mapper.countForOutlet("one", true, VENDOR_ID, OUTLET_ID)).thenReturn(0L);

        controller.list("one", true, 0, 500);

        verify(permissions).requirePermission("customers.gift_cards");
        verify(mapper).pageForOutlet("one", true, VENDOR_ID, OUTLET_ID, 200, 0);
        verify(mapper).countForOutlet("one", true, VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).page(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void movementsUseCurrentOutlet() {
        when(mapper.pageMovementsForOutlet(VENDOR_ID, OUTLET_ID, 200, 0)).thenReturn(List.of());
        when(mapper.countMovementsForOutlet(VENDOR_ID, OUTLET_ID)).thenReturn(0L);

        controller.movements(0, 500);

        verify(permissions).requirePermission("customers.gift_cards");
        verify(mapper).pageMovementsForOutlet(VENDOR_ID, OUTLET_ID, 200, 0);
        verify(mapper).countMovementsForOutlet(VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).pageMovements(anyInt(), anyInt());
    }

    @Test
    void detailUsesTheScopedLookup() {
        GiftCard card = new GiftCard();
        when(mapper.findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID)).thenReturn(card);

        controller.get(12L);

        verify(permissions).requirePermission("customers.gift_cards");
        verify(mapper).findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).findById(12L);
    }

    @Test
    void outOfScopeGiftCardIsNotReturned() {
        when(mapper.findByIdAndOutlet(12L, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertNull(controller.get(12L).data());
    }

    @Test
    void missingWorkContextIsRejected() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.list(null, null, 1, 20));

        assertEquals(40100, error.getCode());
        verify(mapper, never()).pageForOutlet(any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void exportUsesAuthenticatedOutletAndPermission() throws Exception {
        byte[] workbook = new byte[]{1, 2, 3};
        when(exportService.exportXlsx("one", true, VENDOR_ID, OUTLET_ID)).thenReturn(workbook);

        var response = controller.export("one", true);

        verify(permissions).requirePermission("customers.gift_cards");
        verify(exportService).exportXlsx("one", true, VENDOR_ID, OUTLET_ID);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
                response.getHeaders().getContentType());
    }

    @Test
    void importTemplateRequiresGiftCardPermission() throws Exception {
        byte[] workbook = new byte[]{4, 5, 6};
        when(importService.importTemplateXlsx()).thenReturn(workbook);

        var response = controller.importTemplate();

        verify(permissions).requirePermission("customers.gift_cards");
        verify(importService).importTemplateXlsx();
        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    void exportMapperSqlUsesVendorAndOutletScope() throws Exception {
        Method method = List.of(GiftCardMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals("listAllForOutlet"))
                .findFirst()
                .orElseThrow();
        String sql = String.join(" ", method.getAnnotation(Select.class).value());
        assertTrue(sql.contains("g.outlet_id = #{outletId}"));
        assertTrue(sql.contains("o.vendor_id = #{vendorId}"));
        assertTrue(sql.contains("code != null"));
        assertTrue(sql.contains("redeemedExpiredOnly != null"));
    }
}
