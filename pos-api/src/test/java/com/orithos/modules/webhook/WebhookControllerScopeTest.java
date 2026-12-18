package com.orithos.modules.webhook;

import com.orithos.common.BusinessException;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebhookControllerScopeTest {

    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long TOKEN_ID = 12L;

    private PosApiWebhookService webhooks;
    private PermissionAccess permissions;
    private WebhookController controller;

    @BeforeEach
    void setUp() {
        webhooks = mock(PosApiWebhookService.class);
        permissions = mock(PermissionAccess.class);
        controller = new WebhookController(webhooks, permissions);
        authenticateToken();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesTheApiTokenContext() {
        when(webhooks.list(VENDOR_ID, TOKEN_ID)).thenReturn(List.of(
                new PosApiWebhookService.RegistrationView(
                        7L, "https://example.com/hook", Set.of("product.created"), true,
                        LocalDateTime.now())));

        assertNotNull(controller.list().data());

        verify(permissions).requirePermission("settings.integrations");
        verify(webhooks).list(VENDOR_ID, TOKEN_ID);
    }

    @Test
    void storeAdminCanListTheWholeVendor() {
        authenticateAdmin();
        when(webhooks.list(VENDOR_ID, null)).thenReturn(List.of());

        controller.list();

        verify(permissions).requirePermission("settings.integrations");
        verify(webhooks).list(VENDOR_ID, null);
    }

    @Test
    void createReturnsTheSecretOnceAndUsesTheTokenId() {
        Set<String> events = Set.of("product.created", "product.updated");
        when(webhooks.create(VENDOR_ID, TOKEN_ID, "https://example.com/hook", events))
                .thenReturn(new PosApiWebhookService.Registration(
                        7L, "whsec_shown_once", events));

        WebhookController.Created created = controller.create(
                new WebhookController.CreateRequest("https://example.com/hook", events)).data();

        assertEquals(7L, created.id());
        assertEquals("whsec_shown_once", created.secret());
        assertEquals(events, created.events());
        verify(permissions).requirePermission("settings.integrations");
        verify(webhooks).create(VENDOR_ID, TOKEN_ID, "https://example.com/hook", events);
    }

    @Test
    void sessionCreatedWebhookUsesTheSessionSentinelToken() {
        authenticateAdmin();
        Set<String> events = Set.of("product.created");
        when(webhooks.create(VENDOR_ID, 0L, "https://example.com/hook", events))
                .thenReturn(new PosApiWebhookService.Registration(8L, "whsec_x", events));

        controller.create(new WebhookController.CreateRequest(
                "https://example.com/hook", events));

        verify(webhooks).create(VENDOR_ID, 0L, "https://example.com/hook", events);
    }

    @Test
    void invalidEventIsRejectedBeforeTheService() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.create(new WebhookController.CreateRequest(
                        "https://example.com/hook", Set.of("not an event"))));

        assertEquals(40001, error.getCode());
        verify(webhooks, never()).create(anyLong(), anyLong(), any(), any());
    }

    @Test
    void revokeUsesTheTokenAndReportsMissingRows() {
        when(webhooks.revoke(VENDOR_ID, TOKEN_ID, 7L)).thenReturn(1);
        controller.revoke(7L);
        verify(webhooks).revoke(VENDOR_ID, TOKEN_ID, 7L);

        when(webhooks.revoke(VENDOR_ID, TOKEN_ID, 8L)).thenReturn(0);
        assertEquals(40400, assertThrows(BusinessException.class,
                () -> controller.revoke(8L)).getCode());
    }

    @Test
    void deliveriesClampTheLimitAndUseTheCurrentScope() {
        when(webhooks.deliveries(VENDOR_ID, TOKEN_ID, 7L, 200)).thenReturn(List.of(
                new PosApiWebhookService.DeliveryView(
                        1L, 7L, UUID.randomUUID(), "product.created", 1, "delivered",
                        LocalDateTime.now(), LocalDateTime.now())));

        assertNotNull(controller.deliveries(7L, 500).data());

        verify(webhooks).deliveries(VENDOR_ID, TOKEN_ID, 7L, 200);
    }

    @Test
    void testDeliveryUsesTheCurrentScope() {
        when(webhooks.sendTest(VENDOR_ID, TOKEN_ID, 7L)).thenReturn(
                new PosApiWebhookService.TestDelivery(3L, UUID.randomUUID(),
                        "webhook.test", "pending"));

        assertEquals("webhook.test",
                controller.test(7L).data().eventType());
        verify(webhooks).sendTest(VENDOR_ID, TOKEN_ID, 7L);
    }

    @Test
    void missingAuthenticationIsRejected() {
        SecurityContextHolder.clearContext();
        assertEquals(40100, assertThrows(BusinessException.class,
                () -> controller.list()).getCode());
        verify(webhooks, never()).list(anyLong(), any());
    }

    private void authenticateToken() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "api", false, OUTLET_ID, VENDOR_ID, null, TOKEN_ID,
                                Set.of("integrations:read", "integrations:write")),
                        null, List.of()));
    }

    private void authenticateAdmin() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(9L, "admin", true, OUTLET_ID, VENDOR_ID), null, List.of()));
    }
}
