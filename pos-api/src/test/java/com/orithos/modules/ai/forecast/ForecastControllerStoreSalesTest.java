package com.orithos.modules.ai.forecast;

import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ForecastControllerStoreSalesTest {
    private static final TenantContext TENANT = new TenantContext(42L, 7L, 3L, List.of(3L), Set.of());

    @Test
    void storeOutlookUsesReportingPermissionAndDoesNotCallPerProductModel() {
        ForecastService productService = mock(ForecastService.class);
        StoreSalesForecastService storeSalesService = mock(StoreSalesForecastService.class);
        TenantContextFactory tenantFactory = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        StoreSalesForecastDtos.Response expected = mock(StoreSalesForecastDtos.Response.class);
        when(tenantFactory.fromSecurity()).thenReturn(TENANT);
        when(storeSalesService.forecast(TENANT, 28)).thenReturn(expected);
        ForecastController controller = new ForecastController(
                productService, storeSalesService, tenantFactory, permissions);

        var result = controller.storeSales(28);

        assertSame(expected, result.data());
        verify(permissions).requirePermission("reports.dashboard");
        verify(storeSalesService).forecast(TENANT, 28);
        verify(productService, never()).forecast(TENANT, 28);
        verifyNoInteractions(productService);
    }

    @Test
    void storeBacktestUsesReportingPermissionAndReturnsTheReadOnlySeries() {
        ForecastService productService = mock(ForecastService.class);
        StoreSalesForecastService storeSalesService = mock(StoreSalesForecastService.class);
        TenantContextFactory tenantFactory = mock(TenantContextFactory.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        StoreSalesForecastDtos.BacktestHistory expected = mock(StoreSalesForecastDtos.BacktestHistory.class);
        when(tenantFactory.fromSecurity()).thenReturn(TENANT);
        when(storeSalesService.backtestHistory(TENANT, 7)).thenReturn(expected);
        ForecastController controller = new ForecastController(
                productService, storeSalesService, tenantFactory, permissions);

        var result = controller.storeSalesBacktest(7);

        assertSame(expected, result.data());
        verify(permissions).requirePermission("reports.dashboard");
        verify(storeSalesService).backtestHistory(TENANT, 7);
        verifyNoInteractions(productService);
    }
}
