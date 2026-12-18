package com.orithos.modules.classification;

import com.orithos.modules.classification.mapper.ClassificationMapper;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.security.AuthUser;
import com.orithos.common.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClassificationServiceTest {

    private ClassificationMapper mapper;
    private ProductMapper productMapper;
    private ClassificationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(ClassificationMapper.class);
        productMapper = mock(ProductMapper.class);
        service = new ClassificationService(mapper, productMapper);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(1L, "staff", true, 3L, 7L), null));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listSetsTypeAndZeroPerformanceWhenNoSales() {
        Classification row = new Classification();
        row.setId(13L);
        row.setName("GROCERIES");
        row.setProductCount(79);
        when(mapper.list(eq(ClassificationType.CATEGORY), isNull(), eq(3L))).thenReturn(List.of(row));
        when(mapper.categorySalesByDay(eq(List.of(13L)), eq(3L), any(), any())).thenReturn(List.of());

        List<Classification> items = service.list("category", null);

        assertEquals(1, items.size());
        assertEquals("category", items.get(0).getType());
        assertNotNull(items.get(0).getPerformance30d());
        assertEquals(30, items.get(0).getPerformance30d().size());
        assertEquals(0, items.get(0).getPerformance30d().get(0).compareTo(BigDecimal.ZERO.setScale(2)));
    }

    @Test
    void listSurvivesPerformanceQueryFailure() {
        Classification row = new Classification();
        row.setId(18L);
        row.setName("BAKERY");
        when(mapper.list(eq(ClassificationType.CATEGORY), isNull(), eq(3L))).thenReturn(List.of(row));
        when(mapper.categorySalesByDay(eq(List.of(18L)), eq(3L), any(), any()))
                .thenThrow(new RuntimeException("boom"));

        List<Classification> items = service.list("category", null);

        assertEquals(1, items.size());
        assertEquals("BAKERY", items.get(0).getName());
        assertNotNull(items.get(0).getPerformance30d());
        assertEquals(30, items.get(0).getPerformance30d().size());
    }

    @Test
    void createPersistsOutletScopedRow() {
        when(mapper.insert(eq("brand"), any(Classification.class), eq(3L))).thenAnswer(invocation -> {
            Classification c = invocation.getArgument(1);
            c.setId(99L);
            return 1;
        });

        Classification body = new Classification();
        body.setName("  Local Brand  ");
        Classification created = service.create("brand", body);

        assertEquals(99L, created.getId());
        assertEquals("Local Brand", created.getName());
        assertEquals("brand", created.getType());
        assertEquals(0, created.getProductCount());
        verify(mapper).insert(eq("brand"), any(Classification.class), eq(3L));
    }

    @Test
    void deleteRequiresNoLinkedProducts() {
        Classification existing = new Classification();
        existing.setId(5L);
        existing.setName("BAKERY");
        when(mapper.findVisible(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(existing);
        when(mapper.countProducts(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(0);
        when(mapper.softDelete("category", 5L, 3L)).thenReturn(1);

        service.delete("category", 5L);

        verify(mapper).softDelete("category", 5L, 3L);
        verify(mapper, never()).softDeleteById("category", 5L);
    }

    @Test
    void updateUsesCurrentOutletScope() {
        Classification existing = new Classification();
        existing.setId(5L);
        existing.setName("BAKERY");
        when(mapper.findVisible(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(existing);
        when(mapper.update(eq("category"), any(Classification.class), eq(3L))).thenReturn(1);
        when(mapper.countProducts(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(2);

        Classification body = new Classification();
        body.setName("Bakery");
        service.update("category", 5L, body);

        verify(mapper).update(eq("category"), eq(existing), eq(3L));
        verify(mapper, never()).updateById(any(), any());
        assertEquals("Bakery", existing.getName());
        assertEquals(2, existing.getProductCount());
    }

    @Test
    void updateRejectsClassificationOwnedByAnotherOutlet() {
        Classification existing = new Classification();
        existing.setId(5L);
        existing.setName("BAKERY");
        when(mapper.findVisible(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(existing);
        when(mapper.update(eq("category"), any(Classification.class), eq(3L))).thenReturn(0);

        Classification body = new Classification();
        body.setName("Bakery");
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.update("category", 5L, body));

        assertEquals(40401, error.getCode());
        verify(mapper, never()).updateById(any(), any());
    }

    @Test
    void deleteRejectsClassificationOwnedByAnotherOutlet() {
        Classification existing = new Classification();
        existing.setId(5L);
        existing.setName("BAKERY");
        when(mapper.findVisible(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(existing);
        when(mapper.countProducts(ClassificationType.CATEGORY, 5L, 3L)).thenReturn(0);
        when(mapper.softDelete("category", 5L, 3L)).thenReturn(0);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.delete("category", 5L));

        assertEquals(40401, error.getCode());
        verify(mapper, never()).softDeleteById(any(), any());
    }

    @Test
    void setProductsRejectsProductFromAnotherOutlet() {
        Classification existing = new Classification();
        existing.setId(5L);
        when(mapper.findVisible(ClassificationType.BRAND, 5L, 3L)).thenReturn(existing);
        when(productMapper.countActiveProductsForOutlet(List.of(42L), 3L)).thenReturn(0L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.setProducts("brand", 5L, List.of(42L)));

        assertEquals(40410, error.getCode());
        verify(productMapper, never()).clearBrandAssignment(5L, 3L);
        verify(productMapper, never()).assignBrandProducts(5L, List.of(42L), 3L);
    }

    @Test
    void setProductsScopesBrandAssignmentToCurrentOutlet() {
        Classification existing = new Classification();
        existing.setId(5L);
        when(mapper.findVisible(ClassificationType.BRAND, 5L, 3L)).thenReturn(existing);
        when(productMapper.countActiveProductsForOutlet(List.of(42L), 3L)).thenReturn(1L);

        service.setProducts("brand", 5L, List.of(42L));

        verify(productMapper).clearBrandAssignment(5L, 3L);
        verify(productMapper).assignBrandProducts(5L, List.of(42L), 3L);
    }

    @Test
    void setProductsScopesTagAssignmentToCurrentOutlet() {
        Classification existing = new Classification();
        existing.setId(6L);
        when(mapper.findVisible(ClassificationType.TAG, 6L, 3L)).thenReturn(existing);
        when(productMapper.countActiveProductsForOutlet(List.of(42L), 3L)).thenReturn(1L);

        service.setProducts("tag", 6L, List.of(42L));

        verify(productMapper).clearTagAssignment(6L, 3L);
        verify(productMapper).assignTagProducts(6L, List.of(42L), 3L);
    }
}
