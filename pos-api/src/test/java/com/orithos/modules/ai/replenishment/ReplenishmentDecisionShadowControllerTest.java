package com.orithos.modules.ai.replenishment;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.AuthUser;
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

class ReplenishmentDecisionShadowControllerTest {
    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void backfillAndReportAreAdminOnly() {
        ReplenishmentDecisionShadowService service = mock(ReplenishmentDecisionShadowService.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        ReplenishmentDecisionShadowController controller = new ReplenishmentDecisionShadowController(service, tenants);
        authenticate(false);
        assertEquals(40300, assertThrows(BusinessException.class, controller::backfill).getCode());
        assertEquals(40300, assertThrows(BusinessException.class, () -> controller.report(10)).getCode());
        verifyNoInteractions(service, tenants);
        authenticate(true);
        TenantContext tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of());
        when(tenants.fromSecurity()).thenReturn(tenant);
        controller.backfill();
        verify(service).backfillForOutlet(87L);
    }

    private static void authenticate(boolean admin) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(7L, admin ? "admin" : "clerk", admin, 1L, 2L), null, List.of()));
    }
}