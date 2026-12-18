package com.orithos.modules.cappedpricing;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class CappedPriceReadScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private CappedPriceService service;
    private CappedPriceImportService importService;
    private PermissionAccess permissions;

    @BeforeEach
    void setUp() {
        service = mock(CappedPriceService.class);
        importService = mock(CappedPriceImportService.class);
        permissions = mock(PermissionAccess.class);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(42L, "manager", false, OUTLET_ID, VENDOR_ID), "test", List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesAuthenticatedOutletAndDocumentsExplicitFilters() {
        new CappedPriceController(service, importService, permissions).list("IMPORTED", 2, 25);

        ArgumentCaptor<CappedPriceQuery> query = ArgumentCaptor.forClass(CappedPriceQuery.class);
        verify(service).page(query.capture());
        assertEquals(OUTLET_ID, query.getValue().getOutletId());
        assertEquals("IMPORTED", query.getValue().getSourceType());
        assertEquals(2, query.getValue().getPage());
        assertEquals(25, query.getValue().getSize());
        verify(permissions).requirePermission("stock.products.view");
    }

    @Test
    void listKeepsDefaultSourceTypeWhenQueryOmitsIt() {
        new CappedPriceController(service, importService, permissions).list(null, 1, 10);

        ArgumentCaptor<CappedPriceQuery> query = ArgumentCaptor.forClass(CappedPriceQuery.class);
        verify(service).page(query.capture());
        assertEquals("PROVIDED", query.getValue().getSourceType());
        assertEquals(OUTLET_ID, query.getValue().getOutletId());
    }

    @Test
    void listRequiresPermissionBeforeServiceAccess() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("stock.products.view");

        BusinessException error = assertThrows(BusinessException.class,
                () -> new CappedPriceController(service, importService, permissions)
                        .list(null, 1, 10));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(service, importService);
    }

    @Test
    void listRequiresAuthenticatedOutlet() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class,
                () -> new CappedPriceController(service, importService, permissions)
                        .list(null, 1, 10));

        assertEquals(40100, error.getCode());
        verifyNoInteractions(service, importService);
    }

    @Test
    void mapperFiltersProductsAndPricesByAuthenticatedOutlet() throws Exception {
        String xml = new ClassPathResource("mapper/CappedPriceMapper.xml")
                .getContentAsString(StandardCharsets.UTF_8);

        assertTrue(xml.contains("p.outlet_id = #{q.outletId}"));
        assertTrue(xml.contains("WHERE outlet_id = #{q.outletId}"));
        long productFilters = xml.split("p\\.outlet_id = #\\{q\\.outletId\\}", -1).length - 1;
        assertEquals(2, productFilters, "both list and count must filter by outlet");
    }
}
