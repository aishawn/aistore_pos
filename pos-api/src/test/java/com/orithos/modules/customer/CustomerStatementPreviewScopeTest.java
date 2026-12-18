package com.orithos.modules.customer;

import com.orithos.common.BusinessException;
import com.orithos.modules.config.Statement;
import com.orithos.modules.config.StatementMapper;
import com.orithos.modules.customer.mapper.CustomerMapper;
import com.orithos.modules.customer.mapper.CustomerStatementMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerStatementPreviewScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long CUSTOMER_ID = 42L;

    private CustomerStatementMapper statementMapper;
    private CustomerMapper customerMapper;
    private StatementMapper templateMapper;
    private PermissionAccess permissions;
    private CustomerStatementService service;

    @BeforeEach
    void setUp() {
        statementMapper = mock(CustomerStatementMapper.class);
        customerMapper = mock(CustomerMapper.class);
        templateMapper = mock(StatementMapper.class);
        permissions = mock(PermissionAccess.class);
        service = new CustomerStatementService(statementMapper, customerMapper, templateMapper, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "manager", false, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void previewUsesAuthenticatedOutletForTemplateCustomersAndLines() {
        LocalDateTime startAt = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime endAt = LocalDateTime.of(2026, 12, 3, 0, 0);
        Statement template = new Statement();
        template.setId(5L);
        Customer customer = new Customer();
        customer.setId(CUSTOMER_ID);
        customer.setName("Alice");
        customer.setCurrentOwing(new BigDecimal("100"));
        CustomerStatementLine charge = line("CHARGE", "20");
        CustomerStatementLine payment = line("PAYMENT", "10");
        when(templateMapper.findById(5L, OUTLET_ID)).thenReturn(template);
        when(statementMapper.findCustomerIds(startAt, endAt, "alice", List.of(1L), false, true, OUTLET_ID))
                .thenReturn(List.of(CUSTOMER_ID));
        when(customerMapper.findById(CUSTOMER_ID)).thenReturn(customer);
        when(statementMapper.openingBalance(CUSTOMER_ID, startAt, OUTLET_ID))
                .thenReturn(new BigDecimal("100"));
        when(statementMapper.linesInPeriod(CUSTOMER_ID, startAt, endAt, OUTLET_ID))
                .thenReturn(List.of(charge, payment));

        CustomerStatementsPreview preview = service.preview(
                5L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2),
                "alice", List.of(1L), false, true, null);

        verify(permissions).requirePermission("customers.balances");
        verify(templateMapper).findById(5L, OUTLET_ID);
        verify(statementMapper).findCustomerIds(startAt, endAt, "alice", List.of(1L), false, true, OUTLET_ID);
        verify(statementMapper).openingBalance(CUSTOMER_ID, startAt, OUTLET_ID);
        verify(statementMapper).linesInPeriod(CUSTOMER_ID, startAt, endAt, OUTLET_ID);
        assertEquals(1, preview.getStatements().size());
        assertEquals(0, new BigDecimal("110").compareTo(
                preview.getStatements().getFirst().getClosingBalance()));
    }

    @Test
    void foreignCustomerIdDoesNotPreviewAnotherOutletsStatement() {
        when(customerMapper.findOutletId(99L)).thenReturn(999L);

        CustomerStatementsPreview preview = service.preview(
                null, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2),
                null, List.of(), false, false, 99L);

        assertTrue(preview.getStatements().isEmpty());
        verify(customerMapper, never()).findById(99L);
        verify(statementMapper, never()).findCustomerIds(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.any());
        verify(statementMapper, never()).openingBalance(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void missingPermissionFailsBeforeReadingStatements() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("customers.balances");

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.preview(null, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2),
                        null, List.of(), false, false, null));

        assertEquals(40300, error.getCode());
        verifyNoInteractions(statementMapper, customerMapper, templateMapper);
    }

    @Test
    void missingOutletFailsBeforeReadingStatements() {
        SecurityContextHolder.clearContext();

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.preview(null, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2),
                        null, List.of(), false, false, null));

        assertEquals(40100, error.getCode());
        verifyNoInteractions(statementMapper, customerMapper, templateMapper);
    }

    @Test
    void statementSqlFiltersByOutlet() throws Exception {
        for (String methodName : List.of("findCustomerIds", "openingBalance", "linesInPeriod")) {
            Method method = List.of(CustomerStatementMapper.class.getDeclaredMethods()).stream()
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
            String sql = String.join(" ", method.getAnnotation(Select.class).value());
            assertTrue(sql.contains("outlet_id = #{outletId}"), methodName);
        }
        Method findCustomerIds = List.of(CustomerStatementMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals("findCustomerIds"))
                .findFirst()
                .orElseThrow();
        String findSql = String.join(" ", findCustomerIds.getAnnotation(Select.class).value());
        assertTrue(findSql.contains("name != null"));
        assertTrue(!findSql.contains("IS NULL OR c.name"));
    }

    private static CustomerStatementLine line(String type, String amount) {
        CustomerStatementLine line = new CustomerStatementLine();
        line.setLineType(type);
        line.setAmount(new BigDecimal(amount));
        return line;
    }
}
