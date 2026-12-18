package com.orithos.modules.utility;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FuturePriceCostScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private FuturePriceMapper priceMapper;
    private FutureCostMapper costMapper;
    private PermissionAccess permissions;

    @BeforeEach
    void setUp() {
        priceMapper = mock(FuturePriceMapper.class);
        costMapper = mock(FutureCostMapper.class);
        permissions = mock(PermissionAccess.class);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "viewer", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsRequireProductViewPermissionAndUseTheAuthenticatedOutlet() {
        when(priceMapper.page(99L, OUTLET_ID, 20, 0)).thenReturn(List.of());
        when(priceMapper.count(99L, OUTLET_ID)).thenReturn(0L);
        when(costMapper.page(99L, OUTLET_ID, 20, 0)).thenReturn(List.of());
        when(costMapper.count(99L, OUTLET_ID)).thenReturn(0L);

        new FuturePriceController(priceMapper, permissions).list(99L, 1, 20);
        new FutureCostController(costMapper, permissions).list(99L, 1, 20);

        verify(permissions, org.mockito.Mockito.times(2)).requirePermission("stock.products.view");
        verify(priceMapper).page(99L, OUTLET_ID, 20, 0);
        verify(priceMapper).count(99L, OUTLET_ID);
        verify(costMapper).page(99L, OUTLET_ID, 20, 0);
        verify(costMapper).count(99L, OUTLET_ID);
    }

    @Test
    void listsClampPageAndSize() {
        when(priceMapper.page(null, OUTLET_ID, 200, 0)).thenReturn(List.of());
        when(priceMapper.count(null, OUTLET_ID)).thenReturn(0L);
        when(costMapper.page(null, OUTLET_ID, 200, 0)).thenReturn(List.of());
        when(costMapper.count(null, OUTLET_ID)).thenReturn(0L);

        new FuturePriceController(priceMapper, permissions).list(null, 0, 1000);
        new FutureCostController(costMapper, permissions).list(null, 0, 1000);

        verify(priceMapper).page(null, OUTLET_ID, 200, 0);
        verify(costMapper).page(null, OUTLET_ID, 200, 0);
    }

    @Test
    void listsFailBeforeQueryingWhenPermissionIsMissing() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("stock.products.view");

        BusinessException price = assertThrows(BusinessException.class,
                () -> new FuturePriceController(priceMapper, permissions).list(null, 1, 20));
        BusinessException cost = assertThrows(BusinessException.class,
                () -> new FutureCostController(costMapper, permissions).list(null, 1, 20));

        assertEquals(40300, price.getCode());
        assertEquals(40300, cost.getCode());
        verifyNoInteractions(priceMapper);
        verifyNoInteractions(costMapper);
    }

    @Test
    void listsRequireAuthenticatedVendorAndOutlet() {
        SecurityContextHolder.clearContext();

        BusinessException price = assertThrows(BusinessException.class,
                () -> new FuturePriceController(priceMapper, permissions).list(null, 1, 20));
        BusinessException cost = assertThrows(BusinessException.class,
                () -> new FutureCostController(costMapper, permissions).list(null, 1, 20));

        assertEquals(40100, price.getCode());
        assertEquals(40100, cost.getCode());
        verifyNoInteractions(priceMapper);
        verifyNoInteractions(costMapper);
    }

    @Test
    void mapperSqlFiltersByOutlet() throws Exception {
        for (Class<?> mapper : List.of(FuturePriceMapper.class, FutureCostMapper.class)) {
            for (String methodName : List.of("page", "count")) {
                Method method = List.of(mapper.getDeclaredMethods()).stream()
                        .filter(candidate -> candidate.getName().equals(methodName))
                        .findFirst()
                        .orElseThrow();
                String sql = String.join(" ", method.getAnnotation(Select.class).value());
                assertTrue(sql.contains("outlet_id = #{outletId}"), mapper.getSimpleName() + "." + methodName);
                assertTrue(sql.contains("productId != null"), mapper.getSimpleName() + "." + methodName);
                assertTrue(!sql.contains("IS NULL"), mapper.getSimpleName() + "." + methodName);
            }
        }
    }
}
