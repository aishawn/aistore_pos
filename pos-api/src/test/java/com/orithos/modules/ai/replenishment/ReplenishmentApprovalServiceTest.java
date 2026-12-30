package com.orithos.modules.ai.replenishment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReplenishmentApprovalServiceTest {
    private static final TenantContext TENANT = new TenantContext(8L, 12L, 9L, List.of(9L), Set.of());
    private static final AuthUser ACTOR = new AuthUser(12L, "owner", true, 9L, 8L);

    @Test
    void rejectsDraftWhenMissingLeadTimeIsNotAcknowledged() {
        Fixture f = fixture();
        when(f.workspace.plan(TENANT, 21, false, true, false)).thenReturn(coverageOnlyPlan());

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-missing", "skr.orithos.com.au", request(false)));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("Confirm that missing or unconfirmed supplier lead times"));
        verify(f.orders, never()).create(any());
        verify(f.jdbc, never()).update(startsWith("INSERT INTO ai_replenishment_approval"), any(Object[].class));
    }

    @Test
    void recordsLeadTimeAcknowledgementOnTheCreatedDraft() {
        Fixture f = fixture();
        when(f.workspace.plan(TENANT, 21, false, true, false)).thenReturn(coverageOnlyPlan());
        when(f.timezone.today(8L)).thenReturn(LocalDate.of(2026, 12, 30));
        Order order = new Order();
        order.setId(501L);
        order.setInvoiceNumber("REPL-501");
        when(f.orders.create(any(CreateOrderRequest.class))).thenReturn(order);
        when(f.jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(f.jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(77L);

        var result = f.service.create(TENANT, ACTOR, "req-ack", "skr.orithos.com.au", request(true));

        assertEquals(77L, result.approvalId());
        ArgumentCaptor<CreateOrderRequest> orderRequest = ArgumentCaptor.forClass(CreateOrderRequest.class);
        verify(f.orders).create(orderRequest.capture());
        assertTrue(orderRequest.getValue().getInternalNotes().contains(
                "missing lead time acknowledged for 1 line(s), 6 units"));
        ArgumentCaptor<Object[]> values = ArgumentCaptor.forClass(Object[].class);
        verify(f.jdbc).update(startsWith("INSERT INTO ai_replenishment_approval"), values.capture());
        assertEquals(Boolean.TRUE, values.getValue()[17]);
        assertEquals(ReplenishmentApprovalService.LEAD_TIME_POLICY, values.getValue()[18]);
        assertEquals(1, values.getValue()[20]);
        assertEquals(new BigDecimal("6"), values.getValue()[21]);
    }

    @Test
    void requestHashDistinguishesAcknowledgementAndKeepsLegacyHash() {
        List<ReplenishmentApprovalDtos.LineRequest> lines = request(false).lines();
        String legacy = ReplenishmentApprovalService.requestHash(8L, 9L, 5L, 21, lines, false);
        String ack = ReplenishmentApprovalService.requestHash(8L, 9L, 5L, 21, lines, true);

        assertEquals(legacy, ReplenishmentApprovalService.requestHash(8L, 9L, 5L, 21, lines, false));
        assertTrue(!legacy.equals(ack));
    }

    private static ReplenishmentApprovalDtos.CreateRequest request(boolean acknowledge) {
        return new ReplenishmentApprovalDtos.CreateRequest(5L, 21, List.of(
                new ReplenishmentApprovalDtos.LineRequest(1L, "Coverage-only product", "SKU-1",
                        new BigDecimal("6"), new BigDecimal("6"), new BigDecimal("1.00"), null)), acknowledge);
    }

    private static ReplenishmentWorkspaceView coverageOnlyPlan() {
        var product = new ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct(
                1L, "Coverage-only product", "SKU-1", "ea", 0, 42, 42, 1.0, 0.0, "steady",
                0, 0, 0.0, "READY", List.of(), 6.0, "Coverage-based suggestion", List.of(),
                "FORECAST", 1.0, 2.0, "LOW", "LOW", List.of(), 5L, "Coles", 6.0, 0,
                21, null, "VALID", "HIGH", "APPLIED", "wape", "HIGH", "Order 6 units",
                List.of("LEAD_TIME_MISSING"), 21.0, 6.0, true);
        return new ReplenishmentWorkspaceView("SKR", 56, 21, 21, List.of(product), false, 0, false,
                null, 0, Map.of(), "2026-12-30T00:00:00Z", null,
                new ReplenishmentWorkspaceView.Forecast(true, "model", "READY", "v1"),
                new ReplenishmentWorkspaceView.PurchaseWorkflow(true, "DRAFT_RFQ", null), null);
    }

    private static Fixture fixture() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        ReplenishmentWorkspaceService workspace = mock(ReplenishmentWorkspaceService.class);
        PurchaseDraftGate gate = mock(PurchaseDraftGate.class);
        when(gate.draftEnabledForHost(any())).thenReturn(true);
        NativePosGate nativePosGate = mock(NativePosGate.class);
        OrderService orders = mock(OrderService.class);
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        ReplenishmentApprovalService service = new ReplenishmentApprovalService(
                jdbc, new ObjectMapper(), orders, workspace, gate, nativePosGate, timezone);
        return new Fixture(jdbc, workspace, orders, timezone, service);
    }

    private record Fixture(
            JdbcTemplate jdbc,
            ReplenishmentWorkspaceService workspace,
            OrderService orders,
            BusinessTimezoneService timezone,
            ReplenishmentApprovalService service) { }
}
