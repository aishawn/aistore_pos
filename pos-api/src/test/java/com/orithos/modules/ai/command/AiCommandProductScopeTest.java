package com.orithos.modules.ai.command;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.replenishment.ReplenishmentWorkspaceService;
import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.modules.customer.CustomerDetail;
import com.orithos.modules.customer.CustomerService;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductPrice;
import com.orithos.modules.product.ProductService;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.orithos.modules.ai.command.AiCommandDtos.CommandItem;

class AiCommandProductScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long USER_ID = 11L;
    private static final long OUTLET_ID = 13L;

    private ProductMapper productMapper;
    private ProductService productService;
    private CustomerService customerService;
    private NativeAiReportQueryService nativeReports;
    private TenantContextFactory tenantContextFactory;
    private AiCommandRepository repository;
    private AiCommandService service;
    private TenantContext tenant;

    @BeforeEach
    void setUp() {
        productMapper = mock(ProductMapper.class);
        productService = mock(ProductService.class);
        customerService = mock(CustomerService.class);
        nativeReports = mock(NativeAiReportQueryService.class);
        tenantContextFactory = mock(TenantContextFactory.class);
        repository = mock(AiCommandRepository.class);
        service = new AiCommandService(
                repository,
                new ObjectMapper(),
                tenantContextFactory,
                productMapper,
                productService,
                customerService,
                mock(JdbcTemplate.class),
                nativeReports,
                mock(ReplenishmentWorkspaceService.class),
                mock(AiCommandParser.class),
                true,
                true);
        tenant = new TenantContext(VENDOR_ID, USER_ID, OUTLET_ID, List.of(OUTLET_ID), Set.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(USER_ID, "admin", true, OUTLET_ID, VENDOR_ID), null));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void priceChangeRejectsProductOutsideOutlet() {
        when(productMapper.findByIdAndOutlet(123L, VENDOR_ID, OUTLET_ID)).thenReturn(null);
        var parsed = parsed(AiCommandType.PREVIEW_PRICE_CHANGE,
                new CommandItem(123L, "Outside product", "price", "10.00", "11.00", "preview", "READY"));

        assertThrows(AiCommandService.StaleException.class,
                () -> service.execute(tenant, parsed, new ArrayList<>()));

        verify(productMapper, never()).findPricesForOutlet(123L, OUTLET_ID);
        verify(productMapper, never()).updatePriceById(any(), any());
        verify(productMapper, never()).updatePriceByIdForOutlet(any(), any(), any());
        verify(productMapper, never()).findById(123L);
    }

    @Test
    void priceChangeUsesOutletScopedPriceRows() {
        when(productMapper.findByIdAndOutlet(123L, VENDOR_ID, OUTLET_ID)).thenReturn(product(123L, "Product"));
        when(productMapper.findPricesForOutlet(123L, OUTLET_ID)).thenReturn(List.of(price("10.00")));
        when(productMapper.findDefaultPriceIdForOutlet(123L, OUTLET_ID)).thenReturn(55L);
        when(productMapper.updatePriceByIdForOutlet(eq(55L), eq(OUTLET_ID), eq(new BigDecimal("11.00"))))
                .thenReturn(1);
        var parsed = parsed(AiCommandType.PREVIEW_PRICE_CHANGE,
                new CommandItem(123L, "Product", "price", "10.00", "11.00", "preview", "READY"));
        List<String> writes = new ArrayList<>();

        service.execute(tenant, parsed, writes);

        assertEquals(List.of("price:123"), writes);
        verify(productMapper, never()).findPricesByProductId(123L);
        verify(productMapper, never()).findDefaultPriceId(123L);
        verify(productMapper, never()).updatePriceById(any(), any());
    }

    @Test
    void productRenameRejectsProductOutsideOutlet() {
        when(productMapper.findByIdAndOutlet(123L, VENDOR_ID, OUTLET_ID)).thenReturn(null);
        var parsed = parsed(AiCommandType.UPDATE_PRODUCT,
                new CommandItem(123L, "Outside product", "name", "Old", "New", "preview", "READY"));

        assertThrows(AiCommandService.StaleException.class,
                () -> service.execute(tenant, parsed, new ArrayList<>()));

        verify(productService, never()).update(any());
        verify(productMapper, never()).findById(123L);
    }

    @Test
    void productRenameUsesOutletScopedLookup() {
        Product product = product(123L, "Old");
        when(productMapper.findByIdAndOutlet(123L, VENDOR_ID, OUTLET_ID)).thenReturn(product);
        var parsed = parsed(AiCommandType.UPDATE_PRODUCT,
                new CommandItem(123L, "Product", "name", "Old", "New", "preview", "READY"));
        List<String> writes = new ArrayList<>();

        service.execute(tenant, parsed, writes);

        assertEquals("New", product.getName());
        assertEquals(List.of("product:123"), writes);
        verify(productService).update(product);
    }

    @Test
    void customerUpdateUsesOutletScopedDetail() {
        CustomerDetail detail = new CustomerDetail();
        detail.setId(44L);
        detail.setName("Old Customer");
        when(customerService.getDetail(44L)).thenReturn(detail);
        var parsed = parsed(AiCommandType.UPDATE_CUSTOMER,
                new CommandItem(44L, "Old Customer", "name", "Old Customer", "New Customer", "preview", "READY"));

        service.execute(tenant, parsed, new ArrayList<>());

        assertEquals("New Customer", detail.getName());
        verify(customerService).update(44L, detail);
    }

    @Test
    void parseRejectsModelSuppliedProductOutsideOutletBeforeStoringPreview() {
        when(tenantContextFactory.fromSecurity()).thenReturn(tenant);
        when(nativeReports.searchProducts(eq(tenant), eq("Outside product"), eq(3)))
                .thenReturn(new NativeAiReportQueryService.ProductSearchResult(
                        List.of(Map.of("id", 123L, "name", "Outside product")), null));
        when(productMapper.findByIdAndOutlet(123L, VENDOR_ID, OUTLET_ID)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.parse(
                new AiCommandDtos.ParseRequest("把 Outside product 的显示名称改成 New", null, "test")));

        assertEquals(40422, error.getCode());
        verifyNoInteractions(repository);
    }

    private static AiCommandService.Parsed parsed(AiCommandType type, CommandItem... items) {
        return new AiCommandService.Parsed(type, BigDecimal.ONE, "preview", List.of(items), Map.of(), List.of());
    }

    private static Product product(long id, String name) {
        Product product = new Product();
        product.setId(id);
        product.setOutletId(OUTLET_ID);
        product.setName(name);
        return product;
    }

    private static ProductPrice price(String value) {
        ProductPrice price = new ProductPrice();
        price.setId(55L);
        price.setProductId(123L);
        price.setQuantity(BigDecimal.ONE);
        price.setPrice(new BigDecimal(value));
        return price;
    }
}
