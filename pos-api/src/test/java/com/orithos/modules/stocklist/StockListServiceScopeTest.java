package com.orithos.modules.stocklist;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductService;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.modules.stocklist.mapper.StockListMapper;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockListServiceScopeTest {

    private static final long PRODUCT_ID = 41L;
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private StockListMapper mapper;
    private ProductMapper productMapper;
    private ProductService productService;
    private StockListService service;

    @BeforeEach
    void setUp() {
        mapper = mock(StockListMapper.class);
        productMapper = mock(ProductMapper.class);
        productService = mock(ProductService.class);
        service = new StockListService(mapper, productMapper, productService);
    }

    @Test
    void rejectsProductOwnedByAnotherVendorOrOutlet() {
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateRow(PRODUCT_ID, new StockListService.StockListUpdate(
                        "Renamed", null, null, null, null, null), VENDOR_ID, OUTLET_ID));

        assertEquals(40400, error.getCode());
        verify(productService, never()).update(any());
        verify(mapper, never()).updatePrice(any(), any(), any(), any(), any(), any());
    }

    @Test
    void productUpdateLoadsTheRowFromTheSessionScope() {
        Product product = new Product();
        product.setId(PRODUCT_ID);
        product.setName("Old name");
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(product);

        service.updateRow(PRODUCT_ID, new StockListService.StockListUpdate(
                "New name", null, null, null, null, null), VENDOR_ID, OUTLET_ID);

        assertEquals("New name", product.getName());
        verify(productMapper).findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID);
        verify(productService).update(product);
    }

    @Test
    void priceUpdateIsBoundToProductVendorAndOutlet() {
        Product product = new Product();
        product.setId(PRODUCT_ID);
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(product);
        BigDecimal price = new BigDecimal("5.00");
        when(mapper.updatePrice(11L, PRODUCT_ID, VENDOR_ID, OUTLET_ID, price, BigDecimal.ONE))
                .thenReturn(1);

        service.updateRow(PRODUCT_ID, new StockListService.StockListUpdate(
                null, null, null, 11L, price, null), VENDOR_ID, OUTLET_ID);

        verify(mapper).updatePrice(11L, PRODUCT_ID, VENDOR_ID, OUTLET_ID, price, BigDecimal.ONE);
    }

    @Test
    void rejectsPriceRowOutsideTheProductScope() {
        Product product = new Product();
        product.setId(PRODUCT_ID);
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(product);
        BigDecimal price = new BigDecimal("5.00");
        when(mapper.updatePrice(11L, PRODUCT_ID, VENDOR_ID, OUTLET_ID, price, BigDecimal.ONE))
                .thenReturn(0);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateRow(PRODUCT_ID, new StockListService.StockListUpdate(
                        null, null, null, 11L, price, null), VENDOR_ID, OUTLET_ID));

        assertEquals(40400, error.getCode());
    }

    @Test
    void pageAndExportSqlAreScopedToTheAuthenticatedOutletAndVendor() throws Exception {
        String xml = new String(new ClassPathResource("mapper/StockListMapper.xml")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertTrue(xml.contains("INNER JOIN outlet o ON o.id = p.outlet_id"));
        assertTrue(xml.contains("o.vendor_id = #{q.vendorId}"));
        assertTrue(xml.contains("o.id = #{q.outletId}"));
        assertTrue(xml.contains("WHERE outlet_id = #{q.outletId}"));
    }

    @Test
    void priceUpdateSqlIsScopedToProductVendorAndOutlet() throws Exception {
        Method method = List.of(StockListMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals("updatePrice"))
                .findFirst()
                .orElseThrow();
        String sql = String.join(" ", method.getAnnotation(Update.class).value());

        assertTrue(sql.contains("pp.product_id = #{productId}"));
        assertTrue(sql.contains("pp.outlet_id = #{outletId}"));
        assertTrue(sql.contains("o.vendor_id = #{vendorId}"));
    }
}
