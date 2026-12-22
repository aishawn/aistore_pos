package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StoreSalesForecastExplanationControllerTest {
    private static final TenantContext TENANT = new TenantContext(55L, 9L, 87L, List.of(87L), Set.of());

    @Test
    void explanationUsesReportingPermissionAndParsesTheSelectedDate() {
        var service = mock(StoreSalesForecastExplanationService.class);
        var tenantFactory = mock(TenantContextFactory.class);
        var permissions = mock(PermissionAccess.class);
        var expected = mock(StoreSalesForecastExplanationDtos.Response.class);
        when(tenantFactory.fromSecurity()).thenReturn(TENANT);
        when(service.explain(TENANT, 28, LocalDate.of(2027, 1, 12))).thenReturn(expected);
        var controller = new StoreSalesForecastExplanationController(service, tenantFactory, permissions);

        var result = controller.explanation(28, "2027-01-12");

        assertSame(expected, result.data());
        verify(permissions).requirePermission("reports.dashboard");
        verify(service).explain(TENANT, 28, LocalDate.of(2027, 1, 12));
    }

    @Test
    void invalidDateIsRejectedBeforeAnyProviderCall() {
        var service = mock(StoreSalesForecastExplanationService.class);
        var tenantFactory = mock(TenantContextFactory.class);
        var permissions = mock(PermissionAccess.class);
        var controller = new StoreSalesForecastExplanationController(service, tenantFactory, permissions);

        assertThrows(BusinessException.class, () -> controller.explanation(7, "24/12/2026"));
        verify(permissions).requirePermission("reports.dashboard");
        verifyNoInteractions(service);
        verifyNoInteractions(tenantFactory);
    }
}
