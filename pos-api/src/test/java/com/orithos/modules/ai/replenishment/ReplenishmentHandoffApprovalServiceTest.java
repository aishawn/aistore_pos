package com.orithos.modules.ai.replenishment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.config.NativePosGate;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.retail.ReplenishmentHandoffHash;
import com.orithos.modules.ai.retail.RetailReplenishmentHandoffDtos;
import com.orithos.modules.ai.retail.RetailShadowService;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReplenishmentHandoffApprovalServiceTest {
    private static final TenantContext TENANT = new TenantContext(8L, 12L, 9L, List.of(9L), Set.of());
    private static final AuthUser ACTOR = new AuthUser(12L, "owner", true, 9L, 8L);
    private static final String RECOMMENDATION_ID = "rec-1";

    @Test
    void createsDraftOnlyFromTheApprovedPreviewedHandoff() {
        Fixture f = fixture();
        PreviewAndHash preview = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(preview.preview());

        var result = f.service.create(TENANT, ACTOR, "req-1", "skr.orithos.com.au",
                request(preview.hash(), "6"));

        assertEquals("AI_V2", result.origin());
        assertEquals(RECOMMENDATION_ID, result.recommendationId());
        assertEquals(501L, result.purchaseOrderId());
        assertTrue(!result.replayed());
        ArgumentCaptor<CreateOrderRequest> orderRequest = ArgumentCaptor.forClass(CreateOrderRequest.class);
        verify(f.orders).create(orderRequest.capture());
        CreateOrderRequest sent = orderRequest.getValue();
        assertEquals(5L, sent.getFromId());
        assertEquals(BigDecimal.ZERO, sent.getLines().getFirst().getUnitPrice());
        assertEquals(new BigDecimal("6"), sent.getLines().getFirst().getQuantity());
        assertTrue(sent.getNotes().contains("owner"));
        assertTrue(sent.getInternalNotes().contains(preview.hash()));
        verify(f.shadow, never()).approveRecommendation(anyLong(), anyString());
        ArgumentCaptor<Object[]> values = ArgumentCaptor.forClass(Object[].class);
        verify(f.jdbc).update(startsWith("INSERT INTO ai_replenishment_approval"), values.capture());
        assertEquals("AI_V2", values.getValue()[22]);
        assertEquals(RECOMMENDATION_ID, values.getValue()[23]);
        assertEquals(preview.hash(), values.getValue()[24]);
        assertEquals(0, values.getValue()[6]);
    }

    @Test
    void rejectsAChangedPreviewBeforeCreatingAnything() {
        Fixture f = fixture();
        PreviewAndHash before = readyPreview(6.0, "7.50");
        PreviewAndHash after = readyPreview(9.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(after.preview());

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-stale", "skr.orithos.com.au",
                        request(before.hash(), "6")));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("changed"));
        verify(f.orders, never()).create(any());
        verify(f.jdbc, never()).update(startsWith("INSERT INTO ai_replenishment_approval"), any(Object[].class));
    }

    @Test
    void autoApprovesPendingRecommendationButRequiresAFreshPreviewedApproval() {
        Fixture f = fixture();
        PreviewAndHash ready = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString()))
                .thenReturn(pendingPreview(), ready.preview());
        when(f.shadow.approveRecommendation(8L, RECOMMENDATION_ID))
                .thenReturn(new RetailShadowService.ApproveOutcome(true, 200, null, null));

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-pending", "skr.orithos.com.au",
                        new ReplenishmentApprovalDtos.CreateRequest(5L, 21, List.of(
                                new ReplenishmentApprovalDtos.LineRequest(101L, "Product One", "SKU-1",
                                        new BigDecimal("6"), new BigDecimal("6"), new BigDecimal("7.50"), null)),
                                false, "AI_V2", RECOMMENDATION_ID, null)));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("preview"));
        verify(f.shadow).approveRecommendation(8L, RECOMMENDATION_ID);
        verify(f.orders, never()).create(any());
    }

    @Test
    void refusesUnmappedRecommendationLines() {
        Fixture f = fixture();
        PreviewAndHash mapped = readyPreview(6.0, "7.50");
        RetailReplenishmentHandoffDtos.Preview withMappingWarning = new RetailReplenishmentHandoffDtos.Preview(
                mapped.preview().enabled(), mapped.preview().state(), mapped.preview().message(),
                mapped.preview().tenantId(), mapped.preview().storeId(), mapped.preview().recommendationId(),
                mapped.preview().asOf(), mapped.preview().readinessMode(), mapped.preview().executionOwner(),
                mapped.preview().requiresPosApproval(), mapped.preview().transmitted(), mapped.preview().lineCount(),
                mapped.preview().lines(),
                List.of(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE));
        RetailReplenishmentHandoffDtos.Preview stamped = ReplenishmentHandoffHash.stamp(withMappingWarning);
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(stamped);

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-unmapped", "skr.orithos.com.au",
                        request(stamped.previewSha256(), "6")));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("not mapped"));
        verify(f.orders, never()).create(any());
    }

    @Test
    void refusesFractionalSuggestedUnits() {
        Fixture f = fixture();
        PreviewAndHash fraction = readyPreview(2.5, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(fraction.preview());

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-fraction", "skr.orithos.com.au",
                        request(fraction.hash(), "2.5")));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("whole-unit"));
        verify(f.orders, never()).create(any());
    }

    @Test
    void refusesOperatorQuantityChanges() {
        Fixture f = fixture();
        PreviewAndHash preview = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(preview.preview());

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-changed", "skr.orithos.com.au",
                        request(preview.hash(), "7")));

        assertEquals(40010, error.getCode());
        assertTrue(error.getMessage().contains("cannot be changed"));
        verify(f.orders, never()).create(any());
    }

    @Test
    void replaysTheOriginalDraftForTheSameIdempotencyKey() {
        Fixture f = fixture();
        PreviewAndHash preview = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(preview.preview());
        var request = request(preview.hash(), "6");
        String hash = ReplenishmentHandoffApprovalService.requestHash(8L, 9L, "AI_V2", RECOMMENDATION_ID,
                preview.hash(), 5L, 21, request.lines());
        when(f.jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("WHERE vendor_id = ? AND request_id = ?")) {
                RowMapper<?> mapper = invocation.getArgument(1);
                return List.of(mapper.mapRow(storedRow(hash, "AI_V2", RECOMMENDATION_ID, preview.hash()), 0));
            }
            return List.of();
        });

        var result = f.service.create(TENANT, ACTOR, "req-replay", "skr.orithos.com.au", request);

        assertTrue(result.replayed());
        assertEquals(501L, result.purchaseOrderId());
        assertEquals("AI_V2", result.origin());
        verify(f.orders, never()).create(any());
        verify(f.jdbc, never()).update(startsWith("INSERT INTO ai_replenishment_approval"), any(Object[].class));
    }

    @Test
    void refusesAnIdempotencyKeyReusedForDifferentContent() {
        Fixture f = fixture();
        PreviewAndHash preview = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(preview.preview());
        when(f.jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("WHERE vendor_id = ? AND request_id = ?")) {
                RowMapper<?> mapper = invocation.getArgument(1);
                return List.of(mapper.mapRow(storedRow("other-hash", "AI_V2", RECOMMENDATION_ID, preview.hash()), 0));
            }
            return List.of();
        });

        BusinessException error = assertThrows(BusinessException.class,
                () -> f.service.create(TENANT, ACTOR, "req-reuse", "skr.orithos.com.au",
                        request(preview.hash(), "6")));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("different draft RFQ"));
        verify(f.orders, never()).create(any());
    }

    @Test
    void replaysAnExistingDraftForAnotherRequestOfTheSameHandoff() {
        Fixture f = fixture();
        PreviewAndHash preview = readyPreview(6.0, "7.50");
        when(f.shadow.handoffPreview(anyLong(), any(), anyString())).thenReturn(preview.preview());
        when(f.jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("AND handoff_sha256 = ?")) {
                RowMapper<?> mapper = invocation.getArgument(1);
                return List.of(mapper.mapRow(
                        storedRow("some-hash", "AI_V2", RECOMMENDATION_ID, preview.hash()), 0));
            }
            return List.of();
        });

        var result = f.service.create(TENANT, ACTOR, "req-second", "skr.orithos.com.au",
                request(preview.hash(), "6"));

        assertTrue(result.replayed());
        assertTrue(result.warning().contains("already created"));
        verify(f.orders, never()).create(any());
    }

    @Test
    void refusesWhenTheApprovalFlowIsDisabled() {
        Fixture f = fixture();
        ReplenishmentHandoffApprovalService disabled = new ReplenishmentHandoffApprovalService(
                f.jdbc, new ObjectMapper(), f.orders, f.shadow, f.gate, f.timezone, false);

        BusinessException error = assertThrows(BusinessException.class,
                () -> disabled.create(TENANT, ACTOR, "req-disabled", "skr.orithos.com.au",
                        request("a".repeat(64), "6")));

        assertEquals(40900, error.getCode());
        assertTrue(error.getMessage().contains("not enabled"));
        verify(f.shadow, never()).handoffPreview(anyLong(), any(), anyString());
    }

    private static ReplenishmentApprovalDtos.CreateRequest request(String hash, String quantity) {
        return new ReplenishmentApprovalDtos.CreateRequest(5L, 21, List.of(
                new ReplenishmentApprovalDtos.LineRequest(101L, "Product One", "SKU-1",
                        new BigDecimal(quantity), new BigDecimal("6"), new BigDecimal("7.50"), null)),
                false, "AI_V2", RECOMMENDATION_ID, hash);
    }

    private static PreviewAndHash readyPreview(double units, String unitCost) {
        var line = new RetailReplenishmentHandoffDtos.Line("SKU-1", "Product One", 101L, "SUP-1", 5L, "Coles",
                units, unitCost, "45.00", "ea", 1.0, 3, "MANUAL", true, "model-x", "VALID", "LOW",
                "canonical_v2", List.of(), true);
        var preview = new RetailReplenishmentHandoffDtos.Preview(true, RetailReplenishmentHandoffDtos.STATE_READY,
                null, "skr", "main", RECOMMENDATION_ID, "2027-01-01", "canonical_v2", "pos-api", true, false,
                1, List.of(line), List.of(), null);
        var stamped = ReplenishmentHandoffHash.stamp(preview);
        return new PreviewAndHash(stamped, stamped.previewSha256());
    }

    private static RetailReplenishmentHandoffDtos.Preview pendingPreview() {
        return new RetailReplenishmentHandoffDtos.Preview(true,
                RetailReplenishmentHandoffDtos.STATE_APPROVAL_REQUIRED, "Awaiting store approval.",
                "skr", "main", RECOMMENDATION_ID, "2027-01-01", "canonical_v2", "pos-api", true, false,
                1, List.of(), List.of(), null);
    }

    private static ResultSet storedRow(String requestHash, String origin, String recommendationId,
                                       String handoffSha256) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(77L);
        when(rs.getString("request_hash")).thenReturn(requestHash);
        when(rs.getString("approved_by_name")).thenReturn("owner");
        when(rs.getInt("coverage_days")).thenReturn(21);
        when(rs.getString("forecast_version")).thenReturn("model-x");
        when(rs.getString("model_selection")).thenReturn("AI_V2_HANDOFF");
        when(rs.getString("plan_generated_at")).thenReturn("2027-01-01");
        when(rs.getLong("supplier_id")).thenReturn(5L);
        when(rs.getString("supplier_name")).thenReturn("Coles");
        when(rs.getLong("purchase_order_id")).thenReturn(501L);
        when(rs.getString("purchase_order_name")).thenReturn("REPLAI-1");
        when(rs.getInt("included_lines")).thenReturn(1);
        when(rs.getBigDecimal("total_units")).thenReturn(new BigDecimal("6"));
        when(rs.getString("lines_json")).thenReturn("[]");
        when(rs.getBoolean("lead_time_acknowledged")).thenReturn(false);
        when(rs.getString("lead_time_policy")).thenReturn(null);
        when(rs.getTimestamp("lead_time_acknowledged_at")).thenReturn(null);
        when(rs.getInt("lead_time_acknowledged_lines")).thenReturn(0);
        when(rs.getBigDecimal("lead_time_acknowledged_units")).thenReturn(BigDecimal.ZERO);
        when(rs.getTimestamp("created_at")).thenReturn(new Timestamp(System.currentTimeMillis()));
        when(rs.getString("origin")).thenReturn(origin);
        when(rs.getString("recommendation_id")).thenReturn(recommendationId);
        when(rs.getString("handoff_sha256")).thenReturn(handoffSha256);
        return rs;
    }

    private static Fixture fixture() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(77L);
        OrderService orders = mock(OrderService.class);
        Order order = new Order();
        order.setId(501L);
        order.setInvoiceNumber("REPLAI-1");
        when(orders.create(any(CreateOrderRequest.class))).thenReturn(order);
        RetailShadowService shadow = mock(RetailShadowService.class);
        NativePosGate gate = mock(NativePosGate.class);
        BusinessTimezoneService timezone = mock(BusinessTimezoneService.class);
        when(timezone.today(8L)).thenReturn(LocalDate.of(2027, 1, 1));
        ReplenishmentHandoffApprovalService service = new ReplenishmentHandoffApprovalService(
                jdbc, new ObjectMapper(), orders, shadow, gate, timezone, true);
        return new Fixture(jdbc, orders, shadow, gate, timezone, service);
    }

    private record PreviewAndHash(RetailReplenishmentHandoffDtos.Preview preview, String hash) { }

    private record Fixture(
            JdbcTemplate jdbc,
            OrderService orders,
            RetailShadowService shadow,
            NativePosGate gate,
            BusinessTimezoneService timezone,
            ReplenishmentHandoffApprovalService service) { }
}
