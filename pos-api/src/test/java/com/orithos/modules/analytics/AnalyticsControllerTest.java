package com.orithos.modules.analytics;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AnalyticsControllerTest {
    private final AnalyticsQueryService analytics = mock(AnalyticsQueryService.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);
    private final AnalyticsController controller = new AnalyticsController(analytics, permissions);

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

        controller.overview(from, to, "previous_period");

        verify(permissions).requirePermission("reports.dashboard");
        verify(analytics).overview(7L, 70L, from, to, true);
    }

    @Test
    void permissionIsCheckedBeforeAnyQuery() {
        authenticate(7L, 70L);
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("reports.dashboard");

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "none"));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(analytics);
    }

    @Test
    void missingOutletScopeAndInvalidComparisonAreRejected() {
        authenticate(7L, null);
        ResponseStatusException noOutlet = assertThrows(ResponseStatusException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "none"));
        assertEquals(403, noOutlet.getStatusCode().value());

        authenticate(7L, 70L);
        ResponseStatusException badComparison = assertThrows(ResponseStatusException.class,
                () -> controller.overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 7), "last_year"));
        assertEquals(400, badComparison.getStatusCode().value());
        verifyNoInteractions(analytics);
    }

    private static void authenticate(Long vendorId, Long outletId) {
        AuthUser principal = new AuthUser(42L, "owner", false, outletId, vendorId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
