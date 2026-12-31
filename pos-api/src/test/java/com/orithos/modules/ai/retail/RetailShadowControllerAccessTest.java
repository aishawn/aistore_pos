package com.orithos.modules.ai.retail;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RetailShadowControllerAccessTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void nonAdminCannotReadThePlatformBenchmark() {
        RetailShadowService service = mock(RetailShadowService.class);
        AiReplenishmentDraftService drafts = mock(AiReplenishmentDraftService.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        RetailShadowController controller = new RetailShadowController(service, drafts, tenants, permissions);
        authenticate(false);

        BusinessException error = assertThrows(BusinessException.class, () -> controller.shadow(false));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(service, drafts, tenants, permissions);
    }

    @Test
    void adminStillReadsThePlatformBenchmark() {
        RetailShadowService service = mock(RetailShadowService.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        RetailShadowController controller = new RetailShadowController(service, mock(AiReplenishmentDraftService.class), tenants, permissions);
        authenticate(true);
        when(tenants.fromSecurity()).thenReturn(new TenantContext(2L, 7L, 1L, List.of(1L), Set.of()));

        controller.shadow(false);

        verify(permissions).requirePermission("stock.replenishment");
        verify(service).snapshot(2L, 1L, false);
    }

    @Test
    void nonAdminCannotReadTheHandoffPreview() {
        RetailShadowService service = mock(RetailShadowService.class);
        RetailShadowController controller = new RetailShadowController(service,
                mock(AiReplenishmentDraftService.class), mock(TenantContextFactory.class), mock(PermissionAccess.class));
        authenticate(false);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.replenishmentHandoffPreview("rec_1"));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(service);
    }

    @Test
    void adminReadsTheHandoffPreview() {
        RetailShadowService service = mock(RetailShadowService.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        RetailShadowController controller = new RetailShadowController(service,
                mock(AiReplenishmentDraftService.class), tenants, permissions);
        authenticate(true);
        when(tenants.fromSecurity()).thenReturn(new TenantContext(2L, 7L, 1L, List.of(1L), Set.of()));

        controller.replenishmentHandoffPreview("rec_1");

        verify(permissions).requirePermission("stock.replenishment");
        verify(service).handoffPreview(2L, 1L, "rec_1");
    }

    private static void authenticate(boolean admin) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(7L, admin ? "admin" : "clerk", admin, 1L, 2L), null, List.of()));
    }
}
