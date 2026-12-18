package com.orithos.modules.report;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportDashboardReadScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
    private final ReportMapper reportMapper = mock(ReportMapper.class);
    private final ReportQueryService reportQueryService = mock(ReportQueryService.class);
    private final ShopfrontPurchaseReportService purchaseReportService =
            mock(ShopfrontPurchaseReportService.class);
    private final TenantContextFactory tenantContextFactory = mock(TenantContextFactory.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);
    private final ProfitLeakService profitLeakService = mock(ProfitLeakService.class);

    private ReportController controller() {
        return new ReportController(redis, reportMapper, reportQueryService, purchaseReportService,
                tenantContextFactory, permissions, profitLeakService);
    }

    private void authenticateTenant() {
        when(tenantContextFactory.fromSecurity()).thenReturn(
                new TenantContext(VENDOR_ID, 42L, OUTLET_ID, List.of(OUTLET_ID), Set.of()));
        when(reportQueryService.today(VENDOR_ID)).thenReturn(TODAY);
    }

    @Test
    void dashboardReportsUseCurrentOutletAndRequirePermission() {
        authenticateTenant();
        when(reportQueryService.dailySales(OUTLET_ID, TODAY)).thenReturn(null);
        when(reportQueryService.weeklySales(OUTLET_ID, TODAY)).thenReturn(List.of());
        when(reportQueryService.lastWeekSales(OUTLET_ID, TODAY)).thenReturn(null);
        when(reportQueryService.lastMonthSales(OUTLET_ID, TODAY)).thenReturn(null);
        when(reportQueryService.thisMonthSales(OUTLET_ID, TODAY)).thenReturn(List.of());
        ReportController controller = controller();

        controller.dailySales();
        controller.weeklySales();
        controller.lastWeekSales();
        controller.lastMonthSales();
        controller.thisMonthSales();

        verify(permissions, org.mockito.Mockito.times(5)).requirePermission("reports.dashboard");
        verify(reportQueryService).dailySales(OUTLET_ID, TODAY);
        verify(reportQueryService).weeklySales(OUTLET_ID, TODAY);
        verify(reportQueryService).lastWeekSales(OUTLET_ID, TODAY);
        verify(reportQueryService).lastMonthSales(OUTLET_ID, TODAY);
        verify(reportQueryService).thisMonthSales(OUTLET_ID, TODAY);
    }

    @Test
    void dashboardReportsFailBeforeTenantLookupWhenPermissionIsMissing() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("reports.dashboard");
        ReportController controller = controller();

        assertEquals(40300, assertThrows(BusinessException.class, controller::dailySales).getCode());
        assertEquals(40300, assertThrows(BusinessException.class, controller::weeklySales).getCode());
        assertEquals(40300, assertThrows(BusinessException.class, controller::lastWeekSales).getCode());
        assertEquals(40300, assertThrows(BusinessException.class, controller::lastMonthSales).getCode());
        assertEquals(40300, assertThrows(BusinessException.class, controller::thisMonthSales).getCode());
        verifyNoInteractions(tenantContextFactory, reportQueryService, reportMapper,
                profitLeakService);
    }
}
