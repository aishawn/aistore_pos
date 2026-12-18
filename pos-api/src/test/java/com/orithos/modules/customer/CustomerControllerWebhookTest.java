package com.orithos.modules.customer;

import com.orithos.modules.customer.mapper.CustomerGroupMapper;
import com.orithos.modules.customer.mapper.CustomerMapper;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomerControllerWebhookTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long CUSTOMER_ID = 44L;

    private CustomerService customerService;
    private PosApiWebhookService webhooks;
    private CustomerController controller;

    @BeforeEach
    void setUp() {
        customerService = mock(CustomerService.class);
        webhooks = mock(PosApiWebhookService.class);
        controller = new CustomerController(
                mock(CustomerMapper.class),
                mock(CustomerGroupMapper.class),
                mock(CustomerExportService.class),
                mock(CustomerImportService.class),
                customerService,
                mock(CustomerStatementService.class),
                mock(CustomerGroupRevisionService.class),
                mock(CustomerGroupService.class),
                webhooks);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "admin", true, OUTLET_ID, VENDOR_ID), null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void createPublishesCustomerCreated() {
        CustomerDetail created = customer("Alice");
        when(customerService.create(any(CustomerDetail.class))).thenReturn(created);

        controller.create(new CustomerDetail());

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("customer.created"), payload.capture(),
                eq(PosApiWebhookService.stableEventId("customer.created", VENDOR_ID + ":" + CUSTOMER_ID)));
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(CUSTOMER_ID, body.get("customerId"));
        assertEquals("Alice", body.get("name"));
        assertEquals(OUTLET_ID, body.get("outletId"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updatePublishesCustomerUpdated() {
        CustomerDetail updated = customer("Alice Cooper");
        when(customerService.update(eq(CUSTOMER_ID), any(CustomerDetail.class))).thenReturn(updated);

        controller.update(CUSTOMER_ID, new CustomerDetail());

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).publish(eq(VENDOR_ID), eq("customer.updated"), payload.capture());
        Map<String, Object> body = (Map<String, Object>) payload.getValue();
        assertEquals(CUSTOMER_ID, body.get("customerId"));
        assertEquals("Alice Cooper", body.get("name"));
        assertEquals(OUTLET_ID, body.get("outletId"));
    }

    @Test
    void deletePublishesCustomerDeleted() {
        controller.delete(CUSTOMER_ID);

        verify(customerService).softDelete(CUSTOMER_ID);
        verify(webhooks).publish(eq(VENDOR_ID), eq("customer.deleted"),
                eq(Map.of("customerId", CUSTOMER_ID, "outletId", OUTLET_ID)),
                eq(PosApiWebhookService.stableEventId("customer.deleted", VENDOR_ID + ":" + CUSTOMER_ID)));
    }

    private static CustomerDetail customer(String name) {
        CustomerDetail customer = new CustomerDetail();
        customer.setId(CUSTOMER_ID);
        customer.setName(name);
        customer.setOutletId(OUTLET_ID);
        return customer;
    }
}
