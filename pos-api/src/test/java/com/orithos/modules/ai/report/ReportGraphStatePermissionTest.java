package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportGraphStatePermissionTest {
    @Test
    void customerViewPermissionIsCarriedFromGraphStateIntoTheReportTenant() {
        OverAllState allowed = mock(OverAllState.class);
        when(allowed.value("vendor_id")).thenReturn(Optional.<Object>of(55L));
        when(allowed.value("outlet_id")).thenReturn(Optional.<Object>of(87L));
        when(allowed.value("user_id")).thenReturn(Optional.<Object>of(99L));
        when(allowed.value("can_report_query")).thenReturn(Optional.<Object>of(true));
        when(allowed.value("can_view_customers")).thenReturn(Optional.<Object>of(true));

        TenantContext tenant = ReportGraphState.tenant(allowed);
        assertTrue(tenant.canViewCustomers());
        assertTrue(tenant.canQueryReport());

        OverAllState denied = mock(OverAllState.class);
        when(denied.value("vendor_id")).thenReturn(Optional.<Object>of(55L));
        when(denied.value("outlet_id")).thenReturn(Optional.<Object>of(87L));
        when(denied.value("user_id")).thenReturn(Optional.<Object>of(99L));
        when(denied.value("can_report_query")).thenReturn(Optional.<Object>of(true));
        when(denied.value("can_view_customers")).thenReturn(Optional.<Object>of(false));
        assertFalse(ReportGraphState.tenant(denied).canViewCustomers());
    }
}
