package com.orithos.modules.product;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.security.AuthUser;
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

class ProductServiceScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long PRODUCT_ID = 11L;

    private ProductMapper mapper;
    private ProductRevisionService revisions;
    private ProductService service;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        revisions = mock(ProductRevisionService.class);
        service = new ProductService(mapper, revisions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createAssignsTheAuthenticatedOutletAndUsesOutletScopedNameChecks() {
        Product product = new Product();
        product.setName("Test Product");
        product.setCaseQuantity(BigDecimal.ONE);
        when(mapper.countActiveByNameForOutlet("Test Product", OUTLET_ID)).thenReturn(0L);

        service.create(product);

        assertEquals(OUTLET_ID, product.getOutletId());
        verify(mapper).countActiveByNameForOutlet("Test Product", OUTLET_ID);
        verify(mapper).insert(product);
    }

    @Test
    void createAcceptsACategoryOwnedByTheAuthenticatedOutlet() {
        Product product = new Product();
        product.setName("Test Product");
        product.setCaseQuantity(BigDecimal.ONE);
        product.setCategoryId(99L);
        when(mapper.countActiveByNameForOutlet("Test Product", OUTLET_ID)).thenReturn(0L);
        when(mapper.findCategoryOutletId(99L)).thenReturn(OUTLET_ID);

        service.create(product);

        verify(mapper).findCategoryOutletId(99L);
        verify(mapper).insert(product);
    }

    @Test
    void createRejectsACategoryOwnedByAnotherOutlet() {
        Product product = new Product();
        product.setName("Test Product");
        product.setCaseQuantity(BigDecimal.ONE);
        product.setCategoryId(99L);
        when(mapper.countActiveByNameForOutlet("Test Product", OUTLET_ID)).thenReturn(0L);
        when(mapper.findCategoryOutletId(99L)).thenReturn(71L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.create(product));
        assertEquals(40000, error.getCode());

        verify(mapper, never()).insert(any());
    }

    @Test
    void updateRejectsProductsOutsideTheAuthenticatedOutlet() {
        Product product = new Product();
        product.setId(PRODUCT_ID);
        product.setName("Test Product");
        product.setCaseQuantity(BigDecimal.ONE);
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.update(product));
        assertEquals(40400, error.getCode());

        verify(mapper, never()).update(any());
    }

    @Test
    void deleteRejectsProductsOutsideTheAuthenticatedOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.delete(PRODUCT_ID));
        assertEquals(40400, error.getCode());

        verify(mapper, never()).softDelete(any());
        verify(mapper, never()).updateStatus(any(), any());
    }

    @Test
    void barcodeAvailabilityIsCheckedWithinTheAuthenticatedOutlet() {
        when(mapper.findProductIdByBarcodeForOutlet("4006381333931", OUTLET_ID)).thenReturn(null);

        ProductService.BarcodeAvailability availability =
                service.checkBarcodeAvailability("4006381333931", null);

        assertEquals(true, availability.available());
        verify(mapper).findProductIdByBarcodeForOutlet("4006381333931", OUTLET_ID);
        verify(mapper, never()).findProductIdByBarcode("4006381333931");
    }
}
