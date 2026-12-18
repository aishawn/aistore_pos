package com.orithos.modules.customer;

import com.orithos.common.BusinessException;
import com.orithos.modules.customer.mapper.CustomerMapper;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerExportScopeTest {
    private static final long OUTLET_ID = 70L;

    @Test
    void exportUsesAuthenticatedOutletAndPermission() {
        CustomerMapper mapper = mock(CustomerMapper.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        when(mapper.export("alice", List.of(1L), false, true, OUTLET_ID)).thenReturn(List.of());

        byte[] csv = new CustomerExportService(mapper, permissions)
                .exportCsv("simple", "alice", List.of(1L), false, true, OUTLET_ID);

        verify(permissions).requirePermission("customers.view");
        verify(mapper).export("alice", List.of(1L), false, true, OUTLET_ID);
        assertTrue(new String(csv).contains("Name,Company,Code"));
    }

    @Test
    void missingPermissionFailsBeforeQueryingCustomers() {
        CustomerMapper mapper = mock(CustomerMapper.class);
        PermissionAccess permissions = mock(PermissionAccess.class);
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("customers.view");

        BusinessException error = assertThrows(BusinessException.class,
                () -> new CustomerExportService(mapper, permissions)
                        .exportCsv("simple", null, List.of(), false, false, OUTLET_ID));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void missingOutletIsRejected() {
        CustomerMapper mapper = mock(CustomerMapper.class);
        PermissionAccess permissions = mock(PermissionAccess.class);

        BusinessException error = assertThrows(BusinessException.class,
                () -> new CustomerExportService(mapper, permissions)
                        .exportCsv("simple", null, List.of(), false, false, null));

        assertEquals(40100, error.getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void exportSqlFiltersByOutlet() throws Exception {
        Method method = List.of(CustomerMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals("export"))
                .findFirst()
                .orElseThrow();
        String sql = String.join(" ", method.getAnnotation(Select.class).value());
        assertTrue(sql.contains("c.outlet_id = #{outletId}"));
    }
}
