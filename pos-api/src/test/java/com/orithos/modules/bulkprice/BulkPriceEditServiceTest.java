package com.orithos.modules.bulkprice;

import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.modules.bulkprice.mapper.BulkPriceEditMapper;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductRevisionService;
import com.orithos.modules.product.mapper.ProductMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BulkPriceEditServiceTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long PRODUCT_ID = 11L;

    private BulkPriceEditMapper mapper;
    private ProductMapper productMapper;
    private ProductRevisionService revisions;
    private BulkPriceEditService service;

    @BeforeEach
    void setUp() {
        mapper = mock(BulkPriceEditMapper.class);
        productMapper = mock(ProductMapper.class);
        revisions = mock(ProductRevisionService.class);
        service = new BulkPriceEditService(mapper, productMapper, revisions);
    }

    @Test
    void pageLoadsPriceBreaksForTheScopedOutlet() {
        BulkPriceEditQuery query = new BulkPriceEditQuery();
        query.setVendorId(VENDOR_ID);
        query.setOutletId(OUTLET_ID);
        BulkPriceEditRow row = new BulkPriceEditRow();
        row.setProductId(PRODUCT_ID);
        row.setProductName("Example Gin");
        when(mapper.page(query)).thenReturn(List.of(row));
        when(mapper.count(query)).thenReturn(1L);
        BulkPriceEditMapper.PriceRow price = priceRow(100L, PRODUCT_ID, "1", "25.00");
        when(mapper.listPrices(List.of(PRODUCT_ID), OUTLET_ID)).thenReturn(List.of(price));

        PageResult<BulkPriceEditRow> result = service.page(query);

        assertEquals(1, result.items().get(0).getPrices().size());
        assertEquals(new BigDecimal("25.00"), result.items().get(0).getPrices().get(0).getPrice());
        verify(mapper).listPrices(List.of(PRODUCT_ID), OUTLET_ID);
    }

    @Test
    void updateRejectsProductsOutsideTheScopedOutlet() {
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.upsertPrice(
                VENDOR_ID, OUTLET_ID, PRODUCT_ID, BigDecimal.ONE, new BigDecimal("12.50"), null));

        verify(mapper, never()).insertPrice(any(), any(), any(), any());
        verify(mapper, never()).updatePrice(any(), any(), any(), any(), any());
        verify(revisions, never()).logPriceChanged(any(), any(), any(), any());
    }

    @Test
    void updatesTheSelectedPriceAndRecordsARevision() {
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findPriceById(100L, PRODUCT_ID, OUTLET_ID))
                .thenReturn(priceRow(100L, PRODUCT_ID, "1", "10.00"));
        when(mapper.updatePrice(100L, PRODUCT_ID, OUTLET_ID, BigDecimal.ONE, new BigDecimal("12.50")))
                .thenReturn(1);

        service.upsertPrice(VENDOR_ID, OUTLET_ID, PRODUCT_ID, BigDecimal.ONE,
                new BigDecimal("12.50"), 100L);

        verify(mapper).updatePrice(100L, PRODUCT_ID, OUTLET_ID, BigDecimal.ONE, new BigDecimal("12.50"));
        verify(revisions).logPriceChanged(PRODUCT_ID, BigDecimal.ONE,
                new BigDecimal("10.00"), new BigDecimal("12.50"));
    }

    @Test
    void insertsANewPriceWhenNoBreakExists() {
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findPriceByQuantity(PRODUCT_ID, OUTLET_ID, BigDecimal.ONE)).thenReturn(null);

        service.upsertPrice(VENDOR_ID, OUTLET_ID, PRODUCT_ID, BigDecimal.ONE,
                new BigDecimal("12.50"), null);

        verify(mapper).insertPrice(PRODUCT_ID, OUTLET_ID, BigDecimal.ONE, new BigDecimal("12.50"));
        verify(revisions).logPriceChanged(PRODUCT_ID, BigDecimal.ONE, null, new BigDecimal("12.50"));
    }

    @Test
    void rejectsAQuantityMismatchForASelectedPriceRow() {
        when(productMapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.findPriceById(100L, PRODUCT_ID, OUTLET_ID))
                .thenReturn(priceRow(100L, PRODUCT_ID, "2", "10.00"));

        assertThrows(BusinessException.class, () -> service.upsertPrice(
                VENDOR_ID, OUTLET_ID, PRODUCT_ID, BigDecimal.ONE, new BigDecimal("12.50"), 100L));

        verify(mapper, never()).updatePrice(eq(100L), eq(PRODUCT_ID), eq(OUTLET_ID), any(), any());
        verify(revisions, never()).logPriceChanged(any(), any(), any(), any());
    }

    private static BulkPriceEditMapper.PriceRow priceRow(Long id, Long productId, String quantity, String price) {
        BulkPriceEditMapper.PriceRow row = new BulkPriceEditMapper.PriceRow();
        row.setPriceId(id);
        row.setProductId(productId);
        row.setQuantity(new BigDecimal(quantity));
        row.setPrice(new BigDecimal(price));
        return row;
    }
}
