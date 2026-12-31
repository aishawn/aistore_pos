package com.orithos.modules.product;

import com.orithos.modules.product.mapper.ProductCompetitionPriceMapper;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductControllerWebhookTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long PRODUCT_ID = 41L;

    private ProductMapper mapper;
    private ProductService productService;
    private PosApiWebhookService webhooks;
    private ProductController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        productService = mock(ProductService.class);
        webhooks = mock(PosApiWebhookService.class);
        controller = new ProductController(mapper, productService,
                mock(ProductCompetitionPriceMapper.class), mock(ProductImportService.class),
                mock(ProductActivityService.class), mock(ProductCostLedger.class), webhooks,
                mock(com.orithos.modules.ai.pricing.PriceSuggestionService.class));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void createPublishesProductCreated() {
        Product input = new Product();
        Product created = product(PRODUCT_ID, "Test Gin", "ACTIVE");
        when(productService.create(input)).thenReturn(created);

        controller.create(input);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("product.created"), payload.capture());
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(PRODUCT_ID, body.get("id"));
        assertEquals("Test Gin", body.get("name"));
        assertEquals("ACTIVE", body.get("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updatePublishesProductUpdated() {
        Product input = new Product();
        Product saved = product(PRODUCT_ID, "Test Gin Real", "ACTIVE");
        when(productService.update(any(Product.class))).thenReturn(saved);

        controller.update(PRODUCT_ID, input);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("product.updated"), payload.capture());
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals("Test Gin Real", body.get("name"));
    }

    @Test
    void deletePublishesProductDeleted() {
        controller.delete(PRODUCT_ID);

        verify(productService).delete(PRODUCT_ID);
        verify(webhooks).publish(VENDOR_ID, "product.deleted", Map.of("id", PRODUCT_ID));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inventoryAdjustmentPublishesInventoryAdjusted() {
        ProductInventory inventory = new ProductInventory();
        inventory.setOutletId(OUTLET_ID);
        inventory.setQuantity(BigDecimal.TEN);
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.adjustInventoryForVendor(PRODUCT_ID, VENDOR_ID, OUTLET_ID, BigDecimal.ONE)).thenReturn(1);
        when(mapper.findInventoryByProductIdForOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID))
                .thenReturn(List.of(inventory));

        controller.adjustInventory(PRODUCT_ID,
                new ProductController.AdjustInventoryRequest(OUTLET_ID, BigDecimal.ONE));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("inventory.adjusted"), payload.capture());
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(PRODUCT_ID, body.get("productId"));
        assertEquals(OUTLET_ID, body.get("outletId"));
        assertEquals(BigDecimal.ONE, body.get("delta"));
        assertEquals(List.of(inventory), body.get("inventory"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inventoryReplacementPublishesInventoryReplaced() {
        ProductInventory inventory = new ProductInventory();
        inventory.setOutletId(OUTLET_ID);
        inventory.setQuantity(BigDecimal.TEN);
        when(mapper.findByIdAndOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID)).thenReturn(new Product());
        when(mapper.upsertInventoryForVendor(org.mockito.ArgumentMatchers.eq(PRODUCT_ID),
                org.mockito.ArgumentMatchers.eq(VENDOR_ID),
                org.mockito.ArgumentMatchers.any(ProductInventory.class))).thenReturn(1);
        when(mapper.findInventoryByProductIdForOutlet(PRODUCT_ID, VENDOR_ID, OUTLET_ID))
                .thenReturn(List.of(inventory));

        controller.setInventory(PRODUCT_ID,
                new ProductController.SetInventoryRequest(List.of(
                        new ProductController.InventoryRow(OUTLET_ID, BigDecimal.TEN,
                                null, null, null, null, null))));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("inventory.replaced"), payload.capture());
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(PRODUCT_ID, body.get("productId"));
        assertEquals(List.of(inventory), body.get("inventory"));
    }

    private static Product product(long id, String name, String status) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setStatus(status);
        return product;
    }
}
