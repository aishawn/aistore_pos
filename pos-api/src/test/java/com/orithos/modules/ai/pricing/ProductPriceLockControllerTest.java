package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProductPriceLockControllerTest {
    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void lockApiUsesAuthenticatedStoreAndRequiresPricingPermission() {
        PriceLockService locks = mock(PriceLockService.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        ProductPriceLockController controller = new ProductPriceLockController(locks, permissions);
        PriceLockService.PriceLock stored = new PriceLockService.PriceLock(
                55L, 87L, true, "Review", 7L, Instant.parse("2026-12-31T00:00:00Z"),
                Instant.parse("2027-01-05T00:00:00Z"));
        when(locks.get(1L, 87L, 55L)).thenReturn(stored);
        authenticate(7L, 1L, 87L);

        assertEquals(stored, controller.get(55L).data());
        verify(permissions).requirePermission("ai.price_suggestions");
        verify(locks).get(1L, 87L, 55L);

        Instant until = Instant.parse("2027-01-05T00:00:00Z");
        controller.set(55L, new ProductPriceLockController.LockRequest(true, "Review", until));
        verify(locks).set(1L, 87L, 55L, 7L, true, "Review", until);
        controller.unlock(55L);
        verify(locks).unlock(1L, 87L, 55L, 7L);

        doThrow(new BusinessException(40300, "Missing permission"))
                .when(permissions).requirePermission("ai.price_suggestions");
        assertEquals(40300, assertThrows(BusinessException.class, () -> controller.get(55L)).getCode());
    }

    @Test
    void unauthenticatedOrOutletlessCallerCannotTouchLocks() {
        PriceLockService locks = mock(PriceLockService.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        ProductPriceLockController controller = new ProductPriceLockController(locks, permissions);

        assertEquals(40100, assertThrows(BusinessException.class, () -> controller.get(55L)).getCode());
        authenticate(7L, 1L, null);
        assertEquals(40100, assertThrows(BusinessException.class, () -> controller.unlock(55L)).getCode());
        verifyNoInteractions(locks);
    }

    private static void authenticate(Long userId, Long vendorId, Long outletId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(userId, "owner", true, outletId, vendorId), null, List.of()));
    }
}
