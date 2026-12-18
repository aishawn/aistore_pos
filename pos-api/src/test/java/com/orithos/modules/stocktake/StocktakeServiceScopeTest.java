package com.orithos.modules.stocktake;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.OutletMapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StocktakeServiceScopeTest {

    private static final long STOCKTAKE_ID = 12L;
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long PRODUCT_ID = 41L;

    private StocktakeMapper mapper;
    private OutletMapper outletMapper;
    private ProductMapper productMapper;
    private StocktakeService service;

    @BeforeEach
    void setUp() {
        mapper = mock(StocktakeMapper.class);
        outletMapper = mock(OutletMapper.class);
        productMapper = mock(ProductMapper.class);
        service = new StocktakeService(mapper, outletMapper, productMapper);
    }

    @Test
    void startExpressRejectsOutletFromAnotherVendor() {
        when(outletMapper.findByIdAndVendor(OUTLET_ID, VENDOR_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.startExpress(VENDOR_ID, OUTLET_ID));

        verify(mapper, never()).findInProgressExpress(anyLong());
    }

    @Test
    void getExpressDetailRejectsStocktakeOutsideTheCurrentOutlet() {
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> service.getExpressDetail(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID));

        verify(mapper, never()).findProductLinesForOutlet(anyLong(), anyLong(), anyLong());
        verify(outletMapper, never()).findByIdAndVendor(anyLong(), anyLong());
    }

    @Test
    void getExpressDetailUsesTheScopedProductLines() {
        Stocktake stocktake = stocktake();
        Outlet outlet = new Outlet();
        outlet.setId(OUTLET_ID);
        outlet.setVendorId(VENDOR_ID);
        outlet.setName("Demo outlet");
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(stocktake);
        when(outletMapper.findByIdAndVendor(OUTLET_ID, VENDOR_ID)).thenReturn(outlet);
        when(mapper.findProductLinesForOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID))
                .thenReturn(List.of());

        ExpressStocktakeDetail detail =
                service.getExpressDetail(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID);

        assertEquals("Demo outlet", detail.getOutletName());
        verify(mapper).findProductLinesForOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID);
        verify(mapper, never()).findProductLines(anyLong());
    }

    @Test
    void scanProductRejectsProductFromAnotherOutlet() {
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(stocktake());
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);
        ScanProductRequest request = new ScanProductRequest();
        request.setProductId(PRODUCT_ID);

        assertThrows(BusinessException.class,
                () -> service.scanProduct(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID, request));

        verify(mapper, never()).incrementActualCount(anyLong(), anyLong(), any());
    }

    @Test
    void scanProductUsesTheScopedFullProductForCostAndCaseQuantity() {
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(stocktake());
        Product product = new Product();
        product.setId(PRODUCT_ID);
        product.setStatus("ACTIVE");
        product.setCost(new BigDecimal("10.00"));
        product.setCaseQuantity(new BigDecimal("6"));
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(product);
        when(mapper.incrementActualCount(STOCKTAKE_ID, PRODUCT_ID, BigDecimal.ONE)).thenReturn(0);
        when(mapper.findInventoryQuantity(PRODUCT_ID, OUTLET_ID)).thenReturn(new BigDecimal("12"));
        Outlet outlet = new Outlet();
        outlet.setId(OUTLET_ID);
        outlet.setVendorId(VENDOR_ID);
        outlet.setName("Demo outlet");
        when(outletMapper.findByIdAndVendor(OUTLET_ID, VENDOR_ID)).thenReturn(outlet);
        when(mapper.findProductLinesForOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID))
                .thenReturn(List.of());
        ScanProductRequest request = new ScanProductRequest();
        request.setProductId(PRODUCT_ID);

        service.scanProduct(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID, request);

        ArgumentCaptor<StocktakeProduct> line = ArgumentCaptor.forClass(StocktakeProduct.class);
        verify(mapper).insertProduct(line.capture());
        assertEquals(new BigDecimal("10.00"), line.getValue().getCost());
        assertEquals(new BigDecimal("6"), line.getValue().getCaseQuantity());
        assertEquals(new BigDecimal("12"), line.getValue().getExpectedCount());
    }

    @Test
    void barcodeSearchUsesTheCurrentOutlet() {
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(stocktake());
        when(mapper.findProductByBarcodeForOutlet("123456", VENDOR_ID, OUTLET_ID)).thenReturn(null);
        when(mapper.searchProductsForOutlet("123456", VENDOR_ID, OUTLET_ID, 2)).thenReturn(List.of());
        ScanProductRequest request = new ScanProductRequest();
        request.setQuery("123456");

        assertThrows(BusinessException.class,
                () -> service.scanProduct(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID, request));

        verify(mapper).findProductByBarcodeForOutlet("123456", VENDOR_ID, OUTLET_ID);
        verify(mapper).searchProductsForOutlet("123456", VENDOR_ID, OUTLET_ID, 2);
    }

    @Test
    void productSearchUsesTheScopedQuery() {
        when(mapper.findByIdAndOutlet(STOCKTAKE_ID, VENDOR_ID, OUTLET_ID)).thenReturn(stocktake());
        when(mapper.searchProductsForOutlet("gin", VENDOR_ID, OUTLET_ID, 20)).thenReturn(List.of());

        service.searchProducts(VENDOR_ID, OUTLET_ID, STOCKTAKE_ID, " gin ");

        verify(mapper).searchProductsForOutlet("gin", VENDOR_ID, OUTLET_ID, 20);
        verify(mapper, never()).searchProducts(any(), anyInt());
    }

    @Test
    void stocktakeLookupSqlRequiresTheCurrentOutletAndVendor() throws Exception {
        Method method = List.of(StocktakeMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals("findByIdAndOutlet"))
                .findFirst()
                .orElseThrow();
        String sql = String.join(" ", method.getAnnotation(Select.class).value());

        assertTrue(sql.contains("s.outlet_id = #{outletId}"));
        assertTrue(sql.contains("o.vendor_id = #{vendorId}"));
    }

    @Test
    void stocktakeSearchAndLineSqlAreOutletScoped() throws Exception {
        String xml = new String(new ClassPathResource("mapper/StocktakeMapper.xml")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertTrue(xml.contains("id=\"findProductLinesForOutlet\""));
        assertTrue(xml.contains("id=\"searchProductsForOutlet\""));
        assertTrue(xml.contains("id=\"findProductByBarcodeForOutlet\""));
        assertTrue(xml.contains("o.vendor_id = #{vendorId}"));
        assertTrue(xml.contains("p.outlet_id = #{outletId}"));
    }

    private static Stocktake stocktake() {
        Stocktake stocktake = new Stocktake();
        stocktake.setId(STOCKTAKE_ID);
        stocktake.setOutletId(OUTLET_ID);
        stocktake.setStatus("IN_PROGRESS");
        stocktake.setType("EXPRESS");
        return stocktake;
    }
}
