package com.orithos.modules.kitchenscreen;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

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

class KitchenScreenScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private KitchenScreenMapper mapper;
    private PermissionAccess permissions;

    @BeforeEach
    void setUp() {
        mapper = mock(KitchenScreenMapper.class);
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
    void listUsesAuthenticatedOutletAndPermission() {
        when(mapper.findAll(OUTLET_ID)).thenReturn(List.of());

        new KitchenScreenController(mapper, permissions).list();

        verify(permissions).requirePermission("settings.view");
        verify(mapper).findAll(OUTLET_ID);
    }

    @Test
    void getUsesAuthenticatedOutletAndReturnsNotFoundForForeignId() {
        KitchenScreen screen = new KitchenScreen();
        screen.setId(42L);
        screen.setOutletId(OUTLET_ID);
        when(mapper.findById(42L, OUTLET_ID)).thenReturn(screen);
        when(mapper.findById(99L, OUTLET_ID)).thenReturn(null);
        KitchenScreenController controller = new KitchenScreenController(mapper, permissions);

        assertEquals(42L, controller.get(42L).data().getId());
        ResponseStatusException missing = assertThrows(ResponseStatusException.class,
                () -> controller.get(99L));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        verify(permissions, org.mockito.Mockito.times(2)).requirePermission("settings.view");
    }

    @Test
    void missingPermissionFailsBeforeMapperAccess() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("settings.view");
        KitchenScreenController controller = new KitchenScreenController(mapper, permissions);

        BusinessException list = assertThrows(BusinessException.class, controller::list);
        BusinessException get = assertThrows(BusinessException.class, () -> controller.get(42L));

        assertEquals(40300, list.getCode());
        assertEquals(40300, get.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void missingOutletFailsBeforeMapperAccess() {
        SecurityContextHolder.clearContext();
        KitchenScreenController controller = new KitchenScreenController(mapper, permissions);

        BusinessException list = assertThrows(BusinessException.class, controller::list);
        BusinessException get = assertThrows(BusinessException.class, () -> controller.get(42L));

        assertEquals(40100, list.getCode());
        assertEquals(40100, get.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void mapperSqlFiltersByOutlet() throws Exception {
        for (String methodName : List.of("findAll", "findById")) {
            Method method = List.of(KitchenScreenMapper.class.getDeclaredMethods()).stream()
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
            String sql = String.join(" ", method.getAnnotation(Select.class).value());
            assertTrue(sql.contains("outlet_id = #{outletId}"), methodName);
        }
    }
}
