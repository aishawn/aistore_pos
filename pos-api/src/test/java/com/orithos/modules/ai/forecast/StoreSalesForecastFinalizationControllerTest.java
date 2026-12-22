package com.orithos.modules.ai.forecast;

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

class StoreSalesForecastFinalizationControllerTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void onlyAdminsCanTriggerTheRepairPathAndAForcedRunIsLabelledRevision() {
        StoreSalesForecastFinalizationService service = mock(StoreSalesForecastFinalizationService.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        StoreSalesForecastFinalizationController controller =
                new StoreSalesForecastFinalizationController(service, tenants);
        authenticate(false);
        assertEquals(40300, assertThrows(BusinessException.class,
                () -> controller.publish(false)).getCode());
        verifyNoInteractions(service, tenants);

        authenticate(true);
        TenantContext tenant = new TenantContext(42L, 7L, 3L, List.of(3L), Set.of());
        when(tenants.fromSecurity()).thenReturn(tenant);
        when(service.finalizeDaily(tenant, "MANUAL_REVISION", "user:7", true))
                .thenReturn(List.of(new StoreSalesForecastFinalizationService.HorizonResult(
                        7, "CREATED", null, java.time.LocalDate.of(2026, 12, 23))));
        assertEquals("CREATED", controller.publish(true).data().getFirst().outcome());
        verify(service).finalizeDaily(tenant, "MANUAL_REVISION", "user:7", true);
    }

    private static void authenticate(boolean admin) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(7L, admin ? "admin" : "clerk", admin, 1L, 2L), null, List.of()));
    }
}
