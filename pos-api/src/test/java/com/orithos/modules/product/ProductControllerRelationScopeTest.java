package com.orithos.modules.product;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.mapper.ProductCompetitionPriceMapper;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.posapi.PosApiWebhookService;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductControllerRelationScopeTest {

    private static final long PRODUCT_ID = 41L;
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private ProductMapper mapper;
    private ProductCompetitionPriceMapper competitionMapper;
    private ProductController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        competitionMapper = mock(ProductCompetitionPriceMapper.class);
        controller = new ProductController(mapper, mock(ProductService.class),
                competitionMapper, mock(ProductImportService.class),
                mock(ProductActivityService.class), mock(ProductCostLedger.class),
                mock(PosApiWebhookService.class), mock(com.orithos.modules.ai.pricing.PriceSuggestionService.class));
        var principal = new AuthUser(9L, "tenant-user", false, OUTLET_ID, VENDOR_ID);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void priceWriteRejectsAProductOutsideTheAuthenticatedOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                PRODUCT_ID, new ProductController.SetPriceRequest(new BigDecimal("12.50"))));

        verify(mapper, never()).findDefaultPriceIdForOutlet(PRODUCT_ID, OUTLET_ID);
        verify(mapper, never()).insertDefaultPriceForOutlet(PRODUCT_ID, OUTLET_ID,
                new BigDecimal("12.50"));
    }

    @Test
    void barcodeDeleteIsScopedToTheProduct() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());

        controller.deleteBarcodes(PRODUCT_ID, List.of(501L));

        verify(mapper).deleteBarcodeForProduct(PRODUCT_ID, 501L);
        verify(mapper, never()).deleteBarcode(501L);
    }

    @Test
    void priceListOnlyLoadsTheCurrentOutletRows() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findPricesForOutlet(PRODUCT_ID, OUTLET_ID)).thenReturn(List.of());

        controller.listPrices(PRODUCT_ID);

        verify(mapper).findPricesForOutlet(PRODUCT_ID, OUTLET_ID);
        verify(mapper, never()).findPricesByProductId(PRODUCT_ID);
    }

    @Test
    void relationWriteRejectsAProductFromAnotherOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> controller.associateTag(
                PRODUCT_ID, new ProductController.TagRequest(12L)));

        verify(mapper, never()).insertTag(PRODUCT_ID, 12L);
    }

    @Test
    void tagWriteRejectsATagFromAnotherOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.insertTag(PRODUCT_ID, 12L)).thenReturn(0);

        assertThrows(BusinessException.class, () -> controller.associateTag(
                PRODUCT_ID, new ProductController.TagRequest(12L)));
    }

    @Test
    void supplierWriteRejectsASupplierFromAnotherOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.insertSupplier(PRODUCT_ID, 13L)).thenReturn(0);

        assertThrows(BusinessException.class, () -> controller.setSuppliers(
                PRODUCT_ID, new ProductController.SetSuppliersRequest(List.of(13L))));
    }

    @Test
    void competitionPriceDeleteRequiresTheOwningOutlet() {
        when(competitionMapper.findProductIdById(88L)).thenReturn(PRODUCT_ID);
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> controller.removeProductCompetitionPrice(88L));

        verify(competitionMapper, never()).deleteByIdForProduct(PRODUCT_ID, 88L);
    }

    @Test
    void priceWriteWithExpectedPriceUsesCompareAndSetWithinTheOutlet() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findDefaultPriceIdForOutlet(PRODUCT_ID, OUTLET_ID)).thenReturn(501L);
        when(mapper.updatePriceByIdForOutletIfExpected(501L, OUTLET_ID,
                new BigDecimal("12.50"), new BigDecimal("11.00"))).thenReturn(1);

        controller.setDefaultPrice(PRODUCT_ID, new ProductController.SetPriceRequest(
                new BigDecimal("12.50"), new BigDecimal("11.00")));

        verify(mapper).updatePriceByIdForOutletIfExpected(501L, OUTLET_ID,
                new BigDecimal("12.50"), new BigDecimal("11.00"));
        verify(mapper, never()).updatePriceByIdForOutlet(anyLong(), anyLong(), any());
        verify(mapper, never()).insertDefaultPriceForOutlet(anyLong(), anyLong(), any());
    }

    @Test
    void staleExpectedPriceDoesNotOverwriteTheCurrentPrice() {
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findDefaultPriceIdForOutlet(PRODUCT_ID, OUTLET_ID)).thenReturn(501L);
        when(mapper.updatePriceByIdForOutletIfExpected(501L, OUTLET_ID,
                new BigDecimal("12.50"), new BigDecimal("11.00"))).thenReturn(0);

        BusinessException error = assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                PRODUCT_ID, new ProductController.SetPriceRequest(
                        new BigDecimal("12.50"), new BigDecimal("11.00"))));

        assertEquals(40900, error.getCode());
        verify(mapper).updatePriceByIdForOutletIfExpected(501L, OUTLET_ID,
                new BigDecimal("12.50"), new BigDecimal("11.00"));
        verify(mapper, never()).updatePriceByIdForOutlet(anyLong(), anyLong(), any());
        verify(mapper, never()).insertDefaultPriceForOutlet(anyLong(), anyLong(), any());
    }
}
