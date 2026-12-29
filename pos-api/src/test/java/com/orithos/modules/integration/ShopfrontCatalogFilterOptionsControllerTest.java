package com.orithos.modules.integration;

import com.orithos.modules.product.ProductFilterOption;
import com.orithos.modules.product.mapper.ProductMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopfrontCatalogFilterOptionsControllerTest {

    @Test
    void readbackUsesMappedOutletAndConfirmedCatalogueRestriction() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ProductMapper mapper = mock(ProductMapper.class);
        when(jdbc.queryForList(contains("SELECT outlet_id, enabled FROM shopfront_store_mapping"), eq("skr")))
                .thenReturn(List.of(Map.of("outlet_id", "87", "enabled", true)));
        when(jdbc.queryForList(contains("SELECT vendor_id FROM outlet"), eq(87L)))
                .thenReturn(List.of(Map.of("vendor_id", 55L)));
        ProductFilterOption tag = new ProductFilterOption();
        tag.setId("21");
        tag.setName("YOUNG HENRYS NEWTOWNER ");
        tag.setProductCount(4);
        when(mapper.outletHasConfirmedCatalogue(55L, 87L)).thenReturn(true);
        when(mapper.listTagFilterOptions(55L, 87L, true)).thenReturn(List.of(tag));
        when(mapper.listBrandFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listCategoryFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listFamilyFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listSupplierFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listTypeFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listTaxRateFilterOptions(55L, 87L, true)).thenReturn(List.of());
        when(mapper.listCostTaxRateFilterOptions(55L, 87L, true)).thenReturn(List.of());

        var controller = new ShopfrontCatalogFilterOptionsController(jdbc, mapper, "token", true);
        var response = controller.catalogFilterOptions("token", "skr");

        assertEquals(1, response.data().getTags().size());
        assertEquals("YOUNG HENRYS NEWTOWNER ", response.data().getTags().get(0).getName());
        assertEquals(4, response.data().getTags().get(0).getProductCount());
        verify(mapper).outletHasConfirmedCatalogue(55L, 87L);
        verify(mapper).listTagFilterOptions(55L, 87L, true);
        verify(mapper).listSupplierFilterOptions(55L, 87L, true);
        verify(mapper).listTaxRateFilterOptions(55L, 87L, true);
        verify(mapper).listCostTaxRateFilterOptions(55L, 87L, true);
    }

    @Test
    void readbackRejectsUnauthorizedOrDisabledIntegration() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ProductMapper mapper = mock(ProductMapper.class);
        var controller = new ShopfrontCatalogFilterOptionsController(jdbc, mapper, "token", true);
        assertThrows(AccessDeniedException.class, () -> controller.catalogFilterOptions("wrong", "skr"));
        var disabled = new ShopfrontCatalogFilterOptionsController(jdbc, mapper, "token", false);
        assertThrows(AccessDeniedException.class, () -> disabled.catalogFilterOptions("token", "skr"));
        verify(jdbc, never()).queryForList(anyString(), eq("skr"));
        verify(mapper, never()).outletHasConfirmedCatalogue(anyLong(), anyLong());
    }

    @Test
    void readbackRejectsUnmappedStore() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ProductMapper mapper = mock(ProductMapper.class);
        when(jdbc.queryForList(contains("SELECT outlet_id, enabled FROM shopfront_store_mapping"), eq("missing")))
                .thenReturn(List.of());
        var controller = new ShopfrontCatalogFilterOptionsController(jdbc, mapper, "token", true);
        var error = assertThrows(ResponseStatusException.class,
                () -> controller.catalogFilterOptions("token", "missing"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(mapper, never()).outletHasConfirmedCatalogue(anyLong(), anyLong());
    }

    private static long anyLong() {
        return org.mockito.ArgumentMatchers.anyLong();
    }
}
