package com.orithos.modules.analytics;

import com.orithos.common.BusinessException;
import com.orithos.common.ApiResult;
import com.orithos.modules.auth.OutletAccessService;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.user.UserService;
import com.orithos.modules.user.entity.User;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AnalyticsControllerTest {
    private final AnalyticsQueryService analytics = mock(AnalyticsQueryService.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);
    private final OutletAccessService outletAccess = mock(OutletAccessService.class);
    private final UserService users = mock(UserService.class);
    private final AnalyticsController controller =
            new AnalyticsController(analytics, permissions, outletAccess, users);

    @BeforeEach
    void allowOutlets() {
        when(users.require(42L)).thenReturn(mock(User.class));
        when(outletAccess.listOperableOutlets(any(User.class), eq(7L)))
                .thenReturn(List.of(outlet(70L), outlet(71L)));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void scopeIsReadFromAuthenticatedPrincipalOnly() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        when(analytics.overview(7L, 70L, from, to, true)).thenReturn(null);

        controller.overview(from, to, "previous_period", null);

        verify(permissions).requirePermission("reports.dashboard");
        verify(analytics).overview(7L, 70L, from, to, true);
    }

    @Test
    void permissionIsCheckedBeforeAnyQuery() {
        authenticate(7L, 70L);
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("reports.dashboard");

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "none", null));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(analytics);
    }

    @Test
    void insightEnvelopeUsesTheSameAuthenticatedScopeAndPermission() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        when(analytics.insightOverview(7L, 70L, from, to, true)).thenReturn(null);

        controller.insightOverview(from, to, "previous_period", null);

        verify(permissions).requirePermission("reports.dashboard");
        verify(analytics).insightOverview(7L, 70L, from, to, true);
    }

    @Test
    void productIntelligenceUsesScopedOutletAndRequiresCostAccess() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        when(analytics.products(7L, 71L, from, to, 10)).thenReturn(null);

        controller.products(from, to, 71L);

        verify(permissions).requirePermission("reports.dashboard");
        verify(permissions).requirePermission("ai.report.cost");
        verify(analytics).products(7L, 71L, from, to, 10);
    }

    @Test
    void productIntelligenceDeniesBeforeQueryWithoutCostPermission() {
        authenticate(7L, 70L);
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("ai.report.cost");

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.products(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), 70L));

        assertEquals(40300, error.getCode());
        verify(permissions).requirePermission("reports.dashboard");
        verifyNoInteractions(analytics);
    }

    @Test
    void productDataQualityUsesScopedOutletAndRequiresReportAndCostAccess() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        when(analytics.dataQuality(7L, 71L, from, to, "missingCost", 5L, 1, 25)).thenReturn(null);

        controller.productDataQuality(from, to, 71L, "missingCost", 5L, 1, 25);

        verify(permissions).requirePermission("reports.dashboard");
        verify(permissions).requirePermission("ai.report.cost");
        verify(analytics).dataQuality(7L, 71L, from, to, "missingCost", 5L, 1, 25);
    }

    @Test
    void productDataQualityDeniesBeforeQueryWithoutCostPermissionAndMapsBadPagingTo400() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("ai.report.cost");

        BusinessException denied = assertThrows(BusinessException.class,
                () -> controller.productDataQuality(from, to, 70L, "all", null, 0, 25));
        assertEquals(40300, denied.getCode());
        verifyNoInteractions(analytics);

        org.mockito.Mockito.reset(permissions);
        when(analytics.dataQuality(7L, 70L, from, to, "all", null, 0, 51))
                .thenThrow(new IllegalArgumentException("pageSize must be between 1 and 50."));
        ResponseStatusException invalid = assertThrows(ResponseStatusException.class,
                () -> controller.productDataQuality(from, to, 70L, "all", null, 0, 51));
        assertEquals(400, invalid.getStatusCode().value());
    }

    @Test
    void missingOutletScopeAndInvalidComparisonAreRejected() {
        authenticate(7L, null);
        ResponseStatusException noOutlet = assertThrows(ResponseStatusException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "none", null));
        assertEquals(403, noOutlet.getStatusCode().value());

        authenticate(7L, 70L);
        ResponseStatusException badComparison = assertThrows(ResponseStatusException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "last_year", null));
        assertEquals(400, badComparison.getStatusCode().value());
        verifyNoInteractions(analytics);
    }

    private static void authenticate(Long vendorId, Long outletId) {
        AuthUser principal = new AuthUser(42L, "owner", false, outletId, vendorId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @Test
    void explicitOutletIsAcceptedOnlyFromTheUsersOperableOutlets() {
        authenticate(7L, 70L);
        LocalDate from = LocalDate.of(2027, 1, 1);
        LocalDate to = LocalDate.of(2027, 1, 7);
        when(analytics.overview(7L, 71L, from, to, false)).thenReturn(null);

        controller.overview(from, to, "none", 71L);

        verify(analytics).overview(7L, 71L, from, to, false);
        ResponseStatusException denied = assertThrows(ResponseStatusException.class,
                () -> controller.overview(from, to, "none", 99L));
        assertEquals(403, denied.getStatusCode().value());
    }

    @Test
    void outletOptionsContainOnlyTheUsersOperableStores() {
        authenticate(7L, 70L);

        ApiResult<List<AnalyticsContracts.OutletOption>> result = controller.outlets();

        verify(permissions).requirePermission("reports.dashboard");
        assertEquals(List.of(
                new AnalyticsContracts.OutletOption(70L, "Outlet 70"),
                new AnalyticsContracts.OutletOption(71L, "Outlet 71")), result.data());
    }

    private static Outlet outlet(Long id) {
        Outlet outlet = new Outlet();
        outlet.setId(id);
        outlet.setName("Outlet " + id);
        return outlet;
    }
}
